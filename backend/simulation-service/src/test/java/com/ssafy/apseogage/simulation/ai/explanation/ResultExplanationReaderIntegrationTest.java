package com.ssafy.apseogage.simulation.ai.explanation;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.PostgresTestSupport;
import com.ssafy.apseogage.simulation.ai.explanation.application.ResultFactsPort;
import com.ssafy.apseogage.simulation.ai.explanation.domain.CauseContribution;
import com.ssafy.apseogage.simulation.ai.explanation.domain.ImprovementSuggestion;
import com.ssafy.apseogage.simulation.ai.explanation.domain.ResultFacts;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

/**
 * {@code AI-06} 결과 조회 SQL 의 통합 검증 ({@code S15P21A308-421}).
 *
 * <p><b>이 테스트가 없었다.</b> {@code ResultExplanationServiceTest} 는 포트를 람다로
 * 대체하고 {@code ResultExplanationControllerTest} 는 서비스를 mock 으로 두어,
 * <b>SQL 이 한 번도 실행되지 않았다.</b> 그래서 아래 결함이 통과했다.
 *
 * <p>{@code twin_version_id} 라는 같은 이름의 컬럼이 두 테이블에서 다른 번호 체계다.
 *
 * <pre>
 * simulation_job.twin_version_id = 공개 버전 번호 (접수 때 클라이언트가 보낸 값)
 * simulation_run.twin_version_id = Financial 내부 PK (FIN-I01 이 돌려준 값)
 * </pre>
 *
 * <p>처음 구현은 {@code run} 쪽을 읽어 <b>내부 PK 를 공개 응답의 {@code basis.twinVersion}
 * 으로 내보내고 있었다.</b> 화면에 "14번째 기준" 대신 {@code 1400} 이 뜨고, Financial
 * 내부 PK 가 외부로 나간다.
 *
 * <p>그래서 픽스처에서 <b>두 값을 일부러 다르게</b> 둔다. 같은 값이면 결함이 다시 숨는다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class ResultExplanationReaderIntegrationTest {

	private static final long BUSINESS_ID = 77L;
	private static final long OTHER_BUSINESS_ID = 99L;
	private static final long STORE_ID = 42L;
	private static final long OTHER_STORE_ID = 43L;

	private static final long SCENARIO_ID = 500L;
	private static final long SCENARIO_VERSION_ID = 600L;
	private static final long VERSION_NO = 5L;
	private static final long USER_ID = 7L;
	private static final long JOB_ID = 700L;
	private static final long RUN_ID = 800L;

	/** {@code simulation_run.twin_version_id} — Financial 내부 PK. 응답에 나가면 안 된다. */
	private static final long TWIN_VERSION_ID = 1400L;

	/** {@code simulation_job.twin_version_id} — 공개 버전 번호. 이 값이 응답에 나가야 한다. */
	private static final long TWIN_VERSION_NO = 14L;

	private static final String RESULT_ID = "res_01JAV8Q3M7XKPZ9WY2RTBCDEFG";
	private static final String PREVIEW_RESULT_ID = "res_01JAV8Q3M7XKPZ9WY2RTBCDEFH";

	/** 개선안 근거가 갖춰진 결과 (S15P21A308-420). 운영 관점과 월별 최저 잔액이 있다. */
	private static final String SUGGESTION_RESULT_ID = "res_01JAV8Q3M7XKPZ9WY2RTBCDEFK";

	/** 후보가 옮기는 카드. */
	private static final String CARD_ID = "card_01JAV8Q3M7XKPZ9WY2RTBCDEFG";

	/** 이 결과의 운영 관점. 후보는 <b>같은 관점</b>에서만 골라야 한다. */
	private static final String PERSPECTIVE = "KEEP_RESERVE";

	private static final String OPERATING_POLICY_SNAPSHOT =
			"{\"operatingPolicy\":{\"profileType\":\"" + PERSPECTIVE + "\"}}";

	/**
	 * 기준 결과의 <b>월별</b> 최저 잔액.
	 *
	 * <p>일별 축({@code minimum_balance} = -1,240,000)과 다른 값으로 둔다 — 같게 두면
	 * 해상도를 섞어도 테스트가 통과한다 ({@code OQ-035}).
	 */
	private static final long MONTH_END_BALANCE = -820_000L;

	/** 순위 1위 후보를 적용했을 때의 월별 최저 잔액. */
	private static final long TOP_CANDIDATE_BALANCE = 310_000L;

	private static final OffsetDateTime NOW =
			OffsetDateTime.of(2026, 9, 10, 9, 0, 0, 0, ZoneOffset.ofHours(9));

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private ResultFactsPort reader;

	@BeforeEach
	void fixtures() {
		clean();
		insertScenario();
		insertVersion();
		insertJob(JOB_ID, TWIN_VERSION_NO);
		insertRun(RUN_ID, JOB_ID, TWIN_VERSION_ID, "FINAL");
		insertResult(900L, RUN_ID, RESULT_ID);
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("Twin 버전 (S15P21A308-421)")
	class TwinVersion {

		@Test
		@DisplayName("응답에 공개 버전 번호가 나간다 — 내부 PK 가 아니다")
		void returnsPublicNumber() {
			ResultFacts facts = found();

			assertThat(facts.basis().twinVersion())
					.as("화면에 1400 이 뜨면 사장님이 읽을 수 없고, Financial 내부 PK 가 새어 나간다")
					.isEqualTo(TWIN_VERSION_NO);
		}

		@Test
		@DisplayName("내부 PK 는 어디에도 담기지 않는다")
		void internalPkIsNotCarried() {
			assertThat(found().basis().twinVersion()).isNotEqualTo(TWIN_VERSION_ID);
		}
	}

	@Nested
	@DisplayName("조회")
	class Lookup {

		@Test
		@DisplayName("저장된 결과의 확정 수치를 읽는다")
		void readsFacts() {
			ResultFacts facts = found();

			assertThat(facts.resultPublicId()).isEqualTo(RESULT_ID);
			assertThat(facts.preview()).isFalse();
			assertThat(facts.minimumBalance()).isEqualTo(-1_240_000L);
			assertThat(facts.maximumShortfall()).isEqualTo(1_240_000L);
			assertThat(facts.safetyMargin()).isEqualTo(-1_740_000L);
			assertThat(facts.basis().engineVersion()).isEqualTo("sim-1.2.0");
			assertThat(facts.basis().scenarioVersion()).isEqualTo(VERSION_NO);
		}

		@Test
		@DisplayName("PREVIEW 결과도 읽어온다 — 404 가 아니라 409 로 답해야 하기 때문이다")
		void previewIsReadNotHidden() {
			insertJob(701L, TWIN_VERSION_NO);
			insertRun(801L, 701L, TWIN_VERSION_ID, "PREVIEW");
			insertResult(901L, 801L, PREVIEW_RESULT_ID);

			Optional<ResultFacts> facts =
					reader.find(BUSINESS_ID, STORE_ID, PREVIEW_RESULT_ID);

			// 조회에서 빼면 "없는 결과"와 구분되지 않는다.
			assertThat(facts).isPresent();
			assertThat(facts.get().preview()).isTrue();
		}

		@Test
		@DisplayName("생산자가 없는 원인·가정은 빈 값이다 — 500 이 아니다 (OQ-032)")
		void absentJsonColumnsAreEmpty() {
			ResultFacts facts = found();

			assertThat(facts.causes()).isEmpty();
			assertThat(facts.basis().assumptions()).isEmpty();
			assertThat(facts.causesUnavailable()).isTrue();
		}

		@Test
		@DisplayName("BE-025 — cause_contributions 문서화된 4키(cardId·label·impactAmount·share)를 "
				+ "정확히 그 이름으로 읽는다 (Spec §테스트 기준 9)")
		void readsDocumentedCauseContributionsShape() {
			// 이 테스트는 <b>고정된 JSON 형태를 Reader 가 정확히 읽는지</b>만 확인한다 —
			// SimulationJobWorker#buildCauseContributionsJson 의 실제 직렬화 결과를 거치는
			// 진짜 왕복(키 이름이 바뀌면 실패하는 테스트)은
			// {@code SimulationJobWorkerCauseContributionsRoundTripTest} 가 한다
			// (REVIEW HIGH-2a, 2026-09-11 재검토 — 이 테스트는 손으로 쓴 JSON 을 쓰므로
			// Worker 쪽 키 변경을 잡지 못한다는 지적을 받았다).
			insertJob(702L, TWIN_VERSION_NO);
			insertRun(802L, 702L, TWIN_VERSION_ID, "FINAL");
			String resultId = "res_01JAV8Q3M7XKPZ9WY2RTBCDEFJ";
			String causeContributionsJson = """
					[{"cardId":"card_01","label":"광고","impactAmount":-700000,"share":0.4100}]
					""";
			insertResultWithCauses(902L, 802L, resultId, causeContributionsJson);

			ResultFacts facts = reader.find(BUSINESS_ID, STORE_ID, resultId).orElseThrow();

			assertThat(facts.causesUnavailable()).isFalse();
			assertThat(facts.causes()).hasSize(1);
			CauseContribution cause = facts.causes().get(0);
			assertThat(cause.cardPublicId()).isEqualTo("card_01");
			assertThat(cause.label()).isEqualTo("광고");
			assertThat(cause.impactAmount()).isEqualTo(-700_000L);
			assertThat(cause.share()).isEqualByComparingTo(new BigDecimal("0.41"));
		}
	}

	@Nested
	@DisplayName("격리 (NFR-007)")
	class Isolation {

		@Test
		@DisplayName("다른 사업장은 읽히지 않는다")
		void otherBusiness() {
			assertThat(reader.find(OTHER_BUSINESS_ID, STORE_ID, RESULT_ID)).isEmpty();
		}

		@Test
		@DisplayName("다른 매장은 읽히지 않는다")
		void otherStore() {
			assertThat(reader.find(BUSINESS_ID, OTHER_STORE_ID, RESULT_ID)).isEmpty();
		}

		@Test
		@DisplayName("없는 결과는 빈 값이다")
		void unknownResult() {
			assertThat(reader.find(BUSINESS_ID, STORE_ID, "res_00000000000000000000000000"))
					.isEmpty();
		}
	}

	/**
	 * {@code whatIf} 근거 ({@code S15P21A308-420}).
	 *
	 * <p><b>이 경로도 SQL 이 한 번도 실행되지 않았다.</b> 서비스 테스트는 포트를 람다로
	 * 대체하므로, 후보 조회·관점 추출·카드 제목 조회가 실제 DB 에서 도는지는 여기서만
	 * 확인한다 ({@code TwinVersion} 이 같은 이유로 생겼다).
	 */
	@Nested
	@DisplayName("개선안 (S15P21A308-420)")
	class Suggestion {

		@Test
		@DisplayName("순위 1위 후보의 변경 요약을 카드 제목으로 읽는다")
		void readsTopRankedChangeSummary() {
			insertCard(CARD_ID, "여름 장비 구매");
			long optimizationRunId = insertOptimizationRun(2000L);
			insertCandidate(optimizationRunId, 1, PERSPECTIVE, false, "cnd_rank_one",
					changeJson("2026-12"), candidateResult(3000L, TOP_CANDIDATE_BALANCE));
			insertCandidate(optimizationRunId, 2, PERSPECTIVE, false, "cnd_rank_two",
					changeJson("2027-01"), candidateResult(3001L, 120_000L));

			ImprovementSuggestion suggestion = suggestionOf(insertSuggestionBasisResult(MONTH_END_BALANCE));

			assertThat(suggestion).isNotNull();
			assertThat(suggestion.change()).isEqualTo("여름 장비 구매 실행을 2026-12로 이동");
			assertThat(suggestion.improvedMinimumBalance())
					.as("후보의 월별 최저 잔액이다 — 2순위(120,000) 것이 아니다")
					.isEqualTo(TOP_CANDIDATE_BALANCE);
			assertThat(suggestion.suggestionPublicId()).isEqualTo("cnd_rank_one");
		}

		@Test
		@DisplayName("선정 근거를 문장으로 쓰지 않는다 — 확정 수치에 없는 금액이 섞인다")
		void doesNotQuoteSelectionReason() {
			insertCard(CARD_ID, "여름 장비 구매");
			long optimizationRunId = insertOptimizationRun(2000L);
			insertCandidate(optimizationRunId, 1, PERSPECTIVE, false, "cnd_rank_one",
					changeJson("2026-12"), candidateResult(3000L, TOP_CANDIDATE_BALANCE),
					"현금 부족 없이 월말 목표 미달이 가장 작음 (미달 2개월, 합계 1,300,000원)");

			ImprovementSuggestion suggestion = suggestionOf(insertSuggestionBasisResult(MONTH_END_BALANCE));

			// 이 금액이 문장에 실리면 모델이 인용했을 때 교차검증이 정상 설명을 폐기한다.
			assertThat(suggestion.change())
					.as("selection_reason 의 금액이 whatIf 근거로 새어 나가면 안 된다 (FR-AI-010)")
					.doesNotContain("1,300,000")
					.doesNotContain("원");
		}

		@Test
		@DisplayName("운영 정책이 없으면(BASELINE) 개선안을 읽지 않는다")
		void baselineHasNoPerspective() {
			insertCard(CARD_ID, "여름 장비 구매");
			long optimizationRunId = insertOptimizationRun(2000L);
			insertCandidate(optimizationRunId, 1, PERSPECTIVE, false, "cnd_rank_one",
					changeJson("2026-12"), candidateResult(3000L, TOP_CANDIDATE_BALANCE));

			// 관점이 없으면 어느 후보를 골라야 할지 정할 수 없다. 아무거나 고르지 않는다.
			ResultFacts facts = factsOf(insertResultWithBasis(
					960L, RUN_ID + 60, "res_baseline_no_policy", MONTH_END_BALANCE, null));

			assertThat(facts.suggestion()).isNull();
			assertThat(facts.suggestionUnavailable()).isTrue();
		}

		@Test
		@DisplayName("월별 최저 잔액이 없으면 인용하지 않는다 — 0 으로 채우지 않는다 (V8 이전 행)")
		void withoutMonthEndAxis() {
			insertCard(CARD_ID, "여름 장비 구매");
			long optimizationRunId = insertOptimizationRun(2000L);
			insertCandidate(optimizationRunId, 1, PERSPECTIVE, false, "cnd_rank_one",
					changeJson("2026-12"), candidateResult(3000L, TOP_CANDIDATE_BALANCE));

			// 후보는 월별 축인데 기준에 월별 축이 없다. 해상도가 다른 값을 견주지 않는다.
			assertThat(suggestionOf(insertSuggestionBasisResult(null))).isNull();
		}

		@Test
		@DisplayName("다른 관점의 후보는 섞이지 않는다")
		void otherPerspectiveIsNotMixed() {
			insertCard(CARD_ID, "여름 장비 구매");
			long optimizationRunId = insertOptimizationRun(2000L);
			insertCandidate(optimizationRunId, 1, "MAX_REVENUE", false, "cnd_other_view",
					changeJson("2026-12"), candidateResult(3000L, TOP_CANDIDATE_BALANCE));

			assertThat(suggestionOf(insertSuggestionBasisResult(MONTH_END_BALANCE))).isNull();
		}

		@Test
		@DisplayName("다른 시나리오 버전의 후보는 섞이지 않는다")
		void otherScenarioVersionIsNotMixed() {
			insertCard(CARD_ID, "여름 장비 구매");
			// 같은 관점이지만 다른 시나리오 버전의 탐색 결과다.
			insertVersion(SCENARIO_VERSION_ID + 1, VERSION_NO + 1);
			long otherRunId = insertOptimizationRun(2000L, SCENARIO_VERSION_ID + 1, TWIN_VERSION_ID);
			insertCandidate(otherRunId, 1, PERSPECTIVE, false, "cnd_other_version",
					changeJson("2026-12"), candidateResult(3000L, TOP_CANDIDATE_BALANCE));

			assertThat(suggestionOf(insertSuggestionBasisResult(MONTH_END_BALANCE))).isNull();
		}

		@Test
		@DisplayName("후보가 아예 없으면 없음으로 둔다 — 추정하지 않는다")
		void noCandidates() {
			insertOptimizationRun(2000L);

			assertThat(suggestionOf(insertSuggestionBasisResult(MONTH_END_BALANCE))).isNull();
		}

		@Test
		@DisplayName("카드 제목을 찾지 못해도 무엇을 바꾸는 제안인지는 남긴다")
		void missingCardTitleFallsBackToId() {
			// 카드를 넣지 않는다 (그 사이 삭제된 상황).
			long optimizationRunId = insertOptimizationRun(2000L);
			insertCandidate(optimizationRunId, 1, PERSPECTIVE, false, "cnd_rank_one",
					changeJson("2026-12"), candidateResult(3000L, TOP_CANDIDATE_BALANCE));

			ImprovementSuggestion suggestion = suggestionOf(insertSuggestionBasisResult(MONTH_END_BALANCE));

			assertThat(suggestion).isNotNull();
			assertThat(suggestion.change()).isEqualTo(CARD_ID + " 실행을 2026-12로 이동");
		}
	}

	// ────────────────────────────────────────────────────────────

	private ResultFacts found() {
		return reader.find(BUSINESS_ID, STORE_ID, RESULT_ID).orElseThrow();
	}

	@AfterEach
	void clean() {
		// 지우는 순서가 FK 순서다 (optimization_candidate → optimization_run → result → run).
		jdbc.sql("DELETE FROM simulation.optimization_candidate").update();
		jdbc.sql("DELETE FROM simulation.optimization_run").update();
		jdbc.sql("DELETE FROM simulation.simulation_result").update();
		jdbc.sql("DELETE FROM simulation.simulation_run").update();
		jdbc.sql("DELETE FROM simulation.simulation_job").update();
		jdbc.sql("DELETE FROM simulation.scenario_card").update();
		jdbc.sql("DELETE FROM simulation.scenario_version").update();
		jdbc.sql("DELETE FROM simulation.scenario").update();
	}

	private void insertScenario() {
		jdbc.sql("""
				INSERT INTO simulation.scenario
				  (scenario_id, business_id, created_by_user_id, name, status,
				   created_at, updated_at, store_id, public_id)
				VALUES (:id, :businessId, :userId, '겨울 확장 계획', 'SAVED',
				        :now, :now, :storeId, 'scn_test-1')
				""")
				.param("id", SCENARIO_ID).param("businessId", BUSINESS_ID)
				.param("userId", USER_ID)
				.param("storeId", STORE_ID).param("now", NOW)
				.update();
	}

	private void insertVersion() {
		insertVersion(SCENARIO_VERSION_ID, VERSION_NO);
	}

	private void insertVersion(long scenarioVersionId, long versionNo) {
		jdbc.sql("""
				INSERT INTO simulation.scenario_version
				  (scenario_version_id, scenario_id, base_twin_version_id, version_no,
				   operation_mode, created_at, created_by_user_id)
				VALUES (:id, :scenarioId, :twinVersionId, :versionNo, 'BALANCED', :now, :userId)
				""")
				.param("id", scenarioVersionId).param("scenarioId", SCENARIO_ID)
				.param("twinVersionId", TWIN_VERSION_ID)
				.param("versionNo", versionNo).param("now", NOW)
				.param("userId", USER_ID)
				.update();
	}

	private void insertJob(long jobId, long twinVersionNo) {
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
				        'scn_test-1', :versionNo, :twinVersionNo)
				""")
				.param("id", jobId).param("businessId", BUSINESS_ID)
				.param("storeId", STORE_ID).param("versionId", SCENARIO_VERSION_ID)
				.param("now", NOW).param("publicId", "job_" + jobId)
				.param("versionNo", VERSION_NO)
				// 공개 번호다. 아래 Run 의 내부 PK 와 다른 값이어야 한다.
				.param("twinVersionNo", twinVersionNo)
				.update();
	}

	private void insertRun(long runId, long jobId, long twinVersionId, String resultType) {
		jdbc.sql("""
				INSERT INTO simulation.simulation_run
				  (simulation_run_id, twin_version_id, simulation_job_id, scenario_version_id,
				   run_type, result_type, engine_version, status, input_snapshot,
				   created_at, is_representative, public_id)
				VALUES (:id, :twinVersionId, :jobId, :versionId,
				        'SCENARIO', :resultType, 'sim-1.2.0', 'SUCCEEDED', CAST('{}' AS JSONB),
				        :now, TRUE, :publicId)
				""")
				.param("id", runId).param("twinVersionId", twinVersionId)
				.param("jobId", jobId).param("versionId", SCENARIO_VERSION_ID)
				.param("resultType", resultType).param("now", NOW)
				.param("publicId", "bsl_test-" + runId)
				.update();
	}

	private void insertResult(long resultId, long runId, String publicId) {
		// 스키마가 세 불변식을 강제한다. 하나라도 어기면 INSERT 가 거절된다 —
		// 그래서 임의 값을 넣지 않고 전부 유도한다. 테스트 데이터가 스스로 모순되면
		// 무엇을 검증하는지 알 수 없다.
		//
		//   simulation_result_shortfall_ck     : maximum_shortfall = GREATEST(0, -minimum_balance)
		//   simulation_result_safety_margin_ck : safety_margin = minimum_balance - effective_reserve_amount
		//   simulation_result_reserve_ck       : effective_reserve_amount >= 0
		long minimumBalance = -1_240_000L;                          // 최저 잔액
		long maximumShortfall = Math.max(0L, -minimumBalance);      // → 1,240,000
		long effectiveReserve = 500_000L;                           // 적용한 최소 유지 잔액
		long safetyMargin = minimumBalance - effectiveReserve;      // → -1,740,000

		jdbc.sql("""
				INSERT INTO simulation.simulation_result
				  (simulation_result_id, simulation_run_id, minimum_balance, maximum_shortfall,
				   safety_margin, ending_balance, created_at, risk_verdict, public_id,
				   base_month, effective_reserve_amount, source_synced_at)
				VALUES (:id, :runId, :minimumBalance, :maximumShortfall,
				        :safetyMargin, 2100000, :now, 'AT_RISK', :publicId,
				        :baseMonth, :effectiveReserve, :now)
				""")
				.param("id", resultId).param("runId", runId)
				.param("minimumBalance", minimumBalance)
				.param("maximumShortfall", maximumShortfall)
				.param("safetyMargin", safetyMargin)
				.param("now", NOW).param("publicId", publicId)
				.param("baseMonth", NOW.atZoneSameInstant(ZoneId.of("Asia/Seoul"))
						.toLocalDate().withDayOfMonth(1))
						.param("effectiveReserve", effectiveReserve)
				.update();
	}

	/** {@link #insertResult}와 같지만 {@code cause_contributions} 를 함께 저장한다 (BE-025). */
	private void insertResultWithCauses(long resultId, long runId, String publicId, String causeContributionsJson) {
		long minimumBalance = -1_240_000L;
		long maximumShortfall = Math.max(0L, -minimumBalance);
		long effectiveReserve = 500_000L;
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
				.param("id", resultId).param("runId", runId)
				.param("minimumBalance", minimumBalance)
				.param("maximumShortfall", maximumShortfall)
				.param("safetyMargin", safetyMargin)
				.param("now", NOW).param("publicId", publicId)
				.param("baseMonth", NOW.atZoneSameInstant(ZoneId.of("Asia/Seoul"))
						.toLocalDate().withDayOfMonth(1))
						.param("effectiveReserve", effectiveReserve)
						.param("causes", causeContributionsJson)
				.update();
	}

	// ──────────────────── 개선안 픽스처 (S15P21A308-420) ────────────────────

	private ResultFacts factsOf(String resultPublicId) {
		return reader.find(BUSINESS_ID, STORE_ID, resultPublicId).orElseThrow();
	}

	private ImprovementSuggestion suggestionOf(String resultPublicId) {
		return factsOf(resultPublicId).suggestion();
	}

	/** {@code optimization_candidate.modified_conditions} — 카드 공개 ID → 옮긴 달. */
	private static String changeJson(String month) {
		return "{\"" + CARD_ID + "\":\"" + month + "\"}";
	}

	/** 운영 관점과 월별 최저 잔액이 갖춰진 결과. 개선안을 인용할 수 있는 최소 조건이다. */
	private String insertSuggestionBasisResult(Long minimumMonthEndBalance) {
		return insertResultWithBasis(950L, RUN_ID + 50, SUGGESTION_RESULT_ID,
				minimumMonthEndBalance, OPERATING_POLICY_SNAPSHOT);
	}

	/**
	 * 개선안 판정에 쓰이는 두 값을 갖춘 결과를 넣는다.
	 *
	 * <p>{@code minimum_month_end_balance} 와 {@code maximum_month_end_shortfall} 은
	 * 함께 있거나 함께 없어야 한다 ({@code simulation_result_month_end_shortfall_ck}) —
	 * 한쪽만 넣으면 INSERT 가 거절된다. 그래서 유도해서 넣는다.
	 */
	private String insertResultWithBasis(long resultId, long runId, String publicId,
			Long minimumMonthEndBalance, String assumptionSnapshotJson) {

		insertJob(runId, TWIN_VERSION_NO);
		insertRun(runId, runId, TWIN_VERSION_ID, "FINAL");

		long minimumBalance = -1_240_000L;
		long maximumShortfall = Math.max(0L, -minimumBalance);
		long effectiveReserve = 500_000L;
		long safetyMargin = minimumBalance - effectiveReserve;
		Long monthEndShortfall = minimumMonthEndBalance == null
				? null : Math.max(0L, -minimumMonthEndBalance);

		jdbc.sql("""
				INSERT INTO simulation.simulation_result
				  (simulation_result_id, simulation_run_id, minimum_balance, maximum_shortfall,
				   safety_margin, ending_balance, created_at, risk_verdict, public_id,
				   base_month, effective_reserve_amount, source_synced_at,
				   minimum_month_end_balance, maximum_month_end_shortfall, assumption_snapshot)
				VALUES (:id, :runId, :minimumBalance, :maximumShortfall,
				        :safetyMargin, 2100000, :now, 'AT_RISK', :publicId,
				        :baseMonth, :effectiveReserve, :now,
				        :monthEndBalance, :monthEndShortfall, CAST(:assumptions AS JSONB))
				""")
				.param("id", resultId).param("runId", runId)
				.param("minimumBalance", minimumBalance)
				.param("maximumShortfall", maximumShortfall)
				.param("safetyMargin", safetyMargin)
				.param("now", NOW).param("publicId", publicId)
				.param("baseMonth", NOW.atZoneSameInstant(ZoneId.of("Asia/Seoul"))
						.toLocalDate().withDayOfMonth(1))
				.param("effectiveReserve", effectiveReserve)
				.param("monthEndBalance", minimumMonthEndBalance)
				.param("monthEndShortfall", monthEndShortfall)
				.param("assumptions", assumptionSnapshotJson)
				.update();
		return publicId;
	}

	private void insertCard(String cardPublicId, String title) {
		jdbc.sql("""
				INSERT INTO simulation.scenario_card
				  (scenario_version_id, kind, action_type, title, status, source,
				   locked, enabled, user_confirmed, created_at, updated_at, public_id,
				   schedule_mode, creation_method, ai_summary_status)
				VALUES (:versionId, 'PLAN', 'EQUIPMENT_PURCHASE', :title, 'ACTIVE', 'USER',
				        FALSE, TRUE, TRUE, :now, :now, :publicId,
				        'SINGLE', 'MANUAL', 'NONE')
				""")
				.param("versionId", SCENARIO_VERSION_ID).param("title", title)
				.param("now", NOW).param("publicId", cardPublicId)
				.update();
	}

	private long insertOptimizationRun(long optimizationRunId) {
		return insertOptimizationRun(optimizationRunId, SCENARIO_VERSION_ID, TWIN_VERSION_ID);
	}

	private long insertOptimizationRun(long optimizationRunId, long scenarioVersionId, long twinVersionId) {
		jdbc.sql("""
				INSERT INTO simulation.optimization_run
				  (optimization_run_id, simulation_job_id, scenario_version_id, twin_version_id,
				   status, engine_version, feasible, sampling_applied, retry_no,
				   created_at, completed_at, public_id, result_state, search_complete)
				VALUES (:id, :jobId, :versionId, :twinVersionId,
				        'SUCCEEDED', 'sim-1.2.0', TRUE, FALSE, 0,
				        :now, :now, :publicId, 'OPTIMAL', TRUE)
				""")
				.param("id", optimizationRunId).param("jobId", JOB_ID)
				.param("versionId", scenarioVersionId).param("twinVersionId", twinVersionId)
				.param("now", NOW).param("publicId", "opt_test-" + optimizationRunId)
				.update();
		return optimizationRunId;
	}

	private void insertCandidate(long optimizationRunId, int rankNo, String perspective,
			boolean duplicate, String publicId, String modifiedConditionsJson, long candidateResultId) {

		insertCandidate(optimizationRunId, rankNo, perspective, duplicate, publicId,
				modifiedConditionsJson, candidateResultId, rankNo + "순위");
	}

	private void insertCandidate(long optimizationRunId, int rankNo, String perspective,
			boolean duplicate, String publicId, String modifiedConditionsJson, long candidateResultId,
			String selectionReason) {

		jdbc.sql("""
				INSERT INTO simulation.optimization_candidate
				  (optimization_run_id, candidate_no, modified_conditions, simulation_result_id,
				   perspective, is_duplicate, selection_reason, rank_no, selected, created_at, public_id)
				VALUES (:runId, :candidateNo, CAST(:modifiedConditions AS JSONB), :resultId,
				        :perspective, :duplicate, :selectionReason, :rankNo, :selected, :now, :publicId)
				""")
				.param("runId", optimizationRunId).param("candidateNo", rankNo)
				.param("modifiedConditions", modifiedConditionsJson)
				.param("resultId", candidateResultId)
				.param("perspective", perspective).param("duplicate", duplicate)
				.param("selectionReason", selectionReason)
				.param("rankNo", rankNo).param("selected", rankNo == 1)
				.param("now", NOW).param("publicId", publicId)
				.update();
	}

	/**
	 * 후보의 결과 행. {@code minimum_balance} 가 <b>월별</b> 값이다 —
	 * {@code saveCandidateSimulationResult} 가 월별 최저 잔액을 이 컬럼에 넣는다.
	 */
	private long candidateResult(long resultId, long monthlyMinimumBalance) {
		long runId = resultId;
		jdbc.sql("""
				INSERT INTO simulation.simulation_run
				  (simulation_run_id, twin_version_id, simulation_job_id, scenario_version_id,
				   run_type, result_type, engine_version, status, input_snapshot,
				   created_at, is_representative, public_id, candidate_no, rank_no)
				VALUES (:id, :twinVersionId, :jobId, :versionId,
				        'CANDIDATE', 'FINAL', 'sim-1.2.0', 'SUCCEEDED', CAST('{}' AS JSONB),
				        :now, FALSE, :publicId, 1, 1)
				""")
				.param("id", runId).param("twinVersionId", TWIN_VERSION_ID)
				.param("jobId", JOB_ID).param("versionId", SCENARIO_VERSION_ID)
				.param("now", NOW).param("publicId", "bsl_candidate-" + runId)
				.update();

		long maximumShortfall = Math.max(0L, -monthlyMinimumBalance);
		long effectiveReserve = 500_000L;
		jdbc.sql("""
				INSERT INTO simulation.simulation_result
				  (simulation_result_id, simulation_run_id, minimum_balance, maximum_shortfall,
				   safety_margin, ending_balance, created_at, risk_verdict, public_id,
				   base_month, effective_reserve_amount,
				   minimum_month_end_balance, maximum_month_end_shortfall)
				VALUES (:id, :runId, :minimumBalance, :maximumShortfall,
				        :safetyMargin, :minimumBalance, :now, 'RESERVE_BREACH', :publicId,
				        :baseMonth, :effectiveReserve,
				        :minimumBalance, :maximumShortfall)
				""")
				.param("id", resultId).param("runId", runId)
				.param("minimumBalance", monthlyMinimumBalance)
				.param("maximumShortfall", maximumShortfall)
				.param("safetyMargin", monthlyMinimumBalance - effectiveReserve)
				.param("now", NOW).param("publicId", "res_candidate-" + resultId)
				.param("baseMonth", NOW.atZoneSameInstant(ZoneId.of("Asia/Seoul"))
						.toLocalDate().withDayOfMonth(1))
				.param("effectiveReserve", effectiveReserve)
				.update();
		return resultId;
	}
}
