package com.ssafy.apseogage.simulation.ai.toolgateway.infrastructure;

import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ReadOnlyTool;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.ai.whatif.infrastructure.WhatIfSimulateTool;
import com.ssafy.apseogage.simulation.card.application.CardStorageService;
import com.ssafy.apseogage.simulation.card.application.CurrentTwinPlanRecompute;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyProjection;
import com.ssafy.apseogage.simulation.run.domain.SimulationResult;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 요청에 지정된 계획의 계산 결과와 월별 흐름을 읽는다 (FR-AI-005, FR-AI-016).
 *
 * <p><b>이 Tool 이 돌려주는 값이 답변의 금융 정본이다.</b> AI 는 이 숫자를 인용만 하고
 * 다시 계산하지 않는다 (FR-AI-010, CLAUDE.md §7). 상위 계층은 답변의 금액·날짜가
 * 여기 있는 값과 일치하는지 교차검증하고, 다르면 답변을 폐기한다.
 *
 * <p>금액은 모두 <b>원 단위 정수</b>다 (FR-NORM-003).
 */
@Component
public class SimulationResultReadTool implements ReadOnlyTool {

	/**
	 * 조건 4개가 각각 이유를 갖는다.
	 *
	 * <ul>
	 *   <li>{@code business_id} · {@code store_id} — 사업장 격리 (FR-AI-016, NFR-007)
	 *   <li>{@code version_no} · {@code twin_version_no} — 요청에 고정한 기준 버전.
	 *       최신 결과를 조용히 섞지 않는다 (FR-AI-014, AI 경계 가이드 §3.3)
	 *   <li>{@code result_type IN ('FINAL','REEVALUATED')} — PREVIEW 는 저장·비교·알림
	 *       판정에 쓰지 않는다 (BR-016). AI-06 도 Preview 를 설명 대상에서 제외한다.
	 *       BE-044(OQ-046 ②) 결정으로 PREVIEW 행을 만드는 경로가 없어 이 조건은 현재
	 *       걸러낼 행이 없다 — 저장 정책이 바뀌면 다시 쓰인다. 지우지 않는다
	 *   <li>{@code is_representative} — Optimization 후보가 여러 개면 대표 1개만 근거로 쓴다
	 *       (FR-OPT-008)
	 *   <li>{@code run_type <> 'CANDIDATE'} — BE-035 리뷰 H-2. {@code optimization_candidate}
	 *       가 참조하는 후보 결과도 {@code run_type='CANDIDATE'}·{@code result_type='FINAL'}로
	 *       저장된다({@code JdbcOptimizationRunRepository.saveCandidateSimulationResult}) —
	 *       채택되지 않은 가정 배치의 숫자를 "현재 결과"로 설명하지 않도록 명시적으로 제외한다
	 *       (CLAUDE.md §7, BR-013)
	 * </ul>
	 *
	 * <p>기준 버전 조건은 {@link #RESULT_SQL} 에만 있다. {@link #EARLIER_RESULT_SQL} 은 나머지 조건을
	 * 그대로 쓰고 버전만 풀어, 기준 시점을 밝힌 이전 결과를 찾는다 (Spec 2026-09-26-chat-accuracy-and-tone 2).
	 */
	private static final String RESULT_BASE_SQL = """
			SELECT r.public_id               AS result_public_id,
			       r.risk_verdict            AS risk_verdict,
			       r.minimum_balance         AS minimum_balance,
			       r.minimum_balance_at      AS minimum_balance_at,
			       r.maximum_shortfall       AS maximum_shortfall,
			       r.safety_margin           AS safety_margin,
			       r.ending_balance          AS ending_balance,
			       r.first_cash_gap_at       AS first_cash_gap_at,
			       r.first_reserve_breach_at AS first_reserve_breach_at,
			       r.cash_gap_recovery_at    AS cash_gap_recovery_at,
			       r.reserve_recovery_at     AS reserve_recovery_at,
			       r.source_synced_at        AS source_synced_at,
			       run.engine_version        AS engine_version,
			       j.twin_version_no         AS twin_version_no,
			       run.simulation_run_id     AS simulation_run_id,
			       sv.version_no             AS scenario_version_no,
			       r.created_at              AS analyzed_at,
			       (SELECT c.title
			          FROM simulation.scenario_card c
			         WHERE c.scenario_version_id = sv.scenario_version_id
			           AND c.enabled
			         ORDER BY c.scenario_card_id
			         LIMIT 1)                AS card_title
			  FROM simulation.scenario s
			  JOIN simulation.scenario_version sv
			    ON sv.scenario_id = s.scenario_id
			  JOIN simulation.simulation_run run
			    ON run.scenario_version_id = sv.scenario_version_id
			  JOIN simulation.simulation_result r
			    ON r.simulation_run_id = run.simulation_run_id
			  JOIN simulation.simulation_job j
			    ON j.simulation_job_id = run.simulation_job_id
			 WHERE s.scenario_id       = :scenarioId
			   AND s.business_id       = :businessId
			   AND s.store_id          = :storeId
			   AND s.deleted_at IS NULL
			   AND run.status          = 'SUCCEEDED'
			   AND run.result_type     IN ('FINAL', 'REEVALUATED')
			   AND run.is_representative = TRUE
			   AND run.run_type        <> 'CANDIDATE'
			""";

