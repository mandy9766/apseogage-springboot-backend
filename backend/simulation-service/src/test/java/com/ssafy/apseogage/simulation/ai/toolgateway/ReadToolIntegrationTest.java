package com.ssafy.apseogage.simulation.ai.toolgateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.PostgresTestSupport;
import com.ssafy.apseogage.simulation.ai.toolgateway.application.ToolExecutor;
import com.ssafy.apseogage.simulation.ai.toolgateway.application.ToolRegistry;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityReason;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolBasis;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCallRequest;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolResult;
import com.ssafy.apseogage.simulation.ai.toolgateway.infrastructure.ScenarioReadTool;
import com.ssafy.apseogage.simulation.ai.toolgateway.infrastructure.SimulationResultReadTool;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

/**
 * 실제 조회 Tool 2종의 통합 검증.
 *
 * <p>{@code infra/seed/} 가 비어 있고 {@code simulation_result} 에 쓰는 코드도 아직 없다
 * (BE-023, 최태선). 그래서 픽스처를 직접 적재한다.
 *
 * <p>여기서 확인하는 것은 SQL 이 맞는지가 아니라 <b>격리와 기준 버전이 지켜지는지</b>다.
 * 조회가 되는 것보다 <b>안 되어야 할 때 안 되는 것</b>이 중요하다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class ReadToolIntegrationTest {

	private static final long BUSINESS_ID = 77L;
	private static final long OTHER_BUSINESS_ID = 99L;
	private static final long STORE_ID = 42L;
	private static final long OTHER_STORE_ID = 43L;
	private static final long USER_ID = 7L;
	private static final long SCENARIO_ID = 500L;
	private static final long SCENARIO_VERSION_ID = 600L;
	private static final long VERSION_NO = 5L;
	/** {@code simulation_run.twin_version_id} 에 들어가는 Financial 내부 PK. */
	private static final long TWIN_VERSION_ID = 1400L;

	/**
	 * {@code simulation_job.twin_version_id} 에 들어가는 <b>공개 버전 번호</b>.
	 *
	 * <p>PK 와 <b>다른 값</b>이어야 한다. 예전 fixture 는 둘 다 14 로 두어
	 * 혼동을 숨기고 있었다 ({@code S15P21A308-421}).
	 */
	private static final long TWIN_VERSION_NO = 14L;
	private static final long OTHER_TWIN_VERSION_ID = 15L;

	private static final OffsetDateTime NOW =
			OffsetDateTime.of(2026, 9, 8, 10, 0, 0, 0, ZoneOffset.ofHours(9));

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private ScenarioReadTool scenarioReadTool;

	@Autowired
	private SimulationResultReadTool resultReadTool;

	@Autowired
	private ToolExecutor toolExecutor;

	@Autowired
	private ToolRegistry registry;

	@BeforeEach
	void resetFixtures() {
		clean();
		insertScenario();
		insertVersion();
		insertJob(700L);
		// 확정 결과 (FINAL · 대표 · 성공) — 읽혀야 한다
		insertRun(800L, 700L, TWIN_VERSION_ID, "FINAL", "SUCCEEDED", true);
		insertResult(900L, 800L, "res_final", 1_420_000L, 0L, 870_000L, "WARNING");
		insertTimeline(1_000L, 800L, 1, 1_420_000L);
		insertTimeline(1_001L, 800L, 2, 2_100_000L);
	}

	/**
	 * 뒷정리를 반드시 한다.
	 *
	 * <p>Testcontainer 는 Spring 컨텍스트를 공유하는 테스트 전체가 함께 쓴다.
	 * 여기서 만든 {@code simulation_run} 이 남으면 다른 테스트의
	 * {@code DELETE FROM simulation_job} 이 FK 위반으로 실패한다.
	 * 실제로 그렇게 깨졌고, 그래서 {@code @BeforeEach} 만으로는 부족하다.
	 */
	@AfterEach
	void cleanUpFixtures() {
		clean();
	}

	private void clean() {
		jdbc.sql("DELETE FROM simulation.simulation_timeline").update();
		jdbc.sql("DELETE FROM simulation.simulation_result").update();
		jdbc.sql("DELETE FROM simulation.simulation_run").update();
		jdbc.sql("DELETE FROM simulation.simulation_job").update();
		jdbc.sql("DELETE FROM simulation.scenario_version").update();
		jdbc.sql("DELETE FROM simulation.scenario").update();
	}

	private AiRequestContext context() {
		return context(BUSINESS_ID, STORE_ID, TWIN_VERSION_NO);
	}

	private AiRequestContext context(long businessId, long storeId, long twinVersion) {
		return new AiRequestContext(USER_ID, businessId, storeId, SCENARIO_ID,
				new ToolBasis(twinVersion, VERSION_NO), false,
				ToolGatewayFixtures.allAvailable());
	}

	/**
	 * 외부 자료 사용에 동의한 문맥.
	 *
	 * <p>게이트는 <b>동의를 미연동보다 먼저</b> 판정한다 — 동의하지 않은 사용자에게
	 * "아직 연동되지 않았습니다" 라고 답하면 동의만 하면 쓸 수 있다는 오해를 준다.
	 * 그래서 미연동을 확인하려면 동의가 있어야 한다.
	 */
	private AiRequestContext contextWithExternalConsent() {
		return new AiRequestContext(USER_ID, BUSINESS_ID, STORE_ID, SCENARIO_ID,
				new ToolBasis(TWIN_VERSION_ID, VERSION_NO), true,
				ToolGatewayFixtures.allAvailable());
	}

	@Nested
	@DisplayName("ScenarioReadTool")
	class ScenarioRead {

		@Test
		@DisplayName("고정된 계획 버전을 읽고 public_id 만 노출한다")
		void readsFixedScenarioVersion() {
			Map<String, Object> payload = scenarioReadTool.read(context(), Map.of());

			assertThat(payload)
					.containsEntry("scenarioId", "scn_test-1")
					.containsEntry("name", "겨울 확장 계획")
					.containsEntry("status", "SAVED")
					.containsEntry("scenarioVersion", VERSION_NO)
					.containsEntry("operationMode", "BALANCED");
			assertThat(payload).as("내부 PK 를 노출하지 않는다")
					.doesNotContainKeys("scenario_id", "scenarioInternalId");
		}

		@Test
		@DisplayName("다른 사업장 컨텍스트로는 읽히지 않는다 (FR-AI-016 · NFR-007)")
		void isolatedByBusiness() {
			assertThat(scenarioReadTool.read(
					context(OTHER_BUSINESS_ID, STORE_ID, TWIN_VERSION_NO), Map.of()))
					.isEmpty();
		}

		@Test
		@DisplayName("다른 매장 컨텍스트로는 읽히지 않는다")
		void isolatedByStore() {
			assertThat(scenarioReadTool.read(
					context(BUSINESS_ID, OTHER_STORE_ID, TWIN_VERSION_NO), Map.of()))
					.isEmpty();
		}

		@Test
		@DisplayName("고정 버전과 다른 계획 버전은 읽지 않는다 (FR-AI-014)")
		void doesNotFallBackToAnotherVersion() {
			AiRequestContext staleVersion = new AiRequestContext(USER_ID, BUSINESS_ID, STORE_ID,
					SCENARIO_ID, new ToolBasis(TWIN_VERSION_ID, VERSION_NO + 1), false,
					ToolGatewayFixtures.allAvailable());

			assertThat(scenarioReadTool.read(staleVersion, Map.of())).isEmpty();
		}

		@Test
		@DisplayName("계획을 고정하지 않은 대화는 빈 결과다 — 오류가 아니다")
		void emptyWhenNoScenarioPinned() {
			AiRequestContext noPlan = new AiRequestContext(USER_ID, BUSINESS_ID, STORE_ID,
					null, ToolBasis.ofTwin(TWIN_VERSION_NO), false,
					ToolGatewayFixtures.allAvailable());

			assertThat(scenarioReadTool.read(noPlan, Map.of())).isEmpty();
		}
	}

	@Nested
	@DisplayName("SimulationResultReadTool")
	class ResultRead {

		@Test
		@DisplayName("확정 결과의 지표와 월별 흐름을 읽는다")
		void readsFinalResultWithTimeline() {
			Map<String, Object> payload = resultReadTool.read(context(), Map.of());

			assertThat(payload)
					.containsEntry("resultId", "res_final")
					.containsEntry("riskVerdict", "WARNING")
					.containsEntry("minimumBalance", 1_420_000L)
					.containsEntry("maximumShortfall", 0L)
					.containsEntry("safetyMargin", 870_000L)
					.containsEntry("engineVersion", "sim-1.2.0")
					.containsEntry("twinVersion", TWIN_VERSION_NO);

			@SuppressWarnings("unchecked")
			List<Map<String, Object>> timeline =
					(List<Map<String, Object>>) payload.get("monthlyTimeline");

			assertThat(timeline).hasSize(2);
			assertThat(timeline).extracting(m -> m.get("closingBalance"))
					.containsExactly(1_420_000L, 2_100_000L);
		}

		@Test
		@DisplayName("금액은 모두 원 단위 정수다 (FR-NORM-003)")
		void amountsAreIntegers() {
			Map<String, Object> payload = resultReadTool.read(context(), Map.of());

			assertThat(payload.get("minimumBalance")).isInstanceOf(Long.class);
			assertThat(payload.get("maximumShortfall")).isInstanceOf(Long.class);
			assertThat(payload.get("safetyMargin")).isInstanceOf(Long.class);
			assertThat(payload.get("endingBalance")).isInstanceOf(Long.class);
		}

		@Test
		@DisplayName("PREVIEW 결과는 읽지 않는다 (BR-016)")
		void excludesPreviewResult() {
			clean();
			insertScenario();
			insertVersion();
			insertJob(701L);
			insertRun(801L, 701L, TWIN_VERSION_ID, "PREVIEW", "SUCCEEDED", true);
			insertResult(901L, 801L, "res_preview", 500L, 0L, 100L, "SAFE");

			assertThat(resultReadTool.read(context(), Map.of()))
					.as("Preview 는 저장·비교·알림 판정에 쓰지 않는다")
					.isEmpty();
		}

		@Test
		@DisplayName("성공하지 않은 Run 의 결과는 읽지 않는다")
		void excludesUnsuccessfulRun() {
			clean();
			insertScenario();
			insertVersion();
			insertJob(702L);
			insertRun(802L, 702L, TWIN_VERSION_ID, "FINAL", "FAILED", true);
			insertResult(902L, 802L, "res_failed", 500L, 0L, 100L, "SAFE");

			assertThat(resultReadTool.read(context(), Map.of())).isEmpty();
		}

		@Test
		@DisplayName("대표가 아닌 후보 결과는 읽지 않는다 (FR-OPT-008)")
		void excludesNonRepresentativeCandidate() {
			clean();
			insertScenario();
			insertVersion();
			insertJob(703L);
			insertRun(803L, 703L, TWIN_VERSION_ID, "FINAL", "SUCCEEDED", false);
			insertResult(903L, 803L, "res_candidate", 500L, 0L, 100L, "SAFE");

			assertThat(resultReadTool.read(context(), Map.of())).isEmpty();
		}

		@Test
		@DisplayName("기준 Twin 버전 결과가 있으면 그것이고 이전 분석 표시가 없다")
		void currentResultIsNotMarkedEarlier() {
			assertThat(resultReadTool.read(context(), Map.of()))
					.containsEntry("previousAnalysis", false)
					.containsEntry("scenarioVersion", VERSION_NO);
		}

		@Test
		@DisplayName("기준 Twin 버전 결과가 없으면 같은 계획의 이전 결과를 읽고 그렇다고 표시한다 — 숫자는 그대로 "
				+ "(Spec 2026-09-26-chat-accuracy-and-tone 2)")
		void fallsBackToEarlierResultWhenTwinChanged() {
			// 운영: 계획을 저장한 뒤 다시 분석해 Twin 이 1 → 4 가 됐다. 예전에는 자료 없음이었다.
			Map<String, Object> payload = resultReadTool.read(
					context(BUSINESS_ID, STORE_ID, OTHER_TWIN_VERSION_ID), Map.of());

			assertThat(payload)
					.containsEntry("resultId", "res_final")
					.containsEntry("previousAnalysis", true)
					.containsEntry("minimumBalance", 1_420_000L)
					.containsEntry("safetyMargin", 870_000L)
					.as("이 결과의 Twin 버전을 돌려준다 — 조용히 현재 버전인 척하지 않는다")
					.containsEntry("twinVersion", TWIN_VERSION_NO);
			assertThat(((OffsetDateTime) payload.get("analyzedAt")).toInstant()).isEqualTo(NOW.toInstant());
			assertThat((List<?>) payload.get("monthlyTimeline")).hasSize(2);
		}

		@Test
		@DisplayName("이전 결과는 현재 계획 버전 것을 먼저, 없으면 가장 최근 계획 버전 것을 쓴다")
		void earlierResultPrefersCurrentScenarioVersion() {
			// 더 새 계획 버전(6)의 결과. 현재 버전(5) 결과가 있으면 그것이 먼저다.
			insertVersion(601L, VERSION_NO + 1);
			insertJob(704L, 601L, VERSION_NO + 1);
			insertRun(804L, 704L, TWIN_VERSION_ID, "FINAL", "SUCCEEDED", true, 601L);
			insertResult(904L, 804L, "res_v6", 2_000_000L, 0L, 900_000L, "SAFE");

			assertThat(resultReadTool.read(context(BUSINESS_ID, STORE_ID, OTHER_TWIN_VERSION_ID), Map.of()))
					.containsEntry("resultId", "res_final");

			// 현재 버전(7)에 결과가 없으면 가장 최근 버전(6)의 결과다.
			AiRequestContext version7 = new AiRequestContext(USER_ID, BUSINESS_ID, STORE_ID, SCENARIO_ID,
					new ToolBasis(OTHER_TWIN_VERSION_ID, VERSION_NO + 2), false, ToolGatewayFixtures.allAvailable());
			assertThat(resultReadTool.read(version7, Map.of()))
					.containsEntry("resultId", "res_v6")
					.containsEntry("scenarioVersion", VERSION_NO + 1)
					.containsEntry("previousAnalysis", true);
		}

		@Test
		@DisplayName("이전 결과도 PREVIEW·비대표 결과는 읽지 않는다 — 결과가 하나도 없으면 기존처럼 비어 있다")
		void earlierResultKeepsTheOtherFilters() {
			clean();
			insertScenario();
			insertVersion();
			insertJob(705L);
			insertRun(805L, 705L, TWIN_VERSION_ID, "PREVIEW", "SUCCEEDED", true);
			insertResult(905L, 805L, "res_preview", 500L, 0L, 100L, "SAFE");
			insertRun(806L, 705L, TWIN_VERSION_ID, "FINAL", "SUCCEEDED", false);
			insertResult(906L, 806L, "res_candidate", 500L, 0L, 100L, "SAFE");

			assertThat(resultReadTool.read(context(BUSINESS_ID, STORE_ID, OTHER_TWIN_VERSION_ID), Map.of()))
					.isEmpty();
		}

		@Test
		@DisplayName("다른 사업장 컨텍스트로는 읽히지 않는다")
		void isolatedByBusiness() {
			assertThat(resultReadTool.read(
					context(OTHER_BUSINESS_ID, STORE_ID, TWIN_VERSION_NO), Map.of()))
					.isEmpty();
		}

		@Test
		@DisplayName("같은 Run 에 BASELINE 계열이 섞여 있어도 SCENARIO(계획) 12행만 읽는다 "
				+ "(REVIEW HIGH-1, BE-025 — FR-TWIN-013, NFR-001)")
		void excludesBaselineSeriesFromSameRun() {
			// 이미 세팅된 SCENARIO 두 행(월 1·2)과 같은 달에 BASELINE 행을 추가한다.
			// data_type 필터가 없으면 이 값이 monthlyTimeline 에 섞여 나가고, 같은
			// period_start 라 정렬 순서도 DB 임의가 된다.
			insertTimeline(1_100L, 800L, 1, 999_999L, "BASELINE");
			insertTimeline(1_101L, 800L, 2, 999_998L, "BASELINE");

			Map<String, Object> payload = resultReadTool.read(context(), Map.of());

			@SuppressWarnings("unchecked")
			List<Map<String, Object>> timeline =
					(List<Map<String, Object>>) payload.get("monthlyTimeline");

			assertThat(timeline).as("BASELINE 행이 섞여 24행이 되면 안 된다").hasSize(2);
			assertThat(timeline).extracting(m -> m.get("closingBalance"))
					.as("BASELINE 값(999_999/999_998)이 아니라 SCENARIO 값만 나온다")
					.containsExactly(1_420_000L, 2_100_000L);
		}
	}

	@Nested
	@DisplayName("게이트를 거친 실행")
	class ThroughGateway {

		@Test
		@DisplayName("Allowlist 의 Tool 전부에 구현체가 붙어 있다")
		void registersEveryAllowlistedTool() {
			// ALERT_READ 는 Spec 2026-09-26 C2 에서 붙었다. 테스트 설정의 notification 주소가
			// 비어 있지 않아야 빈이 생긴다 (application-test.yml).
			// COMMERCIAL_AREA_READ 는 AI-010-2 에서 붙었다 (S15P21A308-392).
			// 이 Tool 은 외부 주소를 갖지 않고 우리 테이블만 읽으므로 설정에 따라
			// 빈이 사라지지 않는다 — 자료가 없으면 조회 결과가 비는 것이지 미연동이 아니다.
			assertThat(registry.registered().keySet())
					.containsExactlyInAnyOrder(ToolCode.values());
		}

		@Test
		@DisplayName("게이트를 거쳐 두 Tool 이 함께 실행된다")
		void executesBothToolsThroughGateway() {
			List<ToolResult> results = toolExecutor.execute(context(), List.of(
					ToolCallRequest.of(ToolCode.SCENARIO_READ),
					ToolCallRequest.of(ToolCode.SIMULATION_RESULT_READ)));

			assertThat(results).hasSize(2);
			assertThat(results).allMatch(ToolResult::usable);
			assertThat(results).allSatisfy(r ->
					assertThat(r.warning()).as("경고 없이 성공한다").isNull());
		}

		@Test
		@DisplayName("상권 프로필이 없으면 NO_DATA_AVAILABLE 이다 — 미연동이 아니다")
		void reportsNoDataWhenProfileMissing() {
			// 둘을 구분하는 이유는 사용자가 할 수 있는 행동이 다르기 때문이다.
			// 미연동이면 기다려야 하고, 자료 없음이면 기준 지역·업종을 설정하면 된다.
			// Tool 빈은 존재하므로 CAPABILITY_NOT_INTEGRATED 로 안내하면 거짓이다.
			List<ToolResult> results = toolExecutor.execute(contextWithExternalConsent(),
					List.of(ToolCallRequest.of(ToolCode.COMMERCIAL_AREA_READ,
							Map.of("metric", "AVG_SALES"))));

			assertThat(results).singleElement().satisfies(r -> {
				assertThat(r.usable()).as("조회는 성공이다. 0건은 오류가 아니다").isTrue();
				assertThat(r.warning().code())
						.isEqualTo(CapabilityReason.NO_DATA_AVAILABLE);
			});
		}

		@Test
		@DisplayName("조회 결과가 없으면 NO_DATA_AVAILABLE 경고가 붙는다")
		void reportsNoDataWhenIsolated() {
			List<ToolResult> results = toolExecutor.execute(
					context(OTHER_BUSINESS_ID, STORE_ID, TWIN_VERSION_NO),
					List.of(ToolCallRequest.of(ToolCode.SCENARIO_READ)));

			assertThat(results).singleElement().satisfies(r -> {
				assertThat(r.usable()).isTrue();
				assertThat(r.warning().code()).isEqualTo(CapabilityReason.NO_DATA_AVAILABLE);
			});
		}
	}

	// ────────────────────────────────────────────────────────────
	// 픽스처 적재
	// ────────────────────────────────────────────────────────────

	private void insertScenario() {
		jdbc.sql("""
				INSERT INTO simulation.scenario
				  (scenario_id, business_id, created_by_user_id, name, status,
				   created_at, updated_at, store_id, public_id)
				VALUES (:id, :businessId, :userId, :name, 'SAVED', :now, :now, :storeId, :publicId)
				""")
				.param("id", SCENARIO_ID)
				.param("businessId", BUSINESS_ID)
				.param("userId", USER_ID)
				.param("name", "겨울 확장 계획")
				.param("now", NOW)
				.param("storeId", STORE_ID)
				.param("publicId", "scn_test-1")
				.update();
	}

	private void insertVersion() {
		insertVersion(SCENARIO_VERSION_ID, VERSION_NO);
	}

	private void insertVersion(long versionId, long versionNo) {
		jdbc.sql("""
				INSERT INTO simulation.scenario_version
				  (scenario_version_id, scenario_id, base_twin_version_id, version_no,
				   operation_mode, created_at, created_by_user_id)
				VALUES (:id, :scenarioId, :twinVersionId, :versionNo, 'BALANCED', :now, :userId)
				""")
				.param("id", versionId)
				.param("scenarioId", SCENARIO_ID)
				.param("twinVersionId", TWIN_VERSION_ID)
				.param("versionNo", versionNo)
				.param("now", NOW)
				.param("userId", USER_ID)
				.update();
	}

	private void insertJob(long jobId) {
		insertJob(jobId, SCENARIO_VERSION_ID, VERSION_NO);
	}

	private void insertJob(long jobId, long versionId, long versionNo) {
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
				        :scenarioPublicId, :versionNo, :twinVersionId)
				""")
				.param("id", jobId)
				.param("businessId", BUSINESS_ID)
				.param("storeId", STORE_ID)
				.param("versionId", versionId)
				.param("now", NOW)
				.param("publicId", "job_" + jobId)
				// 접수 시 고정하는 실행 기준 — V3 이후 NOT NULL 이다 (BR-020)
				.param("scenarioPublicId", "scn_test-1")
				.param("versionNo", versionNo)
				// Job 은 **공개 번호**를 담는다. Run 의 내부 PK 와 다른 값이어야
				// 둘을 혼동하는 결함이 다시 숨지 않는다 (S15P21A308-421).
				.param("twinVersionId", TWIN_VERSION_NO)
				.update();
	}

	private void insertRun(long runId, long jobId, long twinVersionId, String resultType,
			String status, boolean representative) {
		insertRun(runId, jobId, twinVersionId, resultType, status, representative, SCENARIO_VERSION_ID);
	}

	private void insertRun(long runId, long jobId, long twinVersionId, String resultType,
			String status, boolean representative, long versionId) {
		jdbc.sql("""
				INSERT INTO simulation.simulation_run
				  (simulation_run_id, twin_version_id, simulation_job_id, scenario_version_id,
				   run_type, result_type, engine_version, status, input_snapshot,
				   created_at, is_representative, public_id)
				VALUES (:id, :twinVersionId, :jobId, :versionId,
				        'SCENARIO', :resultType, 'sim-1.2.0', :status, CAST(:snapshot AS JSONB),
				        :now, :representative, :publicId)
				""")
				.param("id", runId)
				.param("twinVersionId", twinVersionId)
				.param("jobId", jobId)
				.param("versionId", versionId)
				.param("resultType", resultType)
				.param("status", status)
				.param("snapshot", "{}")
				.param("now", NOW)
				.param("representative", representative)
				.param("publicId", "run_test-" + runId)
				.update();
	}

	private void insertResult(long resultId, long runId, String publicId, long minimumBalance,
			long maximumShortfall, long safetyMargin, String riskVerdict) {
		jdbc.sql("""
				INSERT INTO simulation.simulation_result
				  (simulation_result_id, simulation_run_id, minimum_balance, maximum_shortfall,
				   safety_margin, ending_balance, created_at, risk_verdict, public_id,
				   base_month, effective_reserve_amount)
				VALUES (:id, :runId, :minimumBalance, :maximumShortfall,
				        :safetyMargin, :endingBalance, :now, :riskVerdict, :publicId,
				        :baseMonth, :effectiveReserve)
				""")
				.param("id", resultId)
				.param("runId", runId)
				.param("minimumBalance", minimumBalance)
				.param("maximumShortfall", maximumShortfall)
				.param("safetyMargin", safetyMargin)
				.param("endingBalance", 3_000_000L)
				.param("now", NOW)
				.param("riskVerdict", riskVerdict)
				.param("publicId", publicId)
				// FR-RES-019 / BR-028 기준월은 해당 월 1일이다.
				.param("baseMonth", NOW.atZoneSameInstant(java.time.ZoneId.of("Asia/Seoul"))
						.toLocalDate().withDayOfMonth(1))
				// Engine 판정 당시 적용한 최소 유지 잔액 Snapshot.
				//
				// 값을 고정하지 않고 불변식에서 유도한다 —
				// simulation_result_safety_margin_ck 가
				// safety_margin = minimum_balance - effective_reserve_amount 를 강제한다.
				// 임의 값을 넣으면 테스트 데이터가 스스로 모순된다.
				.param("effectiveReserve", minimumBalance - safetyMargin)
				.update();
	}

	private void insertTimeline(long timelineId, long runId, int monthOffset, long closingBalance) {
		insertTimeline(timelineId, runId, monthOffset, closingBalance, "SCENARIO");
	}

	/**
	 * {@code dataType} 을 지정할 수 있는 형태 — BASELINE/SCENARIO 두 계열이 같은 Run 에
	 * 섞여 있을 때({@code REVIEW HIGH-1}, BE-025) {@code TIMELINE_SQL} 이 계열을 가리는지
	 * 확인하는 회귀 테스트가 쓴다.
	 */
	private void insertTimeline(long timelineId, long runId, int monthOffset, long closingBalance,
			String dataType) {
		jdbc.sql("""
				INSERT INTO simulation.simulation_timeline
				  (simulation_timeline_id, simulation_run_id, granularity,
				   period_start, period_end, opening_balance, cash_in, cash_out,
				   closing_balance, created_at, net_cash_flow, data_type)
				VALUES (:id, :runId, 'MONTHLY', :start, :end, :opening, :cashIn, :cashOut,
				        :closing, :now, :netCashFlow, :dataType)
				""")
				.param("id", timelineId)
				.param("runId", runId)
				.param("start", NOW.plusMonths(monthOffset))
				.param("end", NOW.plusMonths(monthOffset + 1L))
				// simulation_timeline_balance_ck 가 두 불변식을 강제한다.
				//   net_cash_flow   = cash_in - cash_out
				//   closing_balance = opening_balance + net_cash_flow
				// 테스트가 단언하는 값은 closingBalance 뿐이므로 opening 을 역산한다.
				// 임의 값을 넣으면 테스트 데이터가 스스로 모순된다.
				.param("opening", closingBalance - (5_000_000L - 4_500_000L))
				.param("cashIn", 5_000_000L)
				.param("cashOut", 4_500_000L)
				// v1.5 §3.2 cash_in - cash_out. 결과 Snapshot 재현을 위해 저장한다.
				.param("netCashFlow", 5_000_000L - 4_500_000L)
				.param("closing", closingBalance)
				.param("now", NOW)
				.param("dataType", dataType)
				.update();
	}
}
