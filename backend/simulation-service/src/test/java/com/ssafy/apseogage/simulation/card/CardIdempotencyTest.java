package com.ssafy.apseogage.simulation.card;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.card.application.CardStorageService;
import com.ssafy.apseogage.simulation.card.application.CardStorageService.Scope;
import com.ssafy.apseogage.simulation.card.domain.CardEffectSnapshot;
import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardIdempotencyRepository;
import com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardSnapshotRepository;
import com.ssafy.apseogage.simulation.card.presentation.InternalCardController;
import com.ssafy.apseogage.simulation.common.web.InternalContext;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.scenario.infrastructure.JdbcScenarioVersionRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * CARD-02 멱등성 (S15P21A308-300, Spec 결정 ⑧). 실제 PostgreSQL 트랜잭션·잠금을 쓴다.
 *
 * <p>이 클래스가 막는 사고는 하나다 — <b>201 응답을 못 받은 클라이언트가 화면을 새로 읽고 저장을
 * 다시 눌러 카드가 두 장 생기는 것.</b> {@code If-Match} 는 "같은 ETag 재전송" 만 막고 이 경로는
 * 막지 못한다. {@link #replayWithRefreshedIfMatchReturnsSameCard} 가 그 시나리오 자체다.
 */
@Testcontainers
class CardIdempotencyTest {

	@Container
	static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17.11")
			.withDatabaseName("card_idempotency").withInitScript("db/init-test-schema.sql");

	static AnnotationConfigApplicationContext context;
	static JdbcTemplate jdbc;
	static CardStorageService service;
	static final Scope SCOPE = new Scope(7, 77, 42);
	static final OffsetDateTime NOW = OffsetDateTime.parse("2026-09-15T12:00:00+09:00");
	static final String KEY = "4e2b8c1a-0000-4000-8000-000000000001";
	static final String HASH = "hash-of-canonical-body";

	@TestConfiguration
	@EnableTransactionManagement
	static class Config {
		@Bean DataSource dataSource() {
			return new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
		}
		@Bean DataSourceTransactionManager transactionManager(DataSource source) {
			return new DataSourceTransactionManager(source);
		}
		@Bean JdbcCardSnapshotRepository cards(DataSource source) { return new JdbcCardSnapshotRepository(source); }
		@Bean JdbcScenarioVersionRepository versions(DataSource source) { return new JdbcScenarioVersionRepository(source); }
		@Bean JdbcCardIdempotencyRepository idempotency(DataSource source) { return new JdbcCardIdempotencyRepository(source); }
		@Bean CardStorageService service(JdbcCardSnapshotRepository cards, JdbcScenarioVersionRepository versions,
				JdbcCardIdempotencyRepository idempotency) {
			return new CardStorageService(cards, versions, idempotency, Clock.fixed(NOW.toInstant(), ZoneId.of("Asia/Seoul")));
		}
	}

	@BeforeAll
	static void open() {
		Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
				.schemas("simulation").defaultSchema("simulation").table("flyway_schema_history_simulation")
				.locations("classpath:db/migration").load().migrate();
		context = new AnnotationConfigApplicationContext(Config.class);
		jdbc = new JdbcTemplate(context.getBean(DataSource.class));
		service = context.getBean(CardStorageService.class);
	}

	@AfterAll
	static void close() {
		if (context != null) context.close();
	}

	@BeforeEach
	void seed() {
		jdbc.execute("TRUNCATE simulation.scenario CASCADE");
		scenario("scn_one");
		scenario("scn_two");
	}

	@Test
	@DisplayName("같은 키·같은 본문 재시도는 카드를 하나만 만들고 200(reused)으로 같은 cardId 를 돌려준다")
	void sameKeySameBodyCreatesOneCard() {
		var first = service.add(SCOPE, "scn_one", 1, input(), KEY, HASH);
		var second = service.add(SCOPE, "scn_one", 2, input(), KEY, HASH);

		assertThat(first.reused()).isFalse();
		assertThat(second.reused()).isTrue();
		assertThat(second.cardId()).isEqualTo(first.cardId());
		assertThat(cardCount("scn_one")).as("카드는 하나여야 한다").isEqualTo(1);
		assertThat(second.snapshot().cards()).hasSize(1);
	}

	@Test
	@DisplayName("201 을 못 받아 ETag 를 새로 읽고 재시도해도 카드가 둘 생기지 않는다 — 이 이슈가 막는 경로")
	void replayWithRefreshedIfMatchReturnsSameCard() {
		var first = service.add(SCOPE, "scn_one", 1, input(), KEY, HASH);
		long refreshed = first.snapshot().scenarioVersion(); // 클라이언트가 GET 으로 다시 읽은 값

		var retried = service.add(SCOPE, "scn_one", refreshed, input(), KEY, HASH);

		assertThat(retried.reused()).isTrue();
		assertThat(retried.cardId()).isEqualTo(first.cardId());
		assertThat(cardCount("scn_one")).isEqualTo(1);
	}

	@Test
	@DisplayName("멱등 판정이 If-Match 비교보다 앞선다 — 낡은 버전으로 재시도해도 409 가 아니라 200 이다")
	void replayBeatsVersionConflict() {
		var first = service.add(SCOPE, "scn_one", 1, input(), KEY, HASH);
		service.update(SCOPE, "scn_one", first.snapshot().scenarioVersion(), first.cardId(),
				com.ssafy.apseogage.simulation.card.domain.CardPatch.builder()
						.title(com.ssafy.apseogage.simulation.card.domain.CardPatch.Change.of("Edited")).build());

		// 클라이언트가 들고 있는 expectedVersion(1)은 이제 두 번 낡았다.
		var retried = service.add(SCOPE, "scn_one", 1, input(), KEY, HASH);

		assertThat(retried.reused()).isTrue();
		assertThat(retried.cardId()).isEqualTo(first.cardId());
		assertThat(cardCount("scn_one")).isEqualTo(1);
	}

	@Test
	@DisplayName("같은 키에 다른 본문이면 409 IDEMPOTENCY_KEY_REUSED 이고 아무것도 저장되지 않는다")
	void sameKeyDifferentBodyConflicts() {
		service.add(SCOPE, "scn_one", 1, input(), KEY, HASH);

		assertThatThrownBy(() -> service.add(SCOPE, "scn_one", 2, input(), KEY, "different-hash"))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED);
		assertThat(cardCount("scn_one")).isEqualTo(1);
	}

	@Test
	@DisplayName("멱등 범위는 시나리오다 — 다른 시나리오에 같은 키를 쓰면 별개 카드가 만들어진다")
	void keyIsScopedToScenario() {
		var one = service.add(SCOPE, "scn_one", 1, input(), KEY, HASH);
		var two = service.add(SCOPE, "scn_two", 1, input(), KEY, HASH);

		assertThat(two.reused()).isFalse();
		assertThat(two.cardId()).isNotEqualTo(one.cardId());
		assertThat(cardCount("scn_one")).isEqualTo(1);
		assertThat(cardCount("scn_two")).isEqualTo(1);
	}

	@Test
	@DisplayName("같은 키로 동시에 들어와도 카드는 하나다 — 잠금 안에서 판정하므로 진 쪽도 재사용을 본다")
	void concurrentSameKeyCreatesOneCard() throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(4);
		try {
			List<Callable<String>> calls = List.of(attempt(), attempt(), attempt(), attempt());
			var outcomes = pool.invokeAll(calls).stream().map(f -> {
				try { return f.get(); } catch (Exception e) { return "ERROR:" + rootCause(e); }
			}).toList();

			assertThat(cardCount("scn_one")).as("동시 4건이어도 카드는 하나여야 한다").isEqualTo(1);
			assertThat(outcomes).as("실패는 VERSION_CONFLICT 뿐이어야 한다 — 중복 생성이나 500 이 아니다")
					.allSatisfy(o -> assertThat(o).matches("card_[A-Za-z0-9]+|ERROR:VERSION_CONFLICT"));
			assertThat(outcomes).anyMatch(o -> o.startsWith("card_"));
		} finally {
			pool.shutdownNow();
		}
	}

	@Test
	@DisplayName("그 카드가 CARD-04 로 지워진 뒤 같은 키가 오면 404 다 — 지운 카드를 되살리지 않는다")
	void replayAfterDeleteIsNotFound() {
		var first = service.add(SCOPE, "scn_one", 1, input(), KEY, HASH);
		service.delete(SCOPE, "scn_one", first.snapshot().scenarioVersion(), first.cardId());

		assertThatThrownBy(() -> service.add(SCOPE, "scn_one", 3, input(), KEY, HASH))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
		assertThat(cardCount("scn_one")).isZero();
	}

	@Test
	@DisplayName("키가 없으면 400 이다 — 저장 계층도 스스로 거절한다")
	void missingKeyIsRejected() {
		assertThatThrownBy(() -> service.add(SCOPE, "scn_one", 1, input(), null, HASH))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.VALIDATION_ERROR);
		assertThat(cardCount("scn_one")).isZero();
	}

	// ── 픽스처 ──
	@Test
	void patchConfirmationCanCompleteAndReopenPersistedCard() {
		var created = service.add(SCOPE, "scn_one", 1,
				input().toBuilder().userConfirmed(false)
						.effects(List.of(effect().toBuilder().userConfirmed(false).build())).build(), KEY, HASH);
		var controller = new InternalCardController(service,
				Clock.fixed(NOW.toInstant(), ZoneId.of("Asia/Seoul")));
		var scope = new InternalContext(7, 77, 42L, "gateway-api");
		var json = JsonMapper.builder().build();
		var unchanged = controller.patch("scn_one", created.cardId(), scope, "2", json.readTree("{\"title\":\"Edited\"}"));
		assertThat(unchanged.getBody().missingFields()).contains("confirmedByUser");
		var body = json.createObjectNode();
		var effects = json.createArrayNode();
		var effect = (ObjectNode) json.valueToTree(unchanged.getBody().effects().get(0));
		effect.put("confirmedByUser", true);
		effects.add(effect);
		body.set("effects", effects);
		var confirmed = controller.patch("scn_one", created.cardId(), scope, "3", body);
		assertThat(confirmed.getBody().status()).isEqualTo("READY");
		assertThat(confirmed.getBody().missingFields()).isEmpty();
		assertThat(service.read(SCOPE, "scn_one").cards().get(0).userConfirmed()).isTrue();
		effect.put("confirmedByUser", false);
		var reopened = controller.patch("scn_one", created.cardId(), scope, "4", body);
		assertThat(reopened.getBody().status()).isEqualTo("INCOMPLETE");
		assertThat(reopened.getBody().missingFields()).contains("confirmedByUser", "effects[0].confirmedByUser");
	}

	@Test
	void durationOnlyPatchRejectsLegacyRepeatedRunsWithoutAdvancingVersion() {
		// BR-047 — 카드는 한 번 실행한다. 예전 반복 회차 카드는 기간만 바꿔 다시 저장할 수 없다.
		var months = List.of(input().executionMonths().get(0),
				new CardSnapshot.ExecutionMonth(YearMonth.of(2026, 12), "USER_SELECTED", true, NOW, "chosen", 1, NOW));
		var legacy = service.add(SCOPE, "scn_one", 1, input().toBuilder().executionMonths(months).build(), KEY, HASH);
		var controller = new InternalCardController(service,
				Clock.fixed(NOW.toInstant(), ZoneId.of("Asia/Seoul")));
		var scope = new InternalContext(7, 77, 42L, "gateway-api");
		var json = JsonMapper.builder().build();
		assertThatThrownBy(() -> controller.patch("scn_one", legacy.cardId(), scope, "2",
				json.readTree("{\"runDurationMonths\":2}")))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode()).isEqualTo(ErrorCode.INVALID_EXECUTION_MONTHS);
		assertThat(service.read(SCOPE, "scn_one").scenarioVersion()).isEqualTo(2);
		assertThat(service.read(SCOPE, "scn_one").cards().get(0).runDurationMonths()).isEqualTo(1);
	}

	@Test
	void durationOnlyPatchKeepsTheSingleStartEvenPastTheYear() {
		var created = service.add(SCOPE, "scn_one", 1, input(), KEY, HASH);
		var controller = new InternalCardController(service,
				Clock.fixed(NOW.toInstant(), ZoneId.of("Asia/Seoul")));
		var scope = new InternalContext(7, 77, 42L, "gateway-api");
		var json = JsonMapper.builder().build();
		controller.patch("scn_one", created.cardId(), scope, "2", json.readTree("{\"runDurationMonths\":12}"));
		assertThat(service.read(SCOPE, "scn_one").cards().get(0).runDurationMonths()).isEqualTo(12);
		assertThat(service.read(SCOPE, "scn_one").cards().get(0).executionMonths())
				.isEqualTo(created.snapshot().cards().get(0).executionMonths());
		var cleared = controller.patch("scn_one", created.cardId(), scope, "3", json.readTree("{\"runDurationMonths\":null}"));
		assertThat(cleared.getBody().status()).isEqualTo("INCOMPLETE");
		assertThat(cleared.getBody().runDurationMonths()).isNull();
		var switched = controller.patch("scn_one", created.cardId(), scope, "4",
				json.readTree("{\"scheduleMode\":\"AUTO_PLACED\",\"runDurationMonths\":3}"));
		assertThat(switched.getBody().executionMonths()).isEmpty();
	}

	private Callable<String> attempt() {
		return () -> service.add(SCOPE, "scn_one", 1, input(), KEY, HASH).cardId();
	}

	private static String rootCause(Exception e) {
		Throwable t = e;
		while (t.getCause() != null) t = t.getCause();
		return t instanceof BusinessException b ? b.errorCode().name() : t.getClass().getSimpleName();
	}

	private long cardCount(String scenarioPublicId) {
		Long count = jdbc.queryForObject("""
				SELECT count(*) FROM simulation.scenario_card c
				  JOIN simulation.scenario_version v ON v.scenario_version_id = c.scenario_version_id
				  JOIN simulation.scenario s ON s.scenario_id = v.scenario_id AND s.current_version_id = v.scenario_version_id
				 WHERE s.public_id = ?""", Long.class, scenarioPublicId);
		return count == null ? 0 : count;
	}

	private void scenario(String publicId) {
		Long scenario = jdbc.queryForObject("""
				INSERT INTO simulation.scenario(business_id,store_id,created_by_user_id,name,status,created_at,updated_at,public_id)
				VALUES(77,42,7,'Draft','DRAFT',now(),now(),?) RETURNING scenario_id""", Long.class, publicId);
		Long version = jdbc.queryForObject("""
				INSERT INTO simulation.scenario_version(scenario_id,base_twin_version_id,version_no,created_at,created_by_user_id,
				  operation_mode,wizard_step,reserve_policy_type,reserve_floor_amount,reserve_basis,effective_reserve_amount,
				  reserve_source,operating_policy)
				VALUES(?,14,1,now(),7,'BALANCED','CARDS','PROFILE',300000,'legacy-basis',300000,'PROFILE',
				  '{"profileType":"MAX_REVENUE","reserveRatio":null,"basis":"BASELINE_REVENUE","targetMetric":"MONTH_END_CASH_BALANCE","policyVersion":"V6_20260908"}')
				RETURNING scenario_version_id""", Long.class, scenario);
		jdbc.update("UPDATE simulation.scenario SET current_version_id=? WHERE scenario_id=?", version, scenario);
	}

	private static CardSnapshot input() {
		return CardSnapshot.builder().kind("DECISION").actionType("ADVERTISING").title("Campaign")
				.source("USER_INPUT").locked(false).enabled(true).userConfirmed(true).scheduleMode("USER_SELECTED")
				.creationMethod("DIRECT").runDurationMonths(1).effects(List.of(effect()))
				.executionMonths(List.of(new CardSnapshot.ExecutionMonth(YearMonth.of(2026, 10), "USER_SELECTED", true, NOW, "chosen", 0, NOW)))
				.allowedMonths(List.of()).build();
	}

	private static CardEffectSnapshot effect() {
		return CardEffectSnapshot.builder().name("Cost").direction("OUT").effectType("ONE_TIME")
				.inputMode("DIRECT").valueType("AMOUNT").unit("AMOUNT").amount(15000L).recurrence("NONE")
				.paymentTerms("{\"mode\":\"LUMP_SUM\",\"installmentMonths\":1,\"upfrontRate\":0}")
				.startOffsetMonth(0).durationMonths(1).displayOrder(0).effectSource("USER").userConfirmed(true)
				.periodAnchor("EACH_EXECUTION").effectRole("DIRECT").enabled(true).valueDirection("INCREASE")
				.valueOperation("DELTA").scopeType("STORE").changeCause("COST_CHANGE")
				.costLink("{\"driver\":\"FIXED\"}").minimumValue(null).maximumValue(null).rate((BigDecimal) null).build();
	}
}