	private static final String RESULT_SQL = RESULT_BASE_SQL + """
			   AND sv.version_no       = :scenarioVersion
			   AND j.twin_version_no   = :twinVersion
			 ORDER BY r.created_at DESC
			 LIMIT 1
			""";

	/**
	 * 기준 버전 결과가 없을 때 같은 계획의 <b>가장 최근 대표 결과</b>
	 * (Spec 2026-09-26-chat-accuracy-and-tone 2).
	 *
	 * <p>계획을 저장한 뒤 가게 자료를 다시 분석하면 Twin 버전이 올라가 기준 버전 결과가 없어진다 —
	 * 운영에서 "지금 계획대로면 언제 위험해?" 가 자료 없음으로 끝났다. 현재 계획 버전의 결과를 먼저,
	 * 없으면 가장 최근 계획 버전의 결과를 쓴다. 숫자는 그 결과 그대로이고, 호출자가 기준 시점을
	 * 밝힐 수 있게 {@code previousAnalysis}·{@code analyzedAt} 을 싣는다 — 조용히 섞지 않는다 (FR-AI-014).
	 */
	private static final String EARLIER_RESULT_SQL = RESULT_BASE_SQL + """
			 ORDER BY (sv.version_no = :scenarioVersion) DESC, sv.version_no DESC, r.created_at DESC
			 LIMIT 1
			""";

	/**
	 * 월 단위만 읽는다. 일 단위(30일 진단)는 이 질의 범위가 아니다 (FR-SIM-003).
	 *
	 * <p>{@code data_type = 'SCENARIO'} — 계획 대비 비교(BASELINE/SCENARIO 병기, S15P21A308-260)
	 * 도입 이후 같은 Run 에 두 계열이 함께 저장된다. dailyRisk 등 다른 AI 컨텍스트가
	 * 계획 결과 하나만 노출하는 것과 같은 이유로, AI 도 계획(SCENARIO) 축만 본다.
	 * 필터가 없으면 같은 달이 두 번 섞여 나가고 동률 정렬 순서가 DB 임의가 된다.
	 */
	private static final String TIMELINE_SQL = """
			SELECT t.period_start     AS period_start,
			       t.period_end       AS period_end,
			       t.cash_in          AS cash_in,
			       t.cash_out         AS cash_out,
			       t.closing_balance  AS closing_balance
			  FROM simulation.simulation_timeline t
			 WHERE t.simulation_run_id = :runId
			   AND t.granularity       = 'MONTHLY'
			   AND t.data_type         = 'SCENARIO'
			 ORDER BY t.period_start
			""";

