package com.ssafy.apseogage.financial.settlement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.settlement.application.SettlementAssumptionService;
import com.ssafy.apseogage.financial.settlement.application.SettlementAssumptionService.DecisionRequest;
import com.ssafy.apseogage.financial.settlement.domain.SettlementEstimator.Status;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class SettlementAssumptionServiceTest {

	@Autowired SettlementAssumptionService service;
	@Autowired JdbcTemplate jdbc;
	@Autowired Clock clock;
	@LocalServerPort int port;
	private String posPublicId;
	private String bankPublicId;
	private long posId;
	private long bankId;
	private LocalDate today;

	@BeforeEach
	void prepareSources() {
		today = LocalDate.now(clock.withZone(ZoneId.of("Asia/Seoul")));
		posPublicId = PublicId.generate(PublicId.Prefix.DATA_SOURCE).value();
		bankPublicId = PublicId.generate(PublicId.Prefix.DATA_SOURCE).value();
		posId = source(posPublicId, "POS");
		bankId = source(bankPublicId, "BANK_ACCOUNT");
		for (int i = 0; i < 3; i++) {
			LocalDate date = today.minusDays(40 - i * (i + 3));
			long amount = (i + 1) * 100_000L;
			jdbc.update("""
					INSERT INTO financial.pos_daily_sales (sales_date,day_of_week,is_business_day,payment_method,
					gross_sales_amount,cancel_amount,refund_amount,net_sales_amount,order_count,
					created_at,updated_at,business_id,store_id,data_source_id)
					VALUES (?,'MON',true,'CARD',?,10000,0,?,1,now(),now(),9239,92390,?)
					""", date, amount + 10_000, amount, posId);
			long recordId = jdbc.queryForObject("""
					INSERT INTO financial.source_record (data_source_id,business_id,store_id,record_type,external_record_id,
					received_at,record_status,created_at,updated_at)
					VALUES (?,9239,92390,'BANK_TRANSACTION',?,now(),'NORMALIZED',now(),now()) RETURNING source_record_id
					""", Long.class, bankId, "settlement-test-" + i);
			jdbc.update("""
					INSERT INTO financial.cash_flow_event (business_id,store_id,source_record_id,event_type,direction,
					amount,flow_status,occurred_at,source_type,affects_cash_balance,is_excluded,is_one_time,
					created_at,updated_at,classification_source,user_confirmed,review_status,public_id)
					VALUES (9239,92390,?,'SETTLEMENT','IN',?,'OBSERVED',?,'BANK',true,false,false,
					now(),now(),'USER_INPUT',true,'CONFIRMED',?)
					""", recordId, amount * 98 / 100, date.plusDays(2).atStartOfDay(ZoneId.of("Asia/Seoul")).toOffsetDateTime(),
					PublicId.generate(PublicId.Prefix.CASH_FLOW_EVENT).value());
		}
	}

	@Test
	void actualHttpReadsConfirmsAndReloadsUsingPostgres() throws Exception {
		var uri = java.net.URI.create("http://127.0.0.1:" + port + "/internal/stores/92390/settlement-assumptions/" + posPublicId + "/" + bankPublicId);
		try (var client = java.net.http.HttpClient.newHttpClient()) {
			var unauthorized = client.send(java.net.http.HttpRequest.newBuilder(uri).GET().build(), java.net.http.HttpResponse.BodyHandlers.ofString());
			assertThat(unauthorized.statusCode()).isEqualTo(401);
			var builder = java.net.http.HttpRequest.newBuilder(uri).header("X-User-Id", "1239")
					.header("X-Business-Id", "9239").header("X-Store-Id", "92390").header("X-Internal-Caller", "gateway")
					.header("Content-Type", "application/json");
			var mapper = tools.jackson.databind.json.JsonMapper.builder().build();
			var loaded = client.send(builder.GET().build(), java.net.http.HttpResponse.BodyHandlers.ofString());
			assertThat(loaded.statusCode()).isEqualTo(200);
			var body = mapper.readTree(loaded.body());
			assertThat(body.path("estimate").path("status").asText()).isEqualTo("ESTIMATED");
			String content = "{\"expectedVersion\":0,\"evidenceHash\":\"" + body.path("evidenceHash").asText() + "\",\"status\":\"CONFIRMED\"}";
			var saved = client.send(builder.method("PATCH", java.net.http.HttpRequest.BodyPublishers.ofString(content)).build(), java.net.http.HttpResponse.BodyHandlers.ofString());
			assertThat(saved.statusCode()).isEqualTo(200);
			assertThat(mapper.readTree(saved.body()).path("version").asLong()).isEqualTo(1);
			var reloaded = client.send(builder.GET().build(), java.net.http.HttpResponse.BodyHandlers.ofString());
			assertThat(mapper.readTree(reloaded.body()).path("decision").path("status").asText()).isEqualTo("CONFIRMED");
			assertThat(revisions()).isEqualTo(1);
		}
	}

	@Test
	void explanationCallsAiAfterReadTransactionAndDoesNotWriteApproval() {
		var explanation = new com.ssafy.apseogage.financial.settlement.application.SettlementExplanationService(service,
				java.util.Optional.of(context -> {
					assertThat(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
					assertThat(context.metrics().getFirst().value()).isEqualByComparingTo("2");
					return new com.ssafy.apseogage.financial.settlement.application.SettlementExplanationService.Narrative(
							"추정 실효 공제율은 2%입니다.", List.of("일대일 대응 표본 수는 3건입니다.", "추정 입금 지연은 달력일 기준 2일입니다."),
							List.of("계약 수수료가 아닌 추정 가정입니다."), List.of("이 추정 조건을 확인할까요?"));
				}), new com.ssafy.apseogage.financial.ai.summary.application.SummaryVerifier(
						new com.ssafy.apseogage.financial.ai.summary.application.FigureExtractor()),
				new com.ssafy.apseogage.financial.ai.summary.application.SafetyPolicyGuard());
		var before = inspect();
		var result = explanation.explain(9239, 92390, posPublicId, bankPublicId);
		assertThat(result.status()).isEqualTo("GENERATED");
		assertThat(result.evidenceHash()).isEqualTo(before.evidenceHash());
		assertThat(inspect()).isEqualTo(before);
		assertThat(revisions()).isZero();
	}

	/**
	 * 한 원본에서 나온 입금이 여러 근거로 세어지지 않는다.
	 *
	 * <p><b>2026-09-15 · BE-013 으로 검증 수단이 바뀌었다.</b> 원래 이 테스트는 계좌 이벤트
	 * 여러 건을 같은 {@code source_record_id} 로 몰아붙인 뒤
	 * {@code SettlementEvidenceReader} 의 {@code NOT EXISTS} 가 그것들을 근거에서 빼는지
	 * 확인했다. 이제 <b>DB 가 그 상태 자체를 거부한다</b> —
	 * {@code cash_flow_event_source_record_uq} (V8, FR-NORM-001 재처리 멱등)가
	 * 원본 1건에 이벤트 1건만 허용한다.
	 *
	 * <p>그래서 막으려던 것(중복 계상)은 더 강한 수단으로 달성되고, 이 테스트는 그 수단이
	 * 실제로 작동하는지를 본다. 의도가 약해진 것이 아니라 방어선이 앞당겨진 것이다.
	 *
	 * <p><b>{@code NOT EXISTS} 는 지우지 않았다.</b> 정산 원본 하나가 예정과 실제로 갈리는
	 * 설계가 나오면 유니크를 재설계해야 하고(open-issues OI-054), 그때 이 방어가 다시
	 * 필요해진다. 지금 지우면 그때 없다.
	 */
	@Test
	void repeatedBankSourceRecordIsNotIndependentEvidence() {
		long first = jdbc.queryForObject("SELECT min(source_record_id) FROM financial.source_record WHERE data_source_id=?", Long.class, bankId);

		assertThatThrownBy(() -> jdbc.update("UPDATE financial.cash_flow_event SET source_record_id=? WHERE source_record_id IN (SELECT source_record_id FROM financial.source_record WHERE data_source_id=?)", first, bankId))
				.as("원본 1건에 이벤트 여러 개는 만들 수 없다 (cash_flow_event_source_record_uq)")
				.isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);

		// 근거는 그대로다 — 거부된 UPDATE 는 아무것도 바꾸지 않는다.
		assertThat(inspect().estimate().effectiveDeductionRate()).isEqualByComparingTo("0.02");
	}

	@Test
	void databaseRejectsPositiveRevisionWithNullStatus() {
		decide(request("DEFERRED"));
		assertThatThrownBy(() -> jdbc.update("UPDATE financial.settlement_assumption SET status=NULL WHERE pos_source_id=?", posId))
				.isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
	}

	@Test
	void readsActualDataAndKeepsEstimateSeparateFromUserInput() {
		var before = inspect();
		assertThat(before.estimate().status()).isEqualTo(Status.ESTIMATED);
		assertThat(before.estimate().effectiveDeductionRate()).isEqualByComparingTo("0.02");
		var saved = decide(new DecisionRequest(0L, before.evidenceHash(), "MODIFIED", new BigDecimal("0.03"), 4));
		assertThat(saved.effectiveDeductionRate()).isEqualByComparingTo("0.03");
		assertThat(inspect().decision().version()).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT estimate_snapshot->'estimate'->>'effectiveDeductionRate' FROM financial.settlement_assumption_revision WHERE pos_source_id=?", String.class, posId)).isEqualTo("0.020000");
		assertThat(revisions()).isEqualTo(1);
	}

	@Test
	void confirmsDerivedValuesAndRetriesWithoutAnotherRevision() {
		var request = request("CONFIRMED");
		var first = decide(request);
		assertThat(decide(request)).isEqualTo(first);
		assertThat(first.effectiveDeductionRate()).isEqualByComparingTo("0.02");
		assertThat(first.lagCalendarDays()).isEqualTo(2);
		assertThat(revisions()).isEqualTo(1);
	}

	@Test
	void changedEvidenceRejectsStaleConfirmation() {
		var request = request("CONFIRMED");
		jdbc.update("UPDATE financial.pos_daily_sales SET net_sales_amount=net_sales_amount+1000,gross_sales_amount=gross_sales_amount+1000 WHERE data_source_id=?", posId);
		assertThatThrownBy(() -> decide(request)).isInstanceOf(BusinessException.class).hasMessageContaining("변경");
		assertThat(revisions()).isZero();
	}

	@Test
	void cannotOverwriteAnotherDecisionUsingOldVersion() {
		var before = inspect();
		decide(request("CONFIRMED"));
		assertThatThrownBy(() -> decide(new DecisionRequest(0L, before.evidenceHash(), "DEFERRED", null, null))).isInstanceOf(BusinessException.class);
		assertThat(revisions()).isEqualTo(1);
	}

	@Test
	void deferringRevokesForecastAndPreservesHistory() {
		decide(request("CONFIRMED"));
		var after = inspect();
		var deferred = decide(new DecisionRequest(1L, after.evidenceHash(), "DEFERRED", null, null));
		assertThat(deferred.effectiveDeductionRate()).isNull();
		assertThat(service.forecast(9239, 92390, posPublicId, bankPublicId, 100_000, today.plusDays(1))).isEmpty();
		assertThat(revisions()).isEqualTo(2);
	}

	@Test
	void noEvidenceAllowsOnlyExplicitManualAssumption() {
		jdbc.update("UPDATE financial.cash_flow_event SET user_confirmed=false WHERE source_record_id IN (SELECT source_record_id FROM financial.source_record WHERE data_source_id=?)", bankId);
		assertThat(inspect().estimate().status()).isEqualTo(Status.INSUFFICIENT_DATA);
		assertThatThrownBy(() -> decide(request("CONFIRMED"))).isInstanceOf(BusinessException.class);
		var result = decide(new DecisionRequest(0L, inspect().evidenceHash(), "MODIFIED", new BigDecimal("0.025"), 3));
		assertThat(result.status()).isEqualTo("MODIFIED");
	}

	@Test
	void rejectsWrongScopeAndMixedMockSources() {
		assertThatThrownBy(() -> service.inspect(9238, 92390, posPublicId, bankPublicId)).isInstanceOf(BusinessException.class);
		assertThatThrownBy(() -> service.inspect(9239, 92391, posPublicId, bankPublicId)).isInstanceOf(BusinessException.class);
		jdbc.update("UPDATE financial.data_source SET is_mock=true WHERE data_source_id=?", bankId);
		assertThatThrownBy(this::inspect).isInstanceOf(BusinessException.class);
	}

	@Test
	void ignoresExcludedExpectedAndUnconfirmedBankRows() {
		jdbc.update("UPDATE financial.cash_flow_event SET is_excluded=true WHERE source_record_id IN (SELECT source_record_id FROM financial.source_record WHERE data_source_id=?)", bankId);
		assertThat(inspect().estimate().effectiveDeductionRate()).isNull();
	}

	@Test
	void invalidManualValuesAreRejected() {
		String hash = inspect().evidenceHash();
		for (BigDecimal rate : List.of(new BigDecimal("-0.01"), BigDecimal.ONE, new BigDecimal("0.1234567"))) {
			assertThatThrownBy(() -> decide(new DecisionRequest(0L, hash, "MODIFIED", rate, 2))).isInstanceOf(BusinessException.class);
		}
		assertThatThrownBy(() -> decide(new DecisionRequest(0L, hash, "MODIFIED", BigDecimal.ZERO, -1))).isInstanceOf(BusinessException.class);
		assertThatThrownBy(() -> decide(new DecisionRequest(0L, hash, "CONFIRMED", BigDecimal.ZERO, 1))).isInstanceOf(BusinessException.class);
	}

	@Test
	void concurrentSameDecisionHasOneAuditRevision() throws Exception {
		var request = request("CONFIRMED");
		try (var executor = Executors.newFixedThreadPool(2)) {
			Callable<Long> call = () -> decide(request).version();
			for (var result : executor.invokeAll(List.of(call, call))) assertThat(result.get()).isEqualTo(1L);
		}
		assertThat(revisions()).isEqualTo(1);
	}

	@Test
	void confirmedFutureForecastDoesNotWriteActualOrExpectedLedger() {
		long count = jdbc.queryForObject("SELECT count(*) FROM financial.cash_flow_event", Long.class);
		assertThat(service.forecast(9239, 92390, posPublicId, bankPublicId, 125, today.plusDays(1))).isEmpty();
		decide(request("CONFIRMED"));
		var forecast = service.forecast(9239, 92390, posPublicId, bankPublicId, 125, today.plusDays(1)).orElseThrow();
		assertThat(forecast.deductionAmount()).isEqualTo(3);
		assertThat(forecast.expectedNetAmount()).isEqualTo(122);
		assertThat(forecast.expectedOn()).isEqualTo(today.plusDays(3));
		assertThat(forecast.flowStatus()).isEqualTo("EXPECTED");
		assertThat(forecast.assumptionVersion()).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.cash_flow_event", Long.class)).isEqualTo(count);
		assertThatThrownBy(() -> service.forecast(9239, 92390, posPublicId, bankPublicId, 125, today.minusDays(1))).isInstanceOf(BusinessException.class);
	}

	private long source(String id, String type) {
		return jdbc.queryForObject("""
				INSERT INTO financial.data_source (business_id,store_id,source_type,connection_status,created_at,
				updated_at,is_mock,public_id,provides_item_level_sales)
				VALUES (9239,92390,?,'CONNECTED',now(),now(),false,?,false) RETURNING data_source_id
				""", Long.class, type, id);
	}

	@AfterEach
	void removeOwnFixtures() {
		jdbc.update("DELETE FROM financial.settlement_assumption_revision WHERE pos_source_id=?", posId);
		jdbc.update("DELETE FROM financial.settlement_assumption WHERE pos_source_id=?", posId);
		jdbc.update("DELETE FROM financial.cash_flow_event WHERE source_record_id IN (SELECT source_record_id FROM financial.source_record WHERE data_source_id=?)", bankId);
		jdbc.update("DELETE FROM financial.pos_daily_sales WHERE data_source_id=?", posId);
		jdbc.update("DELETE FROM financial.source_record WHERE data_source_id IN (?,?)", posId, bankId);
		jdbc.update("DELETE FROM financial.data_source WHERE data_source_id IN (?,?)", posId, bankId);
	}

	private SettlementAssumptionService.View inspect() { return service.inspect(9239, 92390, posPublicId, bankPublicId); }
	private SettlementAssumptionService.Decision decide(DecisionRequest request) { return service.decide(9239, 92390, posPublicId, bankPublicId, request, 1239); }
	private DecisionRequest request(String status) { return new DecisionRequest(0L, inspect().evidenceHash(), status, null, null); }
	private int revisions() { return jdbc.queryForObject("SELECT count(*) FROM financial.settlement_assumption_revision WHERE pos_source_id=?", Integer.class, posId); }
}
