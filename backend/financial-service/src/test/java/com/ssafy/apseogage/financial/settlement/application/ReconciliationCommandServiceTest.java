package com.ssafy.apseogage.financial.settlement.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.settlement.infrastructure.SettlementMatchChangeRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * 수동 대사 연결과 해제 (BE-017 · {@code SET-03}·{@code SET-04} · FR-REC-006·008).
 *
 * <h2>왜 실제 DB 인가</h2>
 * 이 작업이 기대는 것 넷이 전부 DB 에 있다 — V21 의 (예정, 입금) 유니크, V24 의 입금 유니크,
 * V24 의 이력 테이블, BE-016 의 {@code restoreCashBalance} 가 요구하는
 * {@code NOT EXISTS} 다. 마지막 것은 순서를 어기면 갱신이 조용히 0 이 되고 단위 테스트로는
 * 그 침묵을 볼 수 없다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class ReconciliationCommandServiceTest {

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");
	private static final long BUSINESS = 9840L;
	private static final long STORE = 9841L;
	private static final long ACTOR = 7L;

	@Autowired
	private ReconciliationCommandService command;

	@Autowired
	private SettlementMatchChangeRepository changes;

	@Autowired
	private Clock clock;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private SettlementQueryService query;

	@Autowired
	private javax.sql.DataSource dataSource;

	@Autowired
	private SettlementMatchWriter automaticWriter;

	@Autowired
	private com.ssafy.apseogage.financial.twin.infrastructure.TwinCoverageReader coverage;

	@Autowired
	private com.ssafy.apseogage.financial.settlement.infrastructure.SettlementQueryReader reader;

	@Test
	void staleAutomaticVerdictCannotAddSecondDepositAfterManualLink() {
		Fixture f = fixture(97_500L, 100_000L, expectedOn, 97_500L);
		String other = publicId(deposit(expectedOn, 97_500L));
		var expectation = reader.findExpectation(BUSINESS, STORE, f.expectedEventId).orElseThrow();
		var staleDeposit = reader.findDeposit(BUSINESS, STORE, other).orElseThrow();
		var verdict = com.ssafy.apseogage.financial.settlement.domain.SettlementMatchRule
				.decide(expectation, java.util.List.of(staleDeposit)).candidates().getFirst();
		command.link(BUSINESS, STORE, f.expectedEventId, f.depositEventId, null, ACTOR, "manual");
		assertThat(automaticWriter.link(expectation, verdict)).isEqualTo(SettlementMatchWriter.Result.ALREADY_PRESENT);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.settlement_match WHERE business_id=?",
				Integer.class, BUSINESS)).isEqualTo(1);
	}

	@Test
	void confirmedCashFlowUsesObservedStatus() {
		Fixture f = fixture(97_500L, 100_000L, expectedOn, 97_500L);
		command.link(BUSINESS, STORE, f.expectedEventId, f.depositEventId, null, ACTOR, "r1");
		assertThat(query.settlements(BUSINESS, STORE, null, null, null).content().getFirst()
				.cashFlowStatus()).isEqualTo("OBSERVED");
	}

	@Test
	void candidatePreservesOriginalOccurrenceTime() {
		Fixture f = fixture(97_500L, 100_000L, expectedOn, 97_500L);
		var occurredAt = expectedOn.atTime(14, 2).atZone(KST).toOffsetDateTime();
		jdbc.update("UPDATE financial.cash_flow_event SET occurred_at=? WHERE public_id=?", occurredAt, f.depositEventId);
		assertThat(query.reconciliations(BUSINESS, STORE, "UNMATCHED").getFirst()
				.candidateMatches().getFirst().occurredAt()).isEqualTo(occurredAt);
	}

	@Test
	void provisionalLinksStayVisibleInUnmatchedFilter() {
		Fixture f = fixture(97_500L, 100_000L, expectedOn, 97_500L);
		command.link(BUSINESS, STORE, f.expectedEventId, f.depositEventId, null, ACTOR, "r1");
		jdbc.update("UPDATE financial.settlement_match SET match_status='DELAYED' WHERE business_id=?", BUSINESS);
		jdbc.update("UPDATE financial.settlement_expectation SET settlement_status='DELAYED' WHERE business_id=?", BUSINESS);
		assertThat(query.reconciliations(BUSINESS, STORE, "UNMATCHED")).hasSize(1);
		assertThat(query.reconciliations(BUSINESS, STORE, "MATCHED")).isEmpty();
	}

	@Test
	void concurrentDepositsCannotShareOneExpectation() throws Exception {
		Fixture f = fixture(97_500L, 100_000L, expectedOn, 97_500L);
		String other = publicId(deposit(expectedOn, 97_500L));
		try (var connection = dataSource.getConnection(); var pool = Executors.newFixedThreadPool(2)) {
			connection.setAutoCommit(false);
			try (var statement = connection.createStatement()) {
				statement.execute("LOCK TABLE financial.settlement_match IN SHARE MODE");
			}
			var first = pool.submit(() -> tryLink(f.expectedEventId, f.depositEventId));
			var second = pool.submit(() -> tryLink(f.expectedEventId, other));
			try {
				org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(15)).until(() ->
					jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE datname=current_database() AND wait_event_type='Lock'", Integer.class) >= 2);
			} finally {
				connection.commit();
			}
			assertThat(first.get(15, TimeUnit.SECONDS) + second.get(15, TimeUnit.SECONDS)).isEqualTo(1);
		}
		assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.settlement_match WHERE business_id=?", Integer.class, BUSINESS)).isEqualTo(1);
		assertThat(query.settlements(BUSINESS, STORE, null, null, null).summary().expectedTotal()).isEqualTo(97_500L);
	}

	private int tryLink(String expected, String actual) {
		try {
			command.link(BUSINESS, STORE, expected, actual, null, ACTOR, "concurrent");
			return 1;
		} catch (BusinessException error) {
			assertThat(error.errorCode()).isEqualTo(ErrorCode.ALREADY_RECONCILED);
			return 0;
		}
	}

	@Test
	void idempotentReplayReturnsOriginalLinkAndRejectsChangedPayload() {
		Fixture f = fixture(97_500L, 100_000L, expectedOn, 97_500L);
		UUID key = UUID.randomUUID();
		var first = command.linkIdempotent(BUSINESS, STORE, f.expectedEventId, f.depositEventId, null, ACTOR, "r1", key);
		var replay = command.linkIdempotent(BUSINESS, STORE, f.expectedEventId, f.depositEventId, null, ACTOR, "r2", key);
		assertThat(first.replayed()).isFalse();
		assertThat(replay.replayed()).isTrue();
		assertThat(replay.linked()).isEqualTo(first.linked());
		assertThat(changes.countChanges(BUSINESS, f.expectationId)).isEqualTo(1);
		assertThatThrownBy(() -> command.linkIdempotent(BUSINESS, STORE, f.expectedEventId, f.depositEventId, "changed", ACTOR, "r3", key))
				.isInstanceOf(BusinessException.class).hasFieldOrPropertyWithValue("errorCode", ErrorCode.IDEMPOTENCY_KEY_REUSED);
		command.unlink(BUSINESS, STORE, first.linked().reconciliationId(), ACTOR, "r4");
		var removed = command.linkIdempotent(BUSINESS, STORE, f.expectedEventId, f.depositEventId, null, ACTOR, "r5", key);
		assertThat(removed.replayed()).isTrue();
		assertThat(removed.linked().status()).isEqualTo("UNMATCHED");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.settlement_match WHERE business_id=?", Integer.class, BUSINESS)).isZero();
	}

	private long posSourceId;
	private long bankSourceId;
	private LocalDate salesDate;
	private LocalDate expectedOn;

	@BeforeEach
	void setUp() {
		jdbc.update("DELETE FROM financial.reconciliation_request_receipt WHERE business_id = ?", BUSINESS);
		jdbc.update("DELETE FROM financial.settlement_match_change WHERE business_id = ?", BUSINESS);
		jdbc.update("DELETE FROM financial.settlement_match WHERE business_id = ?", BUSINESS);
		jdbc.update("DELETE FROM financial.settlement_expectation WHERE business_id = ?", BUSINESS);
		jdbc.update("DELETE FROM financial.cash_flow_event WHERE business_id = ?", BUSINESS);
		jdbc.update("DELETE FROM financial.source_record WHERE business_id = ?", BUSINESS);
		jdbc.update("DELETE FROM financial.data_source WHERE business_id = ?", BUSINESS);

		posSourceId = dataSource("POS", "POS_STANDARD_FILE");
		bankSourceId = dataSource("BANK_ACCOUNT", "SSAFY_FINANCE");
		salesDate = LocalDate.of(2026, 3, 2);
		expectedOn = salesDate.plusDays(2);
	}

	// ── SET-03 연결 ─────────────────────────────────────────────

	@Test
	@DisplayName("금액이 맞으면 사유 없이 연결한다 (FR-REC-008)")
	void linksWithoutReasonWhenAmountMatches() {
		Fixture f = fixture(97_500L, 100_000L, expectedOn, 97_500L);

		var linked = command.link(BUSINESS, STORE, f.expectedEventId, f.depositEventId,
				null, ACTOR, "req-1");

		assertThat(linked.reconciliationId()).startsWith("rcn_");
		assertThat(linked.status()).isEqualTo("MATCHED");
		assertThat(linked.diffAmount()).as("계약 축은 실제 − 예정이다").isZero();
		assertThat(linked.lagDays()).as("저장 축은 매출일 기준이다").isEqualTo(2L);
		assertThat(linked.twinRebuildRequired()).isTrue();
		assertThat(status(f.expectationId)).isEqualTo("MATCHED");
	}

	@Test
	@DisplayName("수동 연결은 match_method 가 MANUAL 이고 점수를 매기지 않는다")
	void manualLinkHasNoScore() {
		Fixture f = fixture(97_500L, 100_000L, expectedOn, 97_500L);

		command.link(BUSINESS, STORE, f.expectedEventId, f.depositEventId, null, ACTOR, "req-1");

		assertThat(jdbc.queryForObject("SELECT match_method FROM financial.settlement_match"
				+ " WHERE business_id = ?", String.class, BUSINESS)).isEqualTo("MANUAL");
		assertThat(jdbc.queryForObject("SELECT confidence FROM financial.settlement_match"
				+ " WHERE business_id = ?", java.math.BigDecimal.class, BUSINESS))
				.as("사람이 고른 연결이라 점수가 없다. NULL 이 모른다는 뜻이다").isNull();
	}

	@Test
	@DisplayName("허용 오차를 넘고 사유가 없으면 422 다 (RECONCILIATION_AMOUNT_MISMATCH)")
	void beyondToleranceWithoutReasonIsRejected() {
		Fixture f = fixture(97_500L, 100_000L, expectedOn, 90_000L);

		assertThatThrownBy(() -> command.link(BUSINESS, STORE, f.expectedEventId,
				f.depositEventId, null, ACTOR, "req-1"))
				.isInstanceOf(BusinessException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.RECONCILIATION_AMOUNT_MISMATCH);
	}

	@Test
	@DisplayName("허용 오차를 넘어도 사유가 있으면 연결한다 — 그것이 수동 연결의 존재 이유다")
	void beyondToleranceWithReasonIsAccepted() {
		Fixture f = fixture(97_500L, 100_000L, expectedOn, 90_000L);

		var linked = command.link(BUSINESS, STORE, f.expectedEventId, f.depositEventId,
				"배달 정산 분할 입금", ACTOR, "req-1");

		assertThat(linked.status()).isEqualTo("MATCHED");
		assertThat(linked.diffAmount()).isEqualTo(-7_500L);
		assertThat(jdbc.queryForObject("SELECT reason FROM financial.settlement_match_change"
				+ " WHERE business_id = ?", String.class, BUSINESS)).isEqualTo("배달 정산 분할 입금");
	}

	@Test
	@DisplayName("같은 입금을 다른 예정에 또 붙이면 409 다 — 티켓의 동일 입금 중복 매칭 차단")
	void depositCannotBeLinkedTwice() {
		Fixture first = fixture(97_500L, 100_000L, expectedOn, 97_500L);
		long second = expectation(97_500L, 100_000L);

		command.link(BUSINESS, STORE, first.expectedEventId, first.depositEventId, null, ACTOR, "r1");

		assertThatThrownBy(() -> command.link(BUSINESS, STORE, eventPublicId(second),
				first.depositEventId, null, ACTOR, "r2"))
				.isInstanceOf(BusinessException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.ALREADY_RECONCILED);
	}

	@Test
	@DisplayName("한 예정에 입금 둘을 붙이지 않는다 — PARTIAL 판정 규칙이 없다 (OI-067)")
	void expectationCannotTakeASecondDeposit() {
		Fixture f = fixture(97_500L, 100_000L, expectedOn, 97_500L);
		long otherDeposit = deposit(expectedOn, 97_500L);

		command.link(BUSINESS, STORE, f.expectedEventId, f.depositEventId, null, ACTOR, "r1");

		assertThatThrownBy(() -> command.link(BUSINESS, STORE, f.expectedEventId,
				publicId(otherDeposit), null, ACTOR, "r2"))
				.isInstanceOf(BusinessException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.ALREADY_RECONCILED);
	}

	@Test
	@DisplayName("동시 요청 둘이 같은 입금을 각자 다른 예정에 붙이지 못한다 — V24 유니크가 막는다")
	void concurrentLinksOnTheSameDepositAreBlocked() throws Exception {
		Fixture f = fixture(97_500L, 100_000L, expectedOn, 97_500L);
		long second = expectation(97_500L, 100_000L);
		String secondEvent = eventPublicId(second);

		CountDownLatch start = new CountDownLatch(1);
		AtomicInteger linked = new AtomicInteger();
		AtomicInteger rejected = new AtomicInteger();
		ExecutorService pool = Executors.newFixedThreadPool(2);
		for (String expectedEvent : new String[] {f.expectedEventId, secondEvent}) {
			pool.submit(() -> {
				try {
					start.await();
					command.link(BUSINESS, STORE, expectedEvent, f.depositEventId, null, ACTOR, "c");
					linked.incrementAndGet();
				}
				catch (Exception rejectedOrInterrupted) {
					rejected.incrementAndGet();
				}
			});
		}
		start.countDown();
		pool.shutdown();
		assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();

		assertThat(linked.get()).as("하나만 성공해야 한다").isEqualTo(1);
		assertThat(rejected.get()).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.settlement_match"
				+ " WHERE business_id = ?", Integer.class, BUSINESS)).isEqualTo(1);
	}

	@Test
	@DisplayName("수동 연결도 예정을 잔액에서 뺀다 (FR-REC-006 · BR-003)")
	void manualLinkSuppressesCashBalance() {
		Fixture f = fixture(97_500L, 100_000L, expectedOn, 97_500L);
		assertThat(cashTotal()).isEqualTo(195_000L);

		command.link(BUSINESS, STORE, f.expectedEventId, f.depositEventId, null, ACTOR, "r1");

		assertThat(cashTotal()).as("실제 입금 하나만 남는다").isEqualTo(97_500L);
	}

	@Test
	@DisplayName("연결 이력이 남는다 — 누가 언제 무엇을 이었나 (FR-REC-008)")
	void linkIsRecorded() {
		Fixture f = fixture(97_500L, 100_000L, expectedOn, 97_500L);

		command.link(BUSINESS, STORE, f.expectedEventId, f.depositEventId, null, ACTOR, "req-9");

		assertThat(changes.countChanges(BUSINESS, f.expectationId)).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT change_kind FROM financial.settlement_match_change"
				+ " WHERE business_id = ?", String.class, BUSINESS)).isEqualTo("MANUAL_LINK");
		assertThat(jdbc.queryForObject("SELECT actor_user_id FROM financial.settlement_match_change"
				+ " WHERE business_id = ?", Long.class, BUSINESS)).isEqualTo(ACTOR);
		assertThat(jdbc.queryForObject("SELECT request_id FROM financial.settlement_match_change"
				+ " WHERE business_id = ?", String.class, BUSINESS)).isEqualTo("req-9");
	}

	@Test
	@DisplayName("없는 이벤트를 지목하면 404 다")
	void unknownEventIsNotFound() {
		Fixture f = fixture(97_500L, 100_000L, expectedOn, 97_500L);

		assertThatThrownBy(() -> command.link(BUSINESS, STORE, "cfe_nope", f.depositEventId,
				null, ACTOR, "r1"))
				.isInstanceOf(BusinessException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.EVENT_NOT_FOUND);
	}

	// ── SET-04 해제 ─────────────────────────────────────────────

	@Test
	@DisplayName("해제하면 연결이 사라지고 상태가 UNMATCHED 로 돌아온다")
	void unlinkRemovesTheMatch() {
		Fixture f = fixture(97_500L, 100_000L, expectedOn, 97_500L);
		var linked = command.link(BUSINESS, STORE, f.expectedEventId, f.depositEventId,
				null, ACTOR, "r1");
		var scope = new com.ssafy.apseogage.financial.twin.domain.TwinScope(BUSINESS, STORE);
		assertThat(coverage.read(scope).unmatchedSettlementCount()).isZero();

		command.unlink(BUSINESS, STORE, linked.reconciliationId(), ACTOR, "r2");

		assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.settlement_match"
				+ " WHERE business_id = ?", Integer.class, BUSINESS)).isZero();
		assertThat(status(f.expectationId)).isEqualTo("UNMATCHED");
		assertThat(coverage.read(scope).unmatchedSettlementCount()).isEqualTo(1);
	}

	@Test
	@DisplayName("해제하면 잔액이 돌아온다 — restoreCashBalance 가 삭제 뒤에 불려야 한다 (FR-REC-006)")
	void unlinkRestoresCashBalance() {
		Fixture f = fixture(97_500L, 100_000L, expectedOn, 97_500L);
		var linked = command.link(BUSINESS, STORE, f.expectedEventId, f.depositEventId,
				null, ACTOR, "r1");
		assertThat(cashTotal()).isEqualTo(97_500L);

		command.unlink(BUSINESS, STORE, linked.reconciliationId(), ACTOR, "r2");

		assertThat(cashTotal()).as("예정이 다시 잔액에 든다").isEqualTo(195_000L);
	}

	@Test
	@DisplayName("자동 매칭이 만든 연결도 해제할 수 있다 — 오매칭 해제가 이 API 의 목적이다")
	void autoMatchCanBeUnlinked() {
		Fixture f = fixture(97_500L, 100_000L, expectedOn, 97_500L);
		String publicId = PublicId.generate(PublicId.Prefix.RECONCILIATION).value();
		jdbc.update("INSERT INTO financial.settlement_match (settlement_expectation_id,"
				+ " actual_cash_flow_event_id, matched_amount, settlement_lag_days,"
				+ " amount_difference, confidence, match_method, match_status, created_at,"
				+ " updated_at, business_id, public_id)"
				+ " VALUES (?, ?, 97500, 2, 0, 1.0, 'AUTO', 'MATCHED', now(), now(), ?, ?)",
				f.expectationId, eventId(f.depositEventId), BUSINESS, publicId);
		jdbc.update("UPDATE financial.settlement_expectation SET settlement_status = 'MATCHED'"
				+ " WHERE settlement_expectation_id = ?", f.expectationId);

		command.unlink(BUSINESS, STORE, publicId, ACTOR, "r2");

		assertThat(status(f.expectationId)).isEqualTo("UNMATCHED");
		assertThat(jdbc.queryForObject("SELECT change_kind FROM financial.settlement_match_change"
				+ " WHERE business_id = ?", String.class, BUSINESS)).isEqualTo("MANUAL_UNLINK");
	}

	@Test
	@DisplayName("해제 이력에 지워진 rcn_ 이 남는다 — 행이 사라져도 무엇이었는지 안다")
	void unlinkKeepsTheDeletedPublicId() {
		Fixture f = fixture(97_500L, 100_000L, expectedOn, 97_500L);
		var linked = command.link(BUSINESS, STORE, f.expectedEventId, f.depositEventId,
				null, ACTOR, "r1");

		command.unlink(BUSINESS, STORE, linked.reconciliationId(), ACTOR, "r2");

		assertThat(jdbc.queryForList("SELECT match_public_id FROM financial.settlement_match_change"
				+ " WHERE business_id = ? ORDER BY settlement_match_change_id", String.class, BUSINESS))
				.containsExactly(linked.reconciliationId(), linked.reconciliationId());
	}

	@Test
	@DisplayName("없는 대사를 해제하면 404 다 — 이미 지운 것을 또 지워도 그렇다")
	void unknownReconciliationIsNotFound() {
		assertThatThrownBy(() -> command.unlink(BUSINESS, STORE, "rcn_nope", ACTOR, "r1"))
				.isInstanceOf(BusinessException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.RECONCILIATION_NOT_FOUND);
	}

	// ── 보조 ────────────────────────────────────────────────────

	private record Fixture(long expectationId, String expectedEventId, String depositEventId) {}

	private Fixture fixture(long expectedNet, long gross, LocalDate depositOn, long depositAmount) {
		long expectationId = expectation(expectedNet, gross);
		long depositId = deposit(depositOn, depositAmount);
		return new Fixture(expectationId, eventPublicId(expectationId), publicId(depositId));
	}

	private String status(long expectationId) {
		return jdbc.queryForObject("SELECT settlement_status FROM financial.settlement_expectation"
				+ " WHERE settlement_expectation_id = ?", String.class, expectationId);
	}

	private long cashTotal() {
		return jdbc.queryForObject("SELECT coalesce(sum(amount), 0) FROM financial.cash_flow_event"
				+ " WHERE business_id = ? AND affects_cash_balance", Long.class, BUSINESS);
	}

	private String eventPublicId(long expectationId) {
		return jdbc.queryForObject("SELECT x.public_id FROM financial.settlement_expectation e"
				+ " JOIN financial.cash_flow_event x ON x.cash_flow_event_id = e.cash_flow_event_id"
				+ " WHERE e.settlement_expectation_id = ?", String.class, expectationId);
	}

	private String publicId(long eventId) {
		return jdbc.queryForObject("SELECT public_id FROM financial.cash_flow_event"
				+ " WHERE cash_flow_event_id = ?", String.class, eventId);
	}

	private long eventId(String publicId) {
		return jdbc.queryForObject("SELECT cash_flow_event_id FROM financial.cash_flow_event"
				+ " WHERE public_id = ?", Long.class, publicId);
	}

	private long dataSource(String sourceType, String provider) {
		String publicId = PublicId.generate(PublicId.Prefix.DATA_SOURCE).value();
		jdbc.update("INSERT INTO financial.data_source"
				+ " (business_id, source_type, connection_status, is_mock, public_id,"
				+ "  provides_item_level_sales, provider, store_id, created_at, updated_at)"
				+ " VALUES (?, ?, 'CONNECTED', true, ?, false, ?, ?, now(), now())",
				BUSINESS, sourceType, publicId, provider, STORE);
		return jdbc.queryForObject("SELECT data_source_id FROM financial.data_source"
				+ " WHERE public_id = ?", Long.class, publicId);
	}

	private long expectation(long expectedNet, long gross) {
		long recordId = sourceRecord(posSourceId, "POS_SALE");
		long eventId = event(recordId, "EXPECTED", "POS", expectedNet, expectedOn);
		String publicId = PublicId.generate(PublicId.Prefix.SCHEDULE).value();
		jdbc.update("INSERT INTO financial.settlement_expectation"
				+ " (business_id, source_record_id, cash_flow_event_id, payment_channel, sales_date,"
				+ "  gross_amount, deduction_amount, expected_net_amount, expected_settlement_at,"
				+ "  settlement_status, created_at, updated_at, store_id, public_id)"
				+ " VALUES (?, ?, ?, 'CARD', ?, ?, ?, ?, ?, 'PENDING', now(), now(), ?, ?)",
				BUSINESS, recordId, eventId, salesDate, gross, gross - expectedNet, expectedNet,
				expectedOn.atStartOfDay(KST).toOffsetDateTime(), STORE, publicId);
		return jdbc.queryForObject("SELECT settlement_expectation_id FROM"
				+ " financial.settlement_expectation WHERE public_id = ?", Long.class, publicId);
	}

	private long deposit(LocalDate on, long amount) {
		return event(sourceRecord(bankSourceId, "BANK_TRANSACTION"), "OBSERVED", "BANK", amount, on);
	}

	private long sourceRecord(long dataSourceId, String recordType) {
		String external = "ext-" + UUID.randomUUID();
		jdbc.update("INSERT INTO financial.source_record"
				+ " (data_source_id, business_id, store_id, external_record_id, record_type,"
				+ "  received_at, record_status, created_at, updated_at)"
				+ " VALUES (?, ?, ?, ?, ?, now(), 'NORMALIZED', now(), now())",
				dataSourceId, BUSINESS, STORE, external, recordType);
		return jdbc.queryForObject("SELECT source_record_id FROM financial.source_record"
				+ " WHERE external_record_id = ?", Long.class, external);
	}

	private long event(long recordId, String flowStatus, String sourceType, long amount,
			LocalDate on) {
		String publicId = PublicId.generate(PublicId.Prefix.CASH_FLOW_EVENT).value();
		var at = on.atStartOfDay(KST).toOffsetDateTime();
		jdbc.update("INSERT INTO financial.cash_flow_event"
				+ " (business_id, store_id, source_record_id, event_type, direction, amount,"
				+ "  flow_status, occurred_at, expected_at, category, source_type,"
				+ "  affects_cash_balance, is_excluded, is_one_time, classification_source,"
				+ "  classification_version, user_confirmed, review_status, created_at, updated_at,"
				+ "  public_id)"
				+ " VALUES (?, ?, ?, 'SETTLEMENT', 'IN', ?, ?, ?, ?, 'UNKNOWN', ?, true, false,"
				+ "  false, 'UNCLASSIFIED', 1, false, 'NEEDS_REVIEW', now(), now(), ?)",
				BUSINESS, STORE, recordId, amount, flowStatus,
				"OBSERVED".equals(flowStatus) ? at : null,
				"EXPECTED".equals(flowStatus) ? at : null,
				sourceType, publicId);
		return jdbc.queryForObject("SELECT cash_flow_event_id FROM financial.cash_flow_event"
				+ " WHERE public_id = ?", Long.class, publicId);
	}
}