	/**
	 * 다시 계산할 계획 버전 — 요청에 고정한 계획 버전 그대로다. 결과 조회와 같은 사업장 격리 조건을 쓴다.
	 * 카드 제목은 {@link #RESULT_BASE_SQL} 과 같은 규칙(첫 켜진 카드)이다.
	 */
	private static final String PLAN_VERSION_SQL = """
			SELECT sv.scenario_version_id      AS scenario_version_id,
			       sv.effective_reserve_amount AS effective_reserve_amount,
			       (SELECT c.title
			          FROM simulation.scenario_card c
			         WHERE c.scenario_version_id = sv.scenario_version_id
			           AND c.enabled
			         ORDER BY c.scenario_card_id
			         LIMIT 1)                  AS card_title
			  FROM simulation.scenario s
			  JOIN simulation.scenario_version sv
			    ON sv.scenario_id = s.scenario_id
			 WHERE s.scenario_id  = :scenarioId
			   AND s.business_id  = :businessId
			   AND s.store_id     = :storeId
			   AND s.deleted_at IS NULL
			   AND sv.version_no  = :scenarioVersion
			""";

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	private final JdbcClient jdbcClient;
	private final CurrentTwinPlanRecompute recompute;

	public SimulationResultReadTool(JdbcClient jdbcClient, CurrentTwinPlanRecompute recompute) {
		this.jdbcClient = jdbcClient;
		this.recompute = recompute;
	}

	@Override
	public ToolCode code() {
		return ToolCode.SIMULATION_RESULT_READ;
	}

	@Override
	public Map<String, Object> read(AiRequestContext context, Map<String, String> params) {
		if (!context.hasScenario() || !context.basis().hasScenario()) {
			return Map.of();
		}

		Optional<ResultRow> found = find(RESULT_SQL, context);
		boolean earlier = found.isEmpty();
		if (earlier) {
			// 기준 Twin 결과가 없다 — 먼저 계획 카드를 지금 Twin 으로 저장 없이 다시 계산한다.
			// 안 되면 이전 결과다 (Spec 2026-09-26-chat-accuracy-and-tone 2).
			Optional<Map<String, Object>> recomputed = recomputed(context);
			if (recomputed.isPresent()) {
				return recomputed.get();
			}
			found = find(EARLIER_RESULT_SQL, context);
		}

		if (found.isEmpty()) {
			// 이 계획에 확정 결과가 하나도 없다 — 기존처럼 자료 없음이다.
			return Map.of();
		}

		ResultRow row = found.get();
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("resultId", row.resultPublicId());
		payload.put("riskVerdict", row.riskVerdict());
		payload.put("minimumBalance", row.minimumBalance());
		payload.put("minimumBalanceAt", row.minimumBalanceAt());
		payload.put("maximumShortfall", row.maximumShortfall());
		payload.put("safetyMargin", row.safetyMargin());
		payload.put("endingBalance", row.endingBalance());
		payload.put("firstCashGapAt", row.firstCashGapAt());
		payload.put("firstReserveBreachAt", row.firstReserveBreachAt());
		payload.put("cashGapRecoveryAt", row.cashGapRecoveryAt());
		payload.put("reserveRecoveryAt", row.reserveRecoveryAt());
		payload.put("sourceSyncedAt", row.sourceSyncedAt());
		payload.put("engineVersion", row.engineVersion());
		// 호출자가 기준 버전을 다시 확인할 수 있게 <b>이 결과의</b> 버전을 돌려준다 (FR-AI-014).
		payload.put("twinVersion", row.twinVersionNo());
		payload.put("scenarioVersion", row.scenarioVersionNo());
		// 이전 분석 기준이면 표시한다. 날짜는 결과가 만들어진 날이다 — Twin 기준 시각은 이 스키마에 없다.
		payload.put("previousAnalysis", earlier);
		payload.put("analyzedAt", row.analyzedAt());
		// 후속 질문 템플릿에만 쓴다. 지표 조립은 이 키를 모른다 (Spec 2026-09-26-chat-accuracy-and-tone 4).
		payload.put("cardTitle", row.cardTitle());
		payload.put("monthlyTimeline", timeline(row.simulationRunId()));
		return payload;
	}

