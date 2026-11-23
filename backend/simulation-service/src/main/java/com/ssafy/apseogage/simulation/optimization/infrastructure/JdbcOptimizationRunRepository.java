package com.ssafy.apseogage.simulation.optimization.infrastructure;

import com.ssafy.apseogage.simulation.common.api.PublicId;
import com.ssafy.apseogage.simulation.engine.domain.GoalEvaluation;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.optimization.domain.AutoPlacementSearch;
import com.ssafy.apseogage.simulation.optimization.domain.LexicographicRanking.PlacementAssignment;
import com.ssafy.apseogage.simulation.optimization.domain.OptimizationResultState;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import javax.sql.DataSource;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@link AutoPlacementSearch.Result}를 {@code simulation.optimization_run}·
 * {@code optimization_candidate}에 저장한다(BE-033 Spec §구현범위 8, V15 Migration).
 *
 * <p>이 저장은 완료 시점 <b>한 번</b>만 일어난다 — {@code simulation_job}처럼 진행 중 상태를
 * 여러 번 갱신하지 않는다. 진행 정보는 이미 {@code simulation_job}이 담당한다(JOB-01).
 *
 * <p>{@code perspective}·{@code is_duplicate}·{@code selection_reason}·{@code simulation_result_id}는
 * {@link AutoPlacementSearch.PersistableCandidate}(BE-035,
 * {@code OptimizationJobExecutor#selectForPersistence}가 조립)로 채운다. {@code score}(단일
 * 스칼라 점수)는 채우지 않는다 — 사전식 순위는 단일 점수가 아니라 기준 2개의 순서다
 * (FR-OPT-007, ERD COMMENT).
 *
 * <p>2026-09-24(Spec 2026-09-24-search-v2-reduction-and-top10-ranking §7)부터 관점별 상위 최대 10개를
 * 저장하고 <b>모든 행</b>이 {@code simulation_result_id}를 갖는다(평가 실패 시에만 {@code NULL}).
 * {@code is_duplicate}는 항상 {@code false}다. 그 전 탐색은 추천안 + Job 소유 관점 개선안(최대 10개)만
 * 결과를 가졌다(OQ-049 D1). 후보 {@code SimulationResult}는 <b>월별 해상도만</b> 채운다 — 일별
 * 30일 축은 계산하지 않는다(후보 탐색 자체가 월별 배치 문제이고, {@code CandidateEvaluator}가
 * 월별 전개만 만든다). 그래서 daily 전용 NOT NULL 컬럼(minimum_balance 등)에도 월별 값을 쓰고,
 * CHECK 제약(safety_margin = minimum_balance - effective_reserve_amount 등)은 그 값들로부터
 * 직접 계산해 만족시킨다 — Hard Constraint(Cash Gap)는 이미 걸러졌으므로(BE-034) 저장되는
 * 모든 후보의 {@code minimum_balance}는 0 이상이고 {@code first_cash_gap_month}는 항상 {@code null}이다.
 */
@org.springframework.stereotype.Repository
public class JdbcOptimizationRunRepository {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final NamedParameterJdbcTemplate jdbc;

	public JdbcOptimizationRunRepository(DataSource dataSource) {
		this.jdbc = new NamedParameterJdbcTemplate(dataSource);
	}

	/**
	 * @param topK 관점별로 저장할 최대 후보 수(K=10, 2026-09-24 — 예전 K=20). 관점마다 앞에서부터
	 *     자른다 — 두 관점을 합쳐 자르지 않는다(Spec §구현범위 5)
	 * @param reductionRounds AI-003 Track B 축소 라운드 수(0~3). Track A나 축소 미적용은 0.
	 *     {@code retry_no}·{@code reduction_rounds} 두 컬럼에 같은 값을 쓴다(OQ-044 일원화,
	 *     V16 Migration)
	 * @param persistableCandidates {@code OptimizationJobExecutor#selectForPersistence}가 조립한
	 *     관점·중복·선정 근거·(필요한 후보만) {@code GoalEvaluation}. {@code result}의 두 순위
	 *     리스트와 같은 배치를 가리켜야 한다 — 호출자가 같은 탐색 1회의 산출물을 그대로 넘긴다
	 * @param baseMonth 후보 {@code SimulationResult}의 {@code base_month} — 이 Run 이 평가한
	 *     Twin 의 기준월(모든 후보가 같은 기준월을 쓴다)
	 * @return 이 실행의 {@code public_id}(OPT-02 {@code optimizationId})
	 */
	public String save(
			long simulationJobId,
			long scenarioVersionId,
			long twinVersionId,
			String engineVersion,
			AutoPlacementSearch.Result result,
			Instant createdAt,
			Instant completedAt,
			int topK,
			int reductionRounds,
			GoalEvaluation topCandidateGoal,
			List<AutoPlacementSearch.PersistableCandidate> persistableCandidates,
			YearMonth baseMonth) {
		String runPublicId = PublicId.generate(PublicId.Prefix.OPTIMIZATION_RUN).value();
		boolean feasible = result.resultState() != OptimizationResultState.INFEASIBLE;

		MapSqlParameterSource runParams = new MapSqlParameterSource()
				.addValue("simulationJobId", simulationJobId)
				.addValue("scenarioVersionId", scenarioVersionId)
				.addValue("twinVersionId", twinVersionId)
				.addValue("status", "SUCCEEDED")
				.addValue("engineVersion", engineVersion)
				.addValue("feasible", feasible)
				.addValue("samplingApplied", false) // Track A/B 모두 전수 탐색 — 샘플링 미적용(BE-033 범위)
				// AI-003 축소 라운드 수. retry_no·reduction_rounds 두 컬럼 모두 같은 값이다
				// (OQ-044 "retryCount는 AI 축소 카운터로 일원화").
				.addValue("retryNo", reductionRounds)
				.addValue("reductionRounds", reductionRounds)
				.addValue("createdAt", offsetDateTime(createdAt))
				.addValue("completedAt", offsetDateTime(completedAt))
				.addValue("publicId", runPublicId)
				.addValue("generatedCandidates", result.generatedCandidates())
				.addValue("evaluatedCandidates", result.evaluatedCandidates())
				.addValue("rejectedByConstraint", result.rejectedByConstraint())
				.addValue("resultState", result.resultState().name())
				.addValue("searchComplete", result.searchComplete())
				.addValue("conflicts", toConflictsJson(result))
				// MVP 제외 확정(OQ-044) — BE-036 폐기로 생산자가 없어 항상 빈 배열이다.
				.addValue("minimumRelaxations", "[]")
				.addValue("goalEvaluation", toGoalEvaluationJson(topCandidateGoal));

		jdbc.update(
				"""
				INSERT INTO simulation.optimization_run
				  (simulation_job_id, scenario_version_id, twin_version_id, status, engine_version,
				   feasible, sampling_applied, retry_no, reduction_rounds, created_at, completed_at, public_id,
				   generated_candidates, evaluated_candidates, rejected_by_constraint,
				   result_state, search_complete, conflicts, minimum_relaxations, goal_evaluation)
				VALUES
				  (:simulationJobId, :scenarioVersionId, :twinVersionId, :status, :engineVersion,
				   :feasible, :samplingApplied, :retryNo, :reductionRounds, :createdAt, :completedAt, :publicId,
				   :generatedCandidates, :evaluatedCandidates, :rejectedByConstraint,
				   :resultState, :searchComplete, CAST(:conflicts AS jsonb), CAST(:minimumRelaxations AS jsonb),
				   CAST(:goalEvaluation AS jsonb))
				""",
				runParams);

		long runId = jdbc.queryForObject(
				"SELECT optimization_run_id FROM simulation.optimization_run WHERE public_id = :publicId",
				Map.of("publicId", runPublicId), Long.class);

		// BE-035 §구현범위 5 — 관점별로 topK 를 자른다(두 관점을 합쳐 자르지 않는다).
		List<AutoPlacementSearch.PersistableCandidate> keepReserveRows = persistableCandidates.stream()
				.filter(c -> "KEEP_RESERVE".equals(c.perspective()))
				.toList();
		List<AutoPlacementSearch.PersistableCandidate> maxRevenueRows = persistableCandidates.stream()
				.filter(c -> "MAX_REVENUE".equals(c.perspective()))
				.toList();
		List<AutoPlacementSearch.PersistableCandidate> toSave = new ArrayList<>();
		toSave.addAll(keepReserveRows.size() > topK ? keepReserveRows.subList(0, topK) : keepReserveRows);
		toSave.addAll(maxRevenueRows.size() > topK ? maxRevenueRows.subList(0, topK) : maxRevenueRows);

		for (int i = 0; i < toSave.size(); i++) {
			AutoPlacementSearch.PersistableCandidate row = toSave.get(i);
			int candidateNo = i + 1;
			Long simulationResultId = row.goalEvaluation() == null
					? null
					: saveCandidateSimulationResult(simulationJobId, twinVersionId, scenarioVersionId,
							engineVersion, row, baseMonth, completedAt);
			jdbc.update(
					"""
					INSERT INTO simulation.optimization_candidate
					  (optimization_run_id, candidate_no, modified_conditions, simulation_result_id,
					   perspective, is_duplicate, selection_reason, rank_no, selected, created_at, public_id)
					VALUES
					  (:runId, :candidateNo, CAST(:modifiedConditions AS jsonb), :simulationResultId,
					   :perspective, :isDuplicate, :selectionReason, :rankNo, :selected, :createdAt, :publicId)
					""",
					new MapSqlParameterSource()
							.addValue("runId", runId)
							.addValue("candidateNo", candidateNo)
							.addValue("modifiedConditions", toModifiedConditionsJson(row.assignments()))
							.addValue("simulationResultId", simulationResultId)
							.addValue("perspective", row.perspective())
							.addValue("isDuplicate", row.isDuplicate())
							.addValue("selectionReason", row.selectionReason())
							.addValue("rankNo", row.rankNo())
							.addValue("selected", row.selected())
							.addValue("createdAt", offsetDateTime(completedAt))
							.addValue("publicId", PublicId.generate(PublicId.Prefix.OPTIMIZATION_CANDIDATE).value()));
		}

		return runPublicId;
	}

	/**
	 * OPT-02 조회 (BE-033, docs/api-spec/endpoints/opt.md §OPT-02). {@code businessId} 는
	 * {@code simulation_job} 을 거쳐 확인한다 — {@code optimization_run} 자체는 사업장을 모른다.
	 * 타 사업장 값은 {@code empty} 를 반환하고 호출자가 404 로 옮긴다(NFR-007).
	 */
	public Optional<PersistedRun> findByPublicId(long businessId, String publicId) {
		return findByPublicId(businessId, null, publicId);
	}

	public Optional<PersistedRun> findByPublicId(long businessId, Long storeId, String publicId) {
		PersistedRun run;
		try {
			run = jdbc.queryForObject(
					"""
					SELECT r.public_id, j.scenario_public_id, j.scenario_version_no, j.twin_version_no,
					       r.scenario_version_id, r.result_state, r.feasible, r.generated_candidates,
					       r.evaluated_candidates, r.rejected_by_constraint, r.search_complete,
					       r.conflicts::text AS conflicts, r.minimum_relaxations::text AS minimum_relaxations,
					       r.goal_evaluation::text AS goal_evaluation, r.engine_version, j.input::text AS frozen_input
					FROM simulation.optimization_run r
					JOIN simulation.simulation_job j ON j.simulation_job_id = r.simulation_job_id
					WHERE r.public_id = :publicId AND j.business_id = :businessId
					""" + (storeId == null ? "" : " AND j.store_id = :storeId"),
					new MapSqlParameterSource().addValue("publicId", publicId).addValue("businessId", businessId)
							.addValue("storeId", storeId),
					(rs, rowNum) -> new PersistedRun(
							rs.getString("public_id"),
							rs.getString("scenario_public_id"),
							rs.getLong("scenario_version_no"),
							rs.getLong("twin_version_no"),
							rs.getLong("scenario_version_id"),
							rs.getString("result_state"),
							rs.getBoolean("feasible"),
							rs.getInt("generated_candidates"),
							rs.getInt("evaluated_candidates"),
							rs.getInt("rejected_by_constraint"),
							rs.getObject("search_complete", Boolean.class),
							List.of(),
							readConflicts(rs.getString("conflicts")),
							readRelaxations(rs.getString("minimum_relaxations")),
							readGoalEvaluation(rs.getString("goal_evaluation")), rs.getString("engine_version"),
							rs.getString("frozen_input")));
		} catch (EmptyResultDataAccessException notFound) {
			return Optional.empty();
		}

		// BE-035 — perspective·is_duplicate·selection_reason·simulation_result_id 를 같이 읽는다.
		// 2026-09-24 이후 탐색은 모든 행에 simulation_result 가 있다. 그 전 탐색은 추천안 + Job 소유 관점
		// 개선안만 있어(OQ-049 D1) LEFT JOIN 으로 나머지 후보(metrics 없음)도 행 자체는 그대로 나온다.
		List<PersistedCandidate> candidates = jdbc.query(
				"""
				SELECT oc.public_id, oc.rank_no, oc.selected, oc.perspective, oc.is_duplicate,
				       oc.selection_reason, oc.modified_conditions::text AS modified_conditions,
				       oc.trade_off, oc.actions::text AS actions,
				       sr.public_id AS result_public_id, sr.minimum_balance, sr.safety_margin,
				       sr.ending_balance, sr.first_cash_gap_at
				FROM simulation.optimization_candidate oc
				JOIN simulation.optimization_run r ON r.optimization_run_id = oc.optimization_run_id
				LEFT JOIN simulation.simulation_result sr ON sr.simulation_result_id = oc.simulation_result_id
				WHERE r.public_id = :publicId
				ORDER BY oc.rank_no, oc.perspective
				""",
				new MapSqlParameterSource().addValue("publicId", publicId),
				(rs, rowNum) -> new PersistedCandidate(
						rs.getString("public_id"), rs.getInt("rank_no"), rs.getBoolean("selected"),
						rs.getString("perspective"), rs.getBoolean("is_duplicate"),
						rs.getString("selection_reason"),
						readModifiedConditions(rs.getString("modified_conditions")),
						rs.getString("result_public_id"),
						rs.getObject("minimum_balance") == null ? null : rs.getLong("minimum_balance"),
						rs.getObject("safety_margin") == null ? null : rs.getLong("safety_margin"),
						rs.getObject("ending_balance") == null ? null : rs.getLong("ending_balance"),
						rs.getTimestamp("first_cash_gap_at") == null ? null
								: rs.getTimestamp("first_cash_gap_at").toInstant(),
						rs.getString("trade_off"), readActions(rs.getString("actions"))));

		return Optional.of(run.withCandidates(candidates));
	}

	/** JOB-01 {@code resultRef} 조립용 — {@code jobType=OPTIMIZATION} Job 이 성공하면 이 값으로 이어진다. */
	public Optional<String> findPublicIdBySimulationJobId(long simulationJobId) {
		return jdbc.query(
				"SELECT public_id FROM simulation.optimization_run WHERE simulation_job_id = :jobId",
				new MapSqlParameterSource().addValue("jobId", simulationJobId),
				(rs, rowNum) -> rs.getString("public_id"))
				.stream().findFirst();
	}

	/**
	 * SIM-02 {@code improvementSuggestions}(BE-035 §구현범위 7). 같은 시나리오·같은
	 * {@code twinVersionId}에서 {@code scenarioVersionId} 이하 버전 중 가장 최근에 성공한 탐색 1건에서,
	 * 주어진 관점(사용자가 고른 운영 유형)의 {@code is_duplicate=false} 후보를 순위 오름차순으로 최대
	 * {@code limit}개 돌려준다. 조회 시점에 Engine 을 다시 돌리지 않는다 — 저장된 후보를 꺼낼 뿐이다(FR-SIM-023).
	 *
	 * <p>이전 버전까지 보는 이유 — 추천 배치를 적용하면 카드 저장마다 새 버전이 생겨, 최종 결과는
	 * 탐색보다 뒤 버전이다(2026-09-28 Spec). 그 탐색을 써도 되는지(카드가 실행 월만 달라졌는지)는
	 * 호출자가 {@link SuggestionCandidate#searchScenarioVersionId()}로 판정한다.
	 *
	 * @return 대응하는 탐색이 없으면 빈 리스트 — 추정하지 않는다
	 */
	public List<SuggestionCandidate> findImprovementSuggestions(
			long scenarioVersionId, long twinVersionId, String perspective, int limit) {
		return jdbc.query(
				"""
				SELECT oc.public_id AS candidate_public_id, oc.rank_no, oc.selection_reason,
				       oc.modified_conditions::text AS modified_conditions, oc.trade_off,
				       sr.public_id AS result_public_id, sr.minimum_balance,
				       r.scenario_version_id AS search_scenario_version_id,
				       sr.profile_evaluation::text AS profile_evaluation
				FROM simulation.optimization_candidate oc
				JOIN simulation.optimization_run r ON r.optimization_run_id = oc.optimization_run_id
				JOIN simulation.simulation_result sr ON sr.simulation_result_id = oc.simulation_result_id
				WHERE r.optimization_run_id = (
				    SELECT r2.optimization_run_id
				    FROM simulation.optimization_run r2
				    JOIN simulation.scenario_version sv2 ON sv2.scenario_version_id = r2.scenario_version_id
				    JOIN simulation.scenario_version target ON target.scenario_version_id = :scenarioVersionId
				    WHERE sv2.scenario_id = target.scenario_id AND sv2.version_no <= target.version_no
				      AND r2.twin_version_id = :twinVersionId
				      AND r2.status = 'SUCCEEDED'
				    ORDER BY sv2.version_no DESC, r2.completed_at DESC
				    LIMIT 1
				)
				AND oc.perspective = :perspective AND oc.is_duplicate = false
				ORDER BY oc.rank_no
				LIMIT :limit
				""",
				new MapSqlParameterSource()
						.addValue("scenarioVersionId", scenarioVersionId)
						.addValue("twinVersionId", twinVersionId)
						.addValue("perspective", perspective)
						.addValue("limit", limit),
				(rs, rowNum) -> new SuggestionCandidate(
						rs.getString("candidate_public_id"), rs.getInt("rank_no"),
						rs.getString("selection_reason"), readModifiedConditions(rs.getString("modified_conditions")),
						rs.getString("result_public_id"), rs.getLong("minimum_balance"),
						rs.getString("trade_off"), rs.getLong("search_scenario_version_id"),
						readMonthlyEndingBalances(rs.getString("profile_evaluation"))));
	}

	/**
	 * {@link #findImprovementSuggestions} 결과 1건 — SIM-02 {@code improvementSuggestions[]} 재료.
	 *
	 * <p>{@code candidatePublicId}는 {@code optimization_candidate.public_id}({@code cnd_…})다 —
	 * SIM-02 응답의 {@code suggestionId}로 나가는 공개 식별자다.
	 * {@link AutoPlacementSearch.PersistableCandidate}의 {@code candidateId}(배정 정규화 키, 내부
	 * 전용이며 컬럼으로 저장되지 않는다)와 <b>다른 값</b>이라 이름을 구분한다.
	 *
	 * <p>{@code searchScenarioVersionId}는 후보를 만든 탐색의 버전이고, {@code monthlyEndingBalances}는
	 * 후보 결과 {@code profile_evaluation.monthly}의 {@code month}·{@code endingBalance}다(없으면 {@code null}).
	 */
	public record SuggestionCandidate(
			String candidatePublicId, int rankNo, String selectionReason,
			Map<String, String> modifiedConditions, String resultPublicId, long minimumBalance,
			String tradeOff, long searchScenarioVersionId, List<Map<String, Object>> monthlyEndingBalances) {
	}

	private static Map<String, String> readModifiedConditions(String json) {
		if (json == null) {
			return Map.of();
		}
		return JSON.readValue(json, Map.class);
	}

	/** 저장값을 옮기기만 한다 — {@code monthly}가 없거나 비면 0원으로 채우지 않고 {@code null}. */
	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> readMonthlyEndingBalances(String profileEvaluationJson) {
		if (profileEvaluationJson == null) {
			return null;
		}
		Object monthly = JSON.readValue(profileEvaluationJson, Map.class).get("monthly");
		if (!(monthly instanceof List<?> rows) || rows.isEmpty()) {
			return null;
		}
		List<Map<String, Object>> out = new ArrayList<>(rows.size());
		for (Object row : rows) {
			Map<String, Object> m = (Map<String, Object>) row;
			Map<String, Object> item = new LinkedHashMap<>();
			item.put("month", m.get("month"));
			item.put("endingBalance", ((Number) m.get("endingBalance")).longValue());
			out.add(item);
		}
		return out;
	}

	/** {@code actions} — {@code V21} 이전 행은 {@code NULL} 이다. 그때는 빈 목록이다. */
	@SuppressWarnings("unchecked")
	private static List<String> readActions(String json) {
		if (json == null) {
			return List.of();
		}
		return JSON.readValue(json, List.class);
	}

	/**
	 * 추천안의 Trade-off·실행 행동을 채운다 ({@code AI-005}, {@code S15P21A308-296}).
	 *
	 * <p><b>탐색 결과 저장과 같은 트랜잭션에 두지 않는다.</b> 이 값은 LLM 호출로 만들어지고,
	 * 그 호출이 느리거나 실패해도 이미 확정된 탐색 결과를 되돌릴 이유가 없다 (Spec §예외상황 4).
	 *
	 * <p>목록에 없는 후보는 건드리지 않는다 — {@code NULL} 로 남는 것이 "설명하지 않았다"다.
	 *
	 * @param narrationsByCandidateId 후보 공개 ID → {@code (tradeOff, actions)}
	 */
	public void updatePlanNarrations(Map<String, PlanNarrationRow> narrationsByCandidateId) {
		for (Map.Entry<String, PlanNarrationRow> e : narrationsByCandidateId.entrySet()) {
			jdbc.update(
					"""
					UPDATE simulation.optimization_candidate
					   SET trade_off = :tradeOff, actions = CAST(:actions AS jsonb)
					 WHERE public_id = :publicId
					""",
					new MapSqlParameterSource()
							.addValue("tradeOff", e.getValue().tradeOff())
							.addValue("actions", JSON.writeValueAsString(e.getValue().actions()))
							.addValue("publicId", e.getKey()));
		}
	}

	/** {@link #updatePlanNarrations} 입력 1건. */
	public record PlanNarrationRow(String tradeOff, List<String> actions) {
	}

	/**
	 * OPT-02 응답 조립에 필요한 필드. {@code scenarioVersionId}는 공개 ID 가 아니라 내부 PK다 —
	 * 컨트롤러가 {@code plans[].changes}·{@code kept}를 만들 때 카드 스냅샷을 조회하는 데만 쓴다.
	 */
	public record PersistedRun(
			String optimizationId,
			String scenarioId,
			long scenarioVersion,
			long twinVersion,
			long scenarioVersionId,
			String resultState,
			boolean feasible,
			int generatedCandidates,
			int evaluatedCandidates,
			int rejectedByConstraint,
			Boolean searchComplete,
			List<PersistedCandidate> candidates,
			List<Conflict> conflicts,
			List<MinimumRelaxation> minimumRelaxations,
			Map<String, Object> goalEvaluation, String engineVersion, String frozenInput) {

		PersistedRun withCandidates(List<PersistedCandidate> candidates) {
			return new PersistedRun(optimizationId, scenarioId, scenarioVersion, twinVersion, scenarioVersionId,
					resultState, feasible, generatedCandidates, evaluatedCandidates, rejectedByConstraint,
					searchComplete, candidates, conflicts, minimumRelaxations, goalEvaluation, engineVersion, frozenInput);
		}
	}

	/**
	 * {@code modifiedConditions} 는 {cardId: "YYYY-MM"} — {@link #toModifiedConditionsJson}의
	 * 역직렬화. {@code resultPublicId}·{@code minimumBalance}·{@code safetyMargin}·
	 * {@code endingBalance}·{@code firstCashGapAt}는 이 후보에 저장된 {@code simulation_result}가
	 * 있을 때만 채워진다(추천안 + Job 소유 관점 개선안 최대 10개뿐, OQ-049 D1) — 나머지는 전부
	 * {@code null}이다.
	 */
	/**
	 * @param tradeOff 감수해야 하는 점 ({@code AI-005}, {@code V21}). 설명이 없으면 {@code null} —
	 *     빈 문자열이 아니다. "설명했는데 내용이 없다"와 "설명하지 않았다"는 다르다
	 * @param actions  실행 행동. 설명이 없으면 빈 목록
	 */
	public record PersistedCandidate(
			String candidateId, int rankNo, boolean selected, String perspective, boolean isDuplicate,
			String selectionReason, Map<String, String> modifiedConditions, String resultPublicId,
			Long minimumBalance, Long safetyMargin, Long endingBalance, Instant firstCashGapAt,
			String tradeOff, List<String> actions) {

		public PersistedCandidate {
			actions = List.copyOf(java.util.Objects.requireNonNullElse(actions, List.of()));
		}
	}

	/**
	 * {@code resultState=INFEASIBLE}일 때만 1건 채운다(BE-034 §구현범위 5, FR-OPT-010,
	 * docs/api-spec/endpoints/opt.md §유효 후보 없음 예시와 같은 필드 이름). {@code constraints}는
	 * {@link AutoPlacementSearch.Result#lockedCardConstraints()}를 그대로 담은 {@code
	 * "{제약종류}({카드명} {실행월})"} 형식 문자열 목록이다(예: {@code "FIXED_CARD_DATE(직원 채용
	 * 10월)"}).
	 */
	public record Conflict(List<String> constraints, String reason) {
	}

	/**
	 * {@code minimumRelaxations}("뭘 풀면 가능해지는지")는 MVP 제외가 확정됐다(2026-09-14,
	 * OQ-044 — 제한 재탐색을 맡을 BE-036이 폐기되어 생산자가 없다). 이 저장은 항상 빈 배열만
	 * 쓴다. 레코드 타입은 {@code opt.md}가 여전히 배열 필드로 정의하는 응답 계약을 표현하기
	 * 위해 남긴다 — 값을 채우는 계산 로직은 만들지 않는다.
	 */
	public record MinimumRelaxation(String constraint, String suggestedValue, String expectedEffect) {
	}

	/**
	 * 1등 후보의 월별 목표 평가를 저장 모양으로 만든다 (V17, BE-033).
	 *
	 * <p><b>CARD-06 200 응답의 {@code goalEvaluation}과 같은 모양</b>으로 만든다 — OPT-02가 이
	 * JSON을 그대로 돌려주므로 두 응답이 저절로 같아진다. 금액은 {@link Money}를 그대로 싣지 않고
	 * {@code won()}으로 평탄화한다(원 단위 정수, FR-NORM-003). 유효 후보가 없으면 {@code null}이다.
	 */
	private static String toGoalEvaluationJson(GoalEvaluation goal) {
		if (goal == null) {
			return null;
		}
		List<Map<String, Object>> monthly = new ArrayList<>(goal.monthly().size());
		for (GoalEvaluation.MonthlyGoal row : goal.monthly()) {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("month", row.month().toString());
			m.put("baselineRevenue", row.baselineRevenue() == null ? null : row.baselineRevenue().won());
			m.put("baselineNetCashflow", row.baselineNetCashflow() == null ? null : row.baselineNetCashflow().won());
			m.put("storeReserveWish", row.storeReserveWish().won());
			m.put("targetBalance", row.targetBalance().won());
			m.put("endingBalance", row.endingBalance().won());
			m.put("netCashflow", row.netCashflow().won());
			m.put("shortfall", row.shortfall().won());
			monthly.add(m);
		}
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("monthly", monthly);
		json.put("shortfallMonthCount", goal.shortfallMonthCount());
		json.put("totalShortfall", goal.totalShortfall().won());
		json.put("minimumGoalMargin", goal.minimumGoalMargin() == null ? null : goal.minimumGoalMargin().won());
		json.put("totalRevenue", goal.totalRevenue());
		json.put("totalOperatingResult", goal.totalOperatingResult());
		json.put("hardConstraintsSatisfied", goal.hardConstraintsSatisfied());
		json.put("status", goal.status().name());
		json.put("riskResolution", goal.riskResolution());
		json.put("limitations", goal.limitations());
		return JSON.writeValueAsString(json);
	}

	/** 저장한 JSON을 그대로 돌려준다 — 재계산하지 않으므로 CARD-06 200 과 항상 같은 값이다. */
	private static Map<String, Object> readGoalEvaluation(String json) {
		return json == null ? null : JSON.readValue(json, Map.class);
	}

	/**
	 * 후보 하나의 {@code simulation_run}(run_type=CANDIDATE) + {@code simulation_result}를
	 * 저장하고 {@code simulation_result_id}를 돌려준다(BE-035, OQ-049 D1). 월별 해상도만
	 * 채운다 — daily 전용 NOT NULL 컬럼에도 월별 값을 쓰고 CHECK 제약은 그 값으로부터 직접
	 * 계산해 만족시킨다(클래스 Javadoc 참조).
	 */
	private long saveCandidateSimulationResult(
			long simulationJobId, long twinVersionId, long scenarioVersionId, String engineVersion,
			AutoPlacementSearch.PersistableCandidate row, YearMonth baseMonth, Instant completedAt) {
		GoalEvaluation ge = row.goalEvaluation();
		List<GoalEvaluation.MonthlyGoal> monthly = ge.monthly();
		// 리뷰 M-2 — 호출자(selectForPersistence)가 goalEvaluable/revenueResolved 이던 후보만
		// evaluateWinner 로 재평가하므로, 그 결과의 policy·baselineRevenue 조합은 최초 평가 때와
		// 동일해 MonthlyGoals.of 가 다시 null 이 될 수 없다(GoalEvaluation.evaluate 가 그때만
		// monthly 를 비운다) — 즉 도달 불가 경로다. 부분 방어(Money.ZERO) 대신 여기서 명시적으로
		// 실패시켜, 가정이 깨졌을 때 잘못된 0원 데이터가 조용히 저장되는 것을 막는다(BR-007).
		if (monthly.isEmpty()) {
			throw new IllegalStateException(
					"후보 GoalEvaluation.monthly() 가 비어 있다 — selectForPersistence 의 전제(§구현범위 5)가 깨졌다");
		}

		Money minimumMonthEnd = null;
		YearMonth minimumMonthEndMonth = null;
		Money endingBalance = null;
		for (GoalEvaluation.MonthlyGoal m : monthly) {
			if (minimumMonthEnd == null || m.endingBalance().isLessThan(minimumMonthEnd)) {
				minimumMonthEnd = m.endingBalance();
				minimumMonthEndMonth = m.month();
			}
			endingBalance = m.endingBalance(); // 마지막 반복 후 12번째(마지막) 달의 값이 남는다
		}
		Money effectiveReserve = monthly.get(0).storeReserveWish();
		// Hard Constraint(Cash Gap)는 이미 걸러졌다(BE-034) — minimumMonthEnd 는 항상 0 이상이라
		// maximumShortfall 은 항상 0 이다. 그래도 공식대로 계산해 CHECK 제약을 그대로 만족시킨다.
		long minimumBalanceWon = minimumMonthEnd.won();
		long effectiveReserveWon = effectiveReserve.won();
		long safetyMarginWon = minimumBalanceWon - effectiveReserveWon;
		long maximumShortfallWon = Math.max(0L, -minimumBalanceWon);
		String riskVerdict = minimumBalanceWon < effectiveReserveWon ? "RESERVE_BREACH" : "SAFE";

		String runPublicId = PublicId.generate(PublicId.Prefix.BASELINE).value(); // simulation_run 공통 접두어(bsl_)
		jdbc.update(
				"""
				INSERT INTO simulation.simulation_run
				  (twin_version_id, simulation_job_id, scenario_version_id, run_type, result_type,
				   engine_version, status, input_snapshot, started_at, completed_at, created_at,
				   candidate_no, is_representative, rank_no, public_id)
				VALUES
				  (:twinVersionId, :simulationJobId, :scenarioVersionId, 'CANDIDATE', 'FINAL', :engineVersion,
				   'SUCCEEDED', CAST(:inputSnapshot AS jsonb), :completedAt, :completedAt, :completedAt,
				   :candidateNo, :isRepresentative, :rankNo, :publicId)
				""",
				new MapSqlParameterSource()
						.addValue("twinVersionId", twinVersionId)
						.addValue("simulationJobId", simulationJobId)
						.addValue("scenarioVersionId", scenarioVersionId)
						.addValue("engineVersion", engineVersion)
						.addValue("inputSnapshot", toModifiedConditionsJson(row.assignments()))
						.addValue("completedAt", offsetDateTime(completedAt))
						.addValue("candidateNo", row.rankNo())
						// 리뷰 H-2 — 항상 false 다. simulation_run.is_representative 는 "그
						// 시나리오의 공식 대표 결과"를 뜻하고(SimulationResultReadTool·
						// JdbcScenarioLifecycleRepository 가 그 의미로 조회한다), 후보 결과는
						// 채택 전 가정일 뿐이다 — "이 관점의 추천안"이라는 의미는
						// optimization_candidate.selected 로만 표현한다. 두 개념을 같은 컬럼에
						// 얹으면 조회 쪽이 후보를 대표 결과로 오인한다(run_type<>'CANDIDATE'
						// 방어와 별개로, 애초에 참을 넣지 않는다).
						.addValue("isRepresentative", false)
						.addValue("rankNo", row.rankNo())
						.addValue("publicId", runPublicId));
		long runId = jdbc.queryForObject(
				"SELECT simulation_run_id FROM simulation.simulation_run WHERE public_id = :publicId",
				Map.of("publicId", runPublicId), Long.class);

		String resultPublicId = PublicId.generate(PublicId.Prefix.RESULT).value();
		jdbc.update(
				"""
				INSERT INTO simulation.simulation_result
				  (simulation_run_id, minimum_balance, maximum_shortfall, safety_margin, ending_balance,
				   risk_verdict, base_month, effective_reserve_amount, reserve_source,
				   minimum_month_end_balance, minimum_month_end_balance_month, maximum_month_end_shortfall,
				   minimum_goal_margin, profile_evaluation, created_at, public_id)
				VALUES
				  (:runId, :minimumBalance, :maximumShortfall, :safetyMargin, :endingBalance, :riskVerdict,
				   :baseMonth, :effectiveReserve, 'BUSINESS_SETTING',
				   :minimumBalance, :minimumMonthEndBalanceMonth, :maximumShortfall,
				   :minimumGoalMargin, CAST(:profileEvaluation AS jsonb), :completedAt, :publicId)
				""",
				new MapSqlParameterSource()
						.addValue("runId", runId)
						.addValue("minimumBalance", minimumBalanceWon)
						.addValue("maximumShortfall", maximumShortfallWon)
						.addValue("safetyMargin", safetyMarginWon)
						.addValue("endingBalance", endingBalance.won())
						.addValue("riskVerdict", riskVerdict)
						.addValue("baseMonth", java.sql.Date.valueOf(baseMonth.atDay(1)))
						.addValue("effectiveReserve", effectiveReserveWon)
						.addValue("minimumMonthEndBalanceMonth", java.sql.Date.valueOf(minimumMonthEndMonth.atDay(1)))
						.addValue("minimumGoalMargin", ge.minimumGoalMargin() == null ? null : ge.minimumGoalMargin().won())
						.addValue("profileEvaluation", toGoalEvaluationJson(ge))
						.addValue("completedAt", offsetDateTime(completedAt))
						.addValue("publicId", resultPublicId));

		return jdbc.queryForObject(
				"SELECT simulation_result_id FROM simulation.simulation_result WHERE public_id = :publicId",
				Map.of("publicId", resultPublicId), Long.class);
	}

	/** {cardId: "YYYY-MM"} 형태로 이 후보의 배정을 직렬화한다(감사·재현용). */
	private static String toModifiedConditionsJson(List<PlacementAssignment> assignments) {
		Map<String, String> byCard = new TreeMap<>();
		for (PlacementAssignment a : assignments) {
			byCard.put(a.cardId(), a.month().toString());
		}
		return JSON.writeValueAsString(byCard);
	}

	/**
	 * {@code result.resultState() != INFEASIBLE}이면 {@code "[]"}. INFEASIBLE이면 잠금·직접
	 * 선택 카드의 고정 조건 전부를 한 항목의 {@code constraints}로 묶는다 — 이 조합 전체가
	 * 전수 탐색을 통과 못 했다는 뜻이라 여러 조건을 각각 별개 원인으로 분리하지 않는다
	 * (분리하려면 제약을 하나씩 풀며 재탐색해야 하고, 그건 이 계산이 하지 않는다).
	 */
	private static String toConflictsJson(AutoPlacementSearch.Result result) {
		if (result.resultState() != OptimizationResultState.INFEASIBLE
				|| result.lockedCardConstraints().isEmpty()) {
			return "[]";
		}
		var conflict = new Conflict(result.lockedCardConstraints(),
				"조합 " + result.generatedCandidates() + "개를 모두 검토했지만 이 조건들을 만족하는 배치가 없습니다.");
		return JSON.writeValueAsString(List.of(conflict));
	}

	private static List<Conflict> readConflicts(String json) {
		if (json == null) {
			return List.of();
		}
		return JSON.readValue(json, JSON.getTypeFactory().constructCollectionType(List.class, Conflict.class));
	}

	private static List<MinimumRelaxation> readRelaxations(String json) {
		if (json == null) {
			return List.of();
		}
		return JSON.readValue(json,
				JSON.getTypeFactory().constructCollectionType(List.class, MinimumRelaxation.class));
	}

	private static OffsetDateTime offsetDateTime(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}
}
