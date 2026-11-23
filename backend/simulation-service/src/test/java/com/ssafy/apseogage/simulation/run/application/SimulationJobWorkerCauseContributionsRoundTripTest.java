package com.ssafy.apseogage.simulation.run.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.PostgresTestSupport;
import com.ssafy.apseogage.simulation.ai.explanation.application.ResultFactsPort;
import com.ssafy.apseogage.simulation.ai.explanation.domain.CauseContribution;
import com.ssafy.apseogage.simulation.ai.explanation.domain.ResultFacts;
import com.ssafy.apseogage.simulation.engine.domain.CashflowEntry;
import com.ssafy.apseogage.simulation.engine.domain.CauseAttribution;
import com.ssafy.apseogage.simulation.engine.domain.ComparisonDelta;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyProjection;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyProjectionInput;
import com.ssafy.apseogage.simulation.engine.domain.SimulationEngine;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;

/**
 * {@code cause_contributions} 왕복 — {@code SimulationJobWorker} 가 실제로 만드는 직렬화 결과를
 * {@code ResultExplanationReader} 가 그대로 읽는지 확인한다 (REVIEW HIGH-2a, 2026-09-11 재검토).
 *
 * <p><b>이전 테스트({@code ResultExplanationReaderIntegrationTest#causeContributionsRoundTripsWithWorkerShape})
 * 는 손으로 쓴 JSON 리터럴을 INSERT 했다.</b> {@code SimulationJobWorker#buildCauseContributionsJson}의
 * 키 이름이 바뀌어도 그 테스트는 통과했다 — 실제 직렬화 코드를 한 번도 부르지 않았기 때문이다.
 *
 * <p>이 테스트는 {@link CauseAttribution#compute}(실제 leave-one-out 계산)로 카드가 있는 진짜
 * {@link CauseAttribution}을 만들고, {@link SimulationJobWorker#buildCauseContributionsJson}
 * (패키지 전용, 이 테스트와 같은 패키지)으로 그 결과를 직렬화해 DB 에 저장한 뒤, {@link ResultFactsPort}
 * (={@code ResultExplanationReader})로 다시 읽어 4키(cardId·label·impactAmount·share)가 그대로
 * 보존되는지 확인한다.
 *
 * <p>Worker 실행 경로 자체(=job 전체 실행)에서 카드가 실제로 반영되는지는 BE-025-1 이후
 * {@code SimulationJobWorkerTest.CardEffects} 가 검증한다(카드 전개 배선, Spec 2026-09-15).
 * 카드가 없을 때의 "빈 배열" 케이스는
 * {@code SimulationJobWorkerTest.Persistence#baselineAndScenarioMonthlyMatchWithoutCards} 가 맡는다.
 * 이 테스트가 보는 것은 그 둘과 다른 층이다 — <b>직렬화·역직렬화 계약</b>(4키 보존)만 확인한다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class SimulationJobWorkerCauseContributionsRoundTripTest {

	private static final long BUSINESS_ID = 77L;
	private static final long STORE_ID = 42L;
	private static final long SCENARIO_ID = 510L;
	private static final long SCENARIO_VERSION_ID = 610L;
	private static final long VERSION_NO = 5L;
	private static final long USER_ID = 7L;
	private static final long JOB_ID = 710L;
	private static final long RUN_ID = 810L;
	private static final long RESULT_ID = 910L;
	private static final long TWIN_VERSION_ID = 1_410L;
	private static final long TWIN_VERSION_NO = 15L;
	private static final String RESULT_PUBLIC_ID = "res_01JAV8Q3M7XKPZ9WY2RTBCDEFK";

	private static final OffsetDateTime NOW =
			OffsetDateTime.of(2026, 9, 11, 9, 0, 0, 0, ZoneOffset.ofHours(9));
	private static final LocalDate BASE = LocalDate.of(2026, 9, 1);

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private ResultFactsPort reader;

	@Test
	@DisplayName("카드 2장의 leave-one-out 결과가 Worker 직렬화·Reader 역직렬화를 거쳐도 4키가 그대로다")
	void roundTripsRealCauseAttributionThroughWorkerSerialization() {
		CauseAttribution causeAttribution = computeRealCauseAttributionWithTwoCards();
		String json = SimulationJobWorker.buildCauseContributionsJson(objectMapper, causeAttribution);

		clean();
		insertScenario();
		insertVersion();
		insertJob();
		insertRun();
		insertResult(json);

		ResultFacts facts = reader.find(BUSINESS_ID, STORE_ID, RESULT_PUBLIC_ID).orElseThrow();

		assertThat(facts.causesUnavailable()).isFalse();
		assertThat(facts.causes()).hasSize(causeAttribution.cards().size());
		for (int i = 0; i < causeAttribution.cards().size(); i++) {
			CauseAttribution.CardAttribution expected = causeAttribution.cards().get(i);
			CauseContribution actual = facts.causes().get(i);
			assertThat(actual.cardPublicId()).isEqualTo(expected.cardPublicId());
			assertThat(actual.label()).isEqualTo(expected.label());
			assertThat(actual.impactAmount()).isEqualTo(expected.impactAmount().won());
			assertThat(actual.share()).isEqualByComparingTo(expected.share());
		}
	}

	private CauseAttribution computeRealCauseAttributionWithTwoCards() {
		SimulationEngine engine = new SimulationEngine();
		CashflowEntry adEntry = new CashflowEntry(BASE.plusDays(1), Money.of(-300_000L),
				CashflowEntry.Origin.SCENARIO, "ad", "CARD", null);
		CashflowEntry hireEntry = new CashflowEntry(BASE.plusMonths(1).plusDays(1), Money.of(-700_000L),
				CashflowEntry.Origin.SCENARIO, "hire", "CARD", null);
		MonthlyProjectionInput planInput = new MonthlyProjectionInput(STORE_ID, TWIN_VERSION_NO, BASE, BASE,
				Money.of(1_000_000L), Money.of(1_000_000L), Money.ZERO, Money.ZERO, Money.of(100_000L), null,
				YearMonth.from(BASE).plusMonths(11).atEndOfMonth(), "HIGH", List.of(),
				List.of(adEntry, hireEntry));
		MonthlyProjection baseline = engine.runMonthly(new MonthlyProjectionInput(STORE_ID, TWIN_VERSION_NO,
				BASE, BASE, Money.of(1_000_000L), Money.of(1_000_000L), Money.ZERO, Money.ZERO,
				Money.of(100_000L), null, YearMonth.from(BASE).plusMonths(11).atEndOfMonth(), "HIGH",
				List.of(), List.of()));
		MonthlyProjection plan = engine.runMonthly(planInput);
		ComparisonDelta delta = ComparisonDelta.of(baseline, plan);

		List<CauseAttribution.CardGroup> groups = List.of(
				new CauseAttribution.CardGroup("card_ad", "광고", List.of(adEntry)),
				new CauseAttribution.CardGroup("card_hire", "채용", List.of(hireEntry)));

		return CauseAttribution.compute(engine, planInput, baseline, delta, groups, 10);
	}

	@org.junit.jupiter.api.AfterEach
	void clean() {
		jdbc.sql("DELETE FROM simulation.simulation_result WHERE simulation_run_id = :runId")
				.param("runId", RUN_ID).update();
		jdbc.sql("DELETE FROM simulation.simulation_run WHERE simulation_run_id = :runId")
				.param("runId", RUN_ID).update();
		jdbc.sql("DELETE FROM simulation.simulation_job WHERE simulation_job_id = :jobId")
				.param("jobId", JOB_ID).update();
		jdbc.sql("DELETE FROM simulation.scenario_version WHERE scenario_version_id = :versionId")
				.param("versionId", SCENARIO_VERSION_ID).update();
		jdbc.sql("DELETE FROM simulation.scenario WHERE scenario_id = :scenarioId")
				.param("scenarioId", SCENARIO_ID).update();
	}

	private void insertScenario() {
		jdbc.sql("""
				INSERT INTO simulation.scenario
				  (scenario_id, business_id, created_by_user_id, name, status,
				   created_at, updated_at, store_id, public_id)
				VALUES (:id, :businessId, :userId, '카드 원인 기여도 계획', 'SAVED',
				        :now, :now, :storeId, 'scn_cause-rt')
				""")
				.param("id", SCENARIO_ID).param("businessId", BUSINESS_ID)
				.param("userId", USER_ID).param("storeId", STORE_ID).param("now", NOW)
				.update();
	}

	private void insertVersion() {
		jdbc.sql("""
				INSERT INTO simulation.scenario_version
				  (scenario_version_id, scenario_id, base_twin_version_id, version_no,
				   operation_mode, created_at, created_by_user_id)
				VALUES (:id, :scenarioId, :twinVersionId, :versionNo, 'BALANCED', :now, :userId)
				""")
				.param("id", SCENARIO_VERSION_ID).param("scenarioId", SCENARIO_ID)
				.param("twinVersionId", TWIN_VERSION_ID).param("versionNo", VERSION_NO)
				.param("now", NOW).param("userId", USER_ID)
				.update();
	}

	private void insertJob() {
		jdbc.sql("""
				INSERT INTO simulation.simulation_job
				  (simulation_job_id, business_id, store_id, scenario_version_id,
				   job_type, trigger_type, status, progress_percent, retry_count, max_retries,
				   requested_at, created_at, updated_at,
				   generated_candidate_count, evaluated_candidate_count, valid_candidate_count,
				   public_id, operation_scope,
				   scenario_public_id, scenario_version_no, twin_version_no)
				VALUES (:id, :businessId, :storeId, :versionId,
				        'SIMULATION', 'USER_REQUESTED', 'SUCCEEDED', 100, 0, 3,
				        :now, :now, :now, 1, 1, 1, :publicId, 'SIMULATION',
				        'scn_cause-rt', :versionNo, :twinVersionNo)
				""")
				.param("id", JOB_ID).param("businessId", BUSINESS_ID)
				.param("storeId", STORE_ID).param("versionId", SCENARIO_VERSION_ID)
				.param("now", NOW).param("publicId", "job_" + JOB_ID)
				.param("versionNo", VERSION_NO).param("twinVersionNo", TWIN_VERSION_NO)
				.update();
	}

	private void insertRun() {
		jdbc.sql("""
				INSERT INTO simulation.simulation_run
				  (simulation_run_id, twin_version_id, simulation_job_id, scenario_version_id,
				   run_type, result_type, engine_version, status, input_snapshot,
				   created_at, is_representative, public_id)
				VALUES (:id, :twinVersionId, :jobId, :versionId,
				        'SCENARIO', 'FINAL', 'sim-1.2.0', 'SUCCEEDED', CAST('{}' AS JSONB),
				        :now, TRUE, :publicId)
				""")
				.param("id", RUN_ID).param("twinVersionId", TWIN_VERSION_ID)
				.param("jobId", JOB_ID).param("versionId", SCENARIO_VERSION_ID)
				.param("now", NOW).param("publicId", "bsl_cause-rt-" + RUN_ID)
				.update();
	}

	private void insertResult(String causeContributionsJson) {
		long minimumBalance = -1_000_000L;
		long maximumShortfall = Math.max(0L, -minimumBalance);
		long effectiveReserve = 100_000L;
		long safetyMargin = minimumBalance - effectiveReserve;

		jdbc.sql("""
				INSERT INTO simulation.simulation_result
				  (simulation_result_id, simulation_run_id, minimum_balance, maximum_shortfall,
				   safety_margin, ending_balance, created_at, risk_verdict, public_id,
				   base_month, effective_reserve_amount, source_synced_at, cause_contributions)
				VALUES (:id, :runId, :minimumBalance, :maximumShortfall,
				        :safetyMargin, 2100000, :now, 'AT_RISK', :publicId,
				        :baseMonth, :effectiveReserve, :now, CAST(:causes AS JSONB))
				""")
				.param("id", RESULT_ID).param("runId", RUN_ID)
				.param("minimumBalance", minimumBalance)
				.param("maximumShortfall", maximumShortfall)
				.param("safetyMargin", safetyMargin)
				.param("now", NOW).param("publicId", RESULT_PUBLIC_ID)
				.param("baseMonth", BASE.withDayOfMonth(1))
				.param("effectiveReserve", effectiveReserve)
				.param("causes", causeContributionsJson)
				.update();
	}
}