	/**
	 * 요청에 고정한 계획 버전의 카드를 요청에 고정한 Twin 으로 다시 계산한 결과 — 저장된 결과와 같은 모양이다.
	 * 숫자는 전부 엔진 결과다 (FR-AI-010). {@code resultId} 는 없다 — 저장하지 않았다 (FR-AI-020).
	 */
	private Optional<Map<String, Object>> recomputed(AiRequestContext context) {
		Optional<PlanVersion> version = jdbcClient.sql(PLAN_VERSION_SQL)
				.param("scenarioId", context.scenarioId())
				.param("businessId", context.businessId())
				.param("storeId", context.storeId())
				.param("scenarioVersion", context.basis().scenarioVersion())
				.query((rs, rowNum) -> new PlanVersion(rs.getLong("scenario_version_id"),
						rs.getObject("effective_reserve_amount", Long.class), rs.getString("card_title")))
				.optional();
		if (version.isEmpty()) {
			return Optional.empty();
		}
		Optional<CurrentTwinPlanRecompute.Recomputed> computed = recompute.recompute(
				new CardStorageService.Scope(context.userId(), context.businessId(), context.storeId()),
				version.get().scenarioVersionId(), version.get().reserve(), context.basis().twinVersion(),
				WhatIfSimulateTool.requestId());
		if (computed.isEmpty()) {
			return Optional.empty();
		}

		SimulationResult r = computed.get().result();
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("resultId", null);
		payload.put("riskVerdict", r.getRiskVerdict());
		payload.put("minimumBalance", r.getMinimumBalance());
		payload.put("minimumBalanceAt", kst(r.getMinimumBalanceAt()));
		payload.put("maximumShortfall", r.getMaximumShortfall());
		payload.put("safetyMargin", r.getSafetyMargin());
		payload.put("endingBalance", r.getEndingBalance());
		payload.put("firstCashGapAt", kst(r.getFirstCashGapAt()));
		payload.put("firstReserveBreachAt", kst(r.getFirstReserveBreachAt()));
		payload.put("cashGapRecoveryAt", kst(r.getCashGapRecoveryAt()));
		payload.put("reserveRecoveryAt", kst(r.getReserveRecoveryAt()));
		payload.put("sourceSyncedAt", null);
		payload.put("engineVersion", computed.get().monthly().engineVersion());
		payload.put("twinVersion", context.basis().twinVersion());
		payload.put("scenarioVersion", context.basis().scenarioVersion());
		payload.put("previousAnalysis", false);
		// 다시 계산한 결과다. 날짜는 그 Twin 의 잔액 기준일이다 (FR-AI-014).
		payload.put("recomputed", true);
		payload.put("analyzedAt", computed.get().basisDate());
		payload.put("cardTitle", version.get().cardTitle());
		// 저장 경로의 MONTHLY/SCENARIO 행과 같은 값·같은 기간 경계다 (SimulationJobWorker.appendMonthlyRows).
		List<Map<String, Object>> months = new ArrayList<>();
		for (MonthlyProjection.Month m : computed.get().monthly().months()) {
			Map<String, Object> month = new LinkedHashMap<>();
			month.put("periodStart", m.month().atDay(1).atStartOfDay(KST).toOffsetDateTime());
			month.put("periodEnd", m.month().plusMonths(1).atDay(1).atStartOfDay(KST).toOffsetDateTime());
			month.put("cashIn", m.cashIn().won());
			month.put("cashOut", m.cashOut().won());
			month.put("closingBalance", m.endingBalance().won());
			months.add(month);
		}
		payload.put("monthlyTimeline", months);
		return Optional.of(payload);
	}

	private static OffsetDateTime kst(Instant instant) {
		return instant == null ? null : instant.atZone(KST).toOffsetDateTime();
	}

	private record PlanVersion(long scenarioVersionId, Long reserve, String cardTitle) {
	}

	private Optional<ResultRow> find(String sql, AiRequestContext context) {
		return jdbcClient.sql(sql)
				.param("scenarioId", context.scenarioId())
				.param("businessId", context.businessId())
				.param("storeId", context.storeId())
				.param("scenarioVersion", context.basis().scenarioVersion())
				.param("twinVersion", context.basis().twinVersion())
				.query((rs, rowNum) -> new ResultRow(
						rs.getLong("simulation_run_id"),
						rs.getString("result_public_id"),
						rs.getString("risk_verdict"),
						rs.getLong("minimum_balance"),
						offsetDateTime(rs, "minimum_balance_at"),
						rs.getLong("maximum_shortfall"),
						rs.getLong("safety_margin"),
						rs.getLong("ending_balance"),
						offsetDateTime(rs, "first_cash_gap_at"),
						offsetDateTime(rs, "first_reserve_breach_at"),
						offsetDateTime(rs, "cash_gap_recovery_at"),
						offsetDateTime(rs, "reserve_recovery_at"),
						offsetDateTime(rs, "source_synced_at"),
						rs.getString("engine_version"),
						rs.getLong("twin_version_no"),
						rs.getLong("scenario_version_no"),
						offsetDateTime(rs, "analyzed_at"),
						rs.getString("card_title")))
				.optional();
	}

	private List<Map<String, Object>> timeline(long runId) {
		List<Map<String, Object>> months = new ArrayList<>();
		jdbcClient.sql(TIMELINE_SQL)
				.param("runId", runId)
				.query((rs, rowNum) -> {
					Map<String, Object> month = new LinkedHashMap<>();
					month.put("periodStart", offsetDateTime(rs, "period_start"));
					month.put("periodEnd", offsetDateTime(rs, "period_end"));
					month.put("cashIn", rs.getLong("cash_in"));
					month.put("cashOut", rs.getLong("cash_out"));
					month.put("closingBalance", rs.getLong("closing_balance"));
					return month;
				})
				.list()
				.forEach(months::add);
		return months;
	}

	private static OffsetDateTime offsetDateTime(java.sql.ResultSet rs, String column)
			throws java.sql.SQLException {
		return rs.getObject(column, OffsetDateTime.class);
	}

	/** 조회 결과 한 행. payload 로 옮기기 전 중간 표현이다. */
	private record ResultRow(
			long simulationRunId,
			String resultPublicId,
			String riskVerdict,
			long minimumBalance,
			/**
			 * 최저 잔액을 찍는 시점 ({@code S15P21A308-454}).
			 *
			 * <p>DB 에 있는데 조회하지 않고 있었다. 그래서 "잔액이 언제 가장 낮아?" 에
			 * 답할 근거가 없었고, 모델이 다른 시점을 끌어다 쓰면 교차검증이 폐기했다.
			 */
			OffsetDateTime minimumBalanceAt,
			long maximumShortfall,
			long safetyMargin,
			long endingBalance,
			OffsetDateTime firstCashGapAt,
			OffsetDateTime firstReserveBreachAt,
			OffsetDateTime cashGapRecoveryAt,
			OffsetDateTime reserveRecoveryAt,
			OffsetDateTime sourceSyncedAt,
			String engineVersion,
			/** 공개 버전 번호. {@code simulation_run} 의 내부 PK 가 아니다 (S15P21A308-421). */
			long twinVersionNo,
			long scenarioVersionNo,
			/** 결과가 만들어진 시각. 이전 분석 기준을 밝힐 때 쓴다. */
			OffsetDateTime analyzedAt,
			/** 결과 계획 버전의 첫 카드 제목. 없으면 {@code null}. */
			String cardTitle) {
	}
}
