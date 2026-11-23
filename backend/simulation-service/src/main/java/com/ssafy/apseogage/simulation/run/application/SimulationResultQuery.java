package com.ssafy.apseogage.simulation.run.application;

import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardSnapshotRepository;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.optimization.domain.CandidateChangeSummary;
import com.ssafy.apseogage.simulation.optimization.infrastructure.JdbcOptimizationRunRepository;
import com.ssafy.apseogage.simulation.optimization.infrastructure.JdbcOptimizationRunRepository.SuggestionCandidate;
import com.ssafy.apseogage.simulation.run.domain.SimulationTimeline;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationResultDetailRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationResultDetailRepository.ResultRow;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationTimelineRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * SIM-02(결과 리포트)·SIM-03(일별 상세) 조회 — 저장된 Engine 값을 그대로 응답으로 옮긴다.
 * 여기서 다시 계산하지 않는다 (계약 §5, sim.md).
 *
 * <p>사업장 격리는 {@link SimulationResultDetailRepository} 의 JOIN 체인이 맡는다 (NFR-007).
 * 생산자가 없는 필드({@code historicalActualMonthly}·
 * {@code scenarioMonthly/baselineMonthly}의 {@code revenue}·{@code operatingExpense})는
 * 0 이나 임의값으로 채우지 않고 빈 배열·{@code null} 로 정직하게 둔다 (FR-TWIN-008, BR-001, OQ-036).
 * {@code improvementSuggestions}는 BE-035 가 {@link JdbcOptimizationRunRepository}에 저장한
 * 후보를 조회 시점에 다시 계산하지 않고 그대로 꺼낸다(FR-SIM-023).
 */
@Service
public class SimulationResultQuery {

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");
	private static final int IMPROVEMENT_SUGGESTION_LIMIT = 10;

	private final SimulationResultDetailRepository results;
	private final SimulationTimelineRepository timelines;
	private final JdbcOptimizationRunRepository optimizationRuns;
	private final JdbcCardSnapshotRepository cardSnapshots;
	private final ObjectMapper objectMapper;

	public SimulationResultQuery(SimulationResultDetailRepository results,
			SimulationTimelineRepository timelines, JdbcOptimizationRunRepository optimizationRuns,
			JdbcCardSnapshotRepository cardSnapshots, ObjectMapper objectMapper) {
		this.results = results;
		this.timelines = timelines;
		this.optimizationRuns = optimizationRuns;
		this.cardSnapshots = cardSnapshots;
		this.objectMapper = objectMapper;
	}

	/** SIM-02. 없거나 타 사업장이면 {@code RESULT_NOT_FOUND} (404). */
	@Transactional(readOnly = true)
	public Map<String, Object> report(long businessId, long storeId, String resultPublicId) {
		ResultRow row = results.find(businessId, storeId, resultPublicId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RESULT_NOT_FOUND));

		Map<String, Object> dailyRiskBasis = readJson(row.dailyRiskBasisJson());
		Map<String, Object> monthlyRiskBasis = readJson(row.monthlyRiskBasisJson());

		Map<String, Object> body = new LinkedHashMap<>();
		body.put("resultId", row.resultPublicId());
		body.put("scenarioId", row.scenarioPublicId());
		// BE-044(OQ-046 ①) — 결과 종류의 정식 이름은 resultKind 다. 옛 이름 runType 은 DB
		// simulation_run.run_type(BASELINE/SCENARIO/…)과 값 도메인이 달라 혼동을 일으켰다.
		// 이 자리에 담기는 값은 simulation_run.result_type(FINAL/REEVALUATED/…)이다.
		body.put("resultKind", row.runType());
		body.put("basis", basis(row, dailyRiskBasis));
		body.put("verdict", verdict(row.riskVerdict()));
		body.put("summary", summary(row));
		body.put("dailyRisk", dailyRisk(row, dailyRiskBasis));
		body.put("monthlyRisk", monthlyRisk(row, monthlyRiskBasis));
		body.put("currentMonthBasis", readJson(row.currentMonthBasisJson()));
		// Financial 소유, 생산자 없음 — 지어내지 않는다 (FR-TWIN-008).
		body.put("historicalActualMonthly", List.of());
		body.put("scenarioMonthly", monthlyTimeline(row.simulationRunId(), "SCENARIO"));
		body.put("baselineMonthly", monthlyTimeline(row.simulationRunId(), "BASELINE"));
		body.put("operatingPolicy", operatingPolicy(row.assumptionSnapshotJson()));
		// BASELINE(정책 없음)이면 저장 자체가 null이다 — 빈 객체로 바꾸지 않는다 (sim.md).
		body.put("goalEvaluation", row.profileEvaluationJson() == null
				? null : readJson(row.profileEvaluationJson()));
		body.put("comparisonMetrics", row.comparisonMetricsJson() == null
				? null : readJson(row.comparisonMetricsJson()));
		body.put("causeContributions", readJsonOrEmptyList(row.causeContributionsJson()));
		body.put("improvementSuggestions", improvementSuggestions(row));
		body.put("dataBasis", dataBasis(row));
		return body;
	}

	/** SIM-03. {@code from}/{@code to} 는 함께 없거나 함께 있어야 한다 — Controller 가 그 짝을 보장한다. */
	@Transactional(readOnly = true)
	public Map<String, Object> daily(long businessId, long storeId, String resultPublicId,
			LocalDate from, LocalDate to) {
		ResultRow row = results.find(businessId, storeId, resultPublicId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RESULT_NOT_FOUND));

		Map<String, Object> dailyRiskBasis = readJson(row.dailyRiskBasisJson());
		LocalDate baseDate = LocalDate.parse((String) dailyRiskBasis.get("from"));
		LocalDate rangeEnd = LocalDate.parse((String) dailyRiskBasis.get("to"));

		LocalDate effectiveFrom = from == null ? baseDate : from;
		LocalDate effectiveTo = to == null ? rangeEnd : to;
		if (effectiveFrom.isAfter(effectiveTo)
				|| effectiveFrom.isBefore(baseDate) || effectiveTo.isAfter(rangeEnd)) {
			throw new BusinessException(ErrorCode.INVALID_DATE_RANGE);
		}

		List<SimulationTimeline> dayRows = timelines
				.findByRunAndGranularity(row.simulationRunId(), "DAILY")
				.stream()
				.filter(t -> "SCENARIO".equals(t.getDataType()))
				.toList();

		List<Map<String, Object>> days = new ArrayList<>();
		for (SimulationTimeline t : dayRows) {
			LocalDate date = t.getPeriodStart().atZone(KST).toLocalDate();
			if (date.isBefore(effectiveFrom) || date.isAfter(effectiveTo)) {
				continue;
			}
			Map<String, Object> day = new LinkedHashMap<>();
			day.put("date", date.toString());
			day.put("startingBalance", t.getOpeningBalance());
			day.put("cashIn", t.getCashIn());
			day.put("cashOut", t.getCashOut());
			day.put("endingBalance", t.getClosingBalance());
			day.put("confidence", t.getConfidence());
			day.put("events", readJsonOrEmptyList(t.getEvents()));
			days.add(day);
		}

		Map<String, Object> body = new LinkedHashMap<>();
		body.put("resultId", row.resultPublicId());
		body.put("basis", basis(row, dailyRiskBasis));
		body.put("granularity", "DAILY");
		body.put("dailyRisk", dailyRisk(row, dailyRiskBasis));
		body.put("days", days);
		return body;
	}

	// ─────────────────────────────────────────────────────────

	private Map<String, Object> basis(ResultRow row, Map<String, Object> dailyRiskBasis) {
		Map<String, Object> basis = new LinkedHashMap<>();
		basis.put("baseDate", dailyRiskBasis.get("from"));
		basis.put("baseMonth", YearMonth.from(row.baseMonth()).toString());
		basis.put("twinVersion", row.twinVersionNo());
		basis.put("scenarioVersion", row.scenarioVersionNo());
		basis.put("engineVersion", row.engineVersion());
		return basis;
	}

	/**
	 * {@code risk_verdict}({@code SAFE}/{@code RESERVE_BREACH}/{@code CASH_GAP})를 화면 판정으로 옮긴다.
	 * 판정 자체는 이미 Engine 이 계산했다 — 여기서는 문구만 붙인다.
	 */
	private Map<String, Object> verdict(String riskVerdict) {
		String level;
		String reason;
		switch (riskVerdict) {
			case "CASH_GAP" -> {
				level = "CRITICAL";
				reason = "현금 부족(Cash Gap)이 발생합니다.";
			}
			case "RESERVE_BREACH" -> {
				level = "WARNING";
				reason = "최소 유지 잔액을 위반합니다.";
			}
			default -> {
				level = "SAFE";
				reason = "안전 범위 안입니다.";
			}
		}
		Map<String, Object> v = new LinkedHashMap<>();
		v.put("level", level);
		v.put("reason", reason);
		return v;
	}

	private Map<String, Object> summary(ResultRow row) {
		Map<String, Object> s = new LinkedHashMap<>();
		s.put("annualNetCashFlow", row.annualNetCashFlow());
		s.put("averageMonthlyNetCashFlow", row.averageMonthlyNetCashFlow());
		s.put("negativeNetCashFlowMonthCount", row.negativeNetCashFlowMonthCount());
		s.put("endingBalance", row.endingBalance());
		return s;
	}

	private Map<String, Object> dailyRisk(ResultRow row, Map<String, Object> riskBasis) {
		Map<String, Object> d = new LinkedHashMap<>();
		d.put("riskBasis", riskBasis);
		d.put("minimumReserveAmount", row.effectiveReserveAmount());
		d.put("firstCashGapAt", toDate(row.firstCashGapAt()));
		d.put("firstReserveBreachAt", toDate(row.firstReserveBreachAt()));
		d.put("minimumBalance", row.minimumBalance());
		d.put("minimumBalanceAt", toDate(row.minimumBalanceAt()));
		d.put("maximumShortfall", row.maximumShortfall());
		d.put("minimumReserveMargin", row.minimumReserveMargin());
		d.put("cashGapRecoveryAt", toDate(row.cashGapRecoveryAt()));
		d.put("reserveRecoveryAt", toDate(row.reserveRecoveryAt()));
		return d;
	}

	private Map<String, Object> monthlyRisk(ResultRow row, Map<String, Object> riskBasis) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("riskBasis", riskBasis);
		m.put("minimumMonthEndBalance", row.minimumMonthEndBalance());
		m.put("minimumMonthEndBalanceMonth", toMonth(row.minimumMonthEndBalanceMonth()));
		m.put("firstCashGapMonth", toMonth(row.firstCashGapMonth()));
		m.put("firstReserveBreachMonth", toMonth(row.firstReserveBreachMonth()));
		m.put("reserveBreachMonthCount", row.reserveBreachMonthCount());
		m.put("maximumMonthEndShortfall", row.maximumMonthEndShortfall());
		m.put("minimumGoalMargin", row.minimumGoalMargin());
		m.put("cashGapRecoveryMonth", toMonth(row.cashGapRecoveryMonth()));
		m.put("reserveRecoveryMonth", toMonth(row.reserveRecoveryMonth()));
		return m;
	}

	/**
	 * {@code scenarioMonthly}/{@code baselineMonthly} — {@code revenue}·{@code operatingExpense}는
	 * 엔진이 만들지 않는다 (OQ-036). 0으로 채우면 손익 항목이 있는 것처럼 보이므로 {@code null}로 둔다.
	 */
	private List<Map<String, Object>> monthlyTimeline(long simulationRunId, String dataType) {
		return timelines.findByRunAndGranularity(simulationRunId, "MONTHLY").stream()
				.filter(t -> dataType.equals(t.getDataType()))
				.map(t -> {
					Map<String, Object> month = new LinkedHashMap<>();
					month.put("month", YearMonth.from(t.getPeriodStart().atZone(KST).toLocalDate()).toString());
					month.put("cashIn", t.getCashIn());
					month.put("cashOut", t.getCashOut());
					month.put("netCashFlow", t.getNetCashFlow());
					month.put("endingBalance", t.getClosingBalance());
					month.put("revenue", null);
					month.put("operatingExpense", null);
					return month;
				})
				.toList();
	}

	/** {@code assumption_snapshot.operatingPolicy} — BASELINE(정책 없음)이면 전체가 {@code null}. */
	private Object operatingPolicy(String assumptionSnapshotJson) {
		if (assumptionSnapshotJson == null) {
			return null;
		}
		Map<String, Object> snapshot = readJson(assumptionSnapshotJson);
		return snapshot.get("operatingPolicy");
	}

	/**
	 * SIM-02 {@code improvementSuggestions}(BE-035 §구현범위 7). BASELINE(운영 정책 없음)이면
	 * 빈 배열이다 — 관점이 없으니 "같은 관점"을 정의할 수 없다. 대응하는 탐색이 없어도 빈 배열이다
	 * (추정하지 않는다). 조회 시점에 Engine 을 다시 돌리지 않는다.
	 */
	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> improvementSuggestions(ResultRow row) {
		Object operatingPolicy = operatingPolicy(row.assumptionSnapshotJson());
		if (operatingPolicy == null) {
			return List.of();
		}
		String perspective = (String) ((Map<String, Object>) operatingPolicy).get("profileType");
		List<SuggestionCandidate> candidates = optimizationRuns.findImprovementSuggestions(
				row.scenarioVersionId(), row.twinVersionId(), perspective, IMPROVEMENT_SUGGESTION_LIMIT);
		if (candidates.isEmpty()) {
			return List.of();
		}
		List<CardSnapshot> cards = cardSnapshots.findAll(row.scenarioVersionId());
		// 2026-09-28 — 추천을 적용하면 결과가 탐색보다 뒤 버전이다. 카드가 실행 월만 달라졌을 때만
		// 그 탐색의 후보를 쓴다. 금액·효과·허용 월이 바뀌었으면 옛 후보는 지금 계획의 대안이 아니다(BR-014).
		long searchVersionId = candidates.get(0).searchScenarioVersionId();
		if (searchVersionId != row.scenarioVersionId()
				&& !placementOnlyDiffers(cardSnapshots.findAll(searchVersionId), cards)) {
			return List.of();
		}
		Map<String, String> cardTitlesById = new LinkedHashMap<>();
		Map<String, String> appliedStartById = new LinkedHashMap<>();
		for (CardSnapshot card : cards) {
			cardTitlesById.put(card.cardId(), card.title());
			List<YearMonth> months = card.distinctExecutionMonths();
			if (!months.isEmpty()) {
				appliedStartById.put(card.cardId(), months.get(0).toString());
			}
		}

		List<Map<String, Object>> suggestions = new ArrayList<>();
		for (SuggestionCandidate c : candidates) {
			// 이 결과가 이미 쓰고 있는 배치다 — "다른 후보"가 아니다.
			if (!c.modifiedConditions().isEmpty()
					&& c.modifiedConditions().entrySet().stream()
							.allMatch(e -> e.getValue().equals(appliedStartById.get(e.getKey())))) {
				continue;
			}
			Map<String, Object> s = new LinkedHashMap<>();
			s.put("suggestionId", c.candidatePublicId());
			s.put("change", CandidateChangeSummary.of(c.modifiedConditions(), cardTitlesById));
			s.put("candidateResultId", c.resultPublicId());
			s.put("minimumBalance", c.minimumBalance());
			// 리뷰 M-1 — 두 항의 해상도를 맞춘다. c.minimumBalance() 는 후보의 월별 최저 잔액
			// (simulation_result.minimum_balance, saveCandidateSimulationResult 가 월별 값을
			// 넣는다)이고, row.minimumBalance() 는 일별 30일 축이라 그대로 빼면 안 된다(OQ-035
			// 재발). 기준 쪽도 월별 축(minimum_month_end_balance)을 써서 맞춘다.
			//
			// 리뷰 v2.0 M-1 — minimum_month_end_balance 는 V8 에서 NULL 허용으로 추가됐고
			// 백필되지 않았다(BE-039 Spec 이 같은 이유로 이 컬럼을 다룬 전례가 있다). V8 이전
			// 행이면 null 이므로 0 으로 위조하지 않고 그대로 null 을 싣는다(BR-007·BR-001).
			Long baselineMinimumMonthEnd = row.minimumMonthEndBalance();
			s.put("minimumBalanceDelta",
					baselineMinimumMonthEnd == null ? null : c.minimumBalance() - baselineMinimumMonthEnd);
			// AI-005 — 탐색 완료 시점에 저장한 문장을 그대로 싣는다 (S15P21A308-296, V21).
			//
			// OPT-02 plans[].tradeOff 와 **같은 후보의 같은 값**이다. 두 화면이 같은 제안을
			// 두고 하나는 설명하고 하나는 비워 두면 사용자는 다른 것으로 읽는다.
			//
			// 계약이 array 라 한 문장을 담아 보낸다. 없으면 null 이다 — 빈 배열로 채우면
			// "고려할 점이 없다"로 읽히는데, 사실은 "아직 만들지 않았다"다 (BR-007).
			//
			// 설명은 관점별 추천안(selected=true, 최대 2개)에만 붙는다. 여기 실리는 최대
			// 10개 중 나머지는 null 로 남는다 — 후보마다 LLM 을 부르면 탐색 한 번에 10회다.
			s.put("tradeoffs", c.tradeOff() == null ? null : List.of(c.tradeOff()));
			s.put("evidence", List.of(c.selectionReason()));
			s.put("limitations", List.of());
			s.put("rank", c.rankNo());
			// 후보 결과에 저장된 월말 잔액 그대로다 — 없으면 null (0원으로 채우지 않는다).
			s.put("monthlyEndingBalances", c.monthlyEndingBalances());
			suggestions.add(s);
		}
		return suggestions;
	}

	/**
	 * 두 버전의 카드가 배치(실행 월·고정)만 다른가. 배치 저장(CARD PATCH)은 {@code executionMonths}와
	 * {@code locked}만 바꾸고, 버전 복사는 카드·효과 ID와 생성 시각을 그대로 옮긴다
	 * ({@code JdbcCardSnapshotRepository.insert}).
	 */
	private static boolean placementOnlyDiffers(List<CardSnapshot> searched, List<CardSnapshot> current) {
		if (searched.size() != current.size()) {
			return false;
		}
		Map<String, CardSnapshot> byId = new LinkedHashMap<>();
		for (CardSnapshot card : searched) {
			byId.put(card.cardId(), card);
		}
		for (CardSnapshot now : current) {
			CardSnapshot then = byId.get(now.cardId());
			if (then == null
					// 켜짐/꺼짐은 도메인 판정으로 본다 (ArchitectureRulesTest — enabled 를 직접 읽지 않는다)
					|| then.eligibleForOptimization() != now.eligibleForOptimization()
					|| !Objects.equals(then.scheduleMode(), now.scheduleMode())
					|| !Objects.equals(then.runDurationMonths(), now.runDurationMonths())
					|| !allowedMonths(then).equals(allowedMonths(now))
					|| !then.effects().equals(now.effects())) {
				return false;
			}
		}
		return true;
	}

	private static List<YearMonth> allowedMonths(CardSnapshot card) {
		return card.allowedMonths().stream().map(CardSnapshot.AllowedMonth::month).distinct().sorted().toList();
	}

	/**
	 * 출처·수집 기간·신뢰 수준·한계. {@code actualRange}·{@code confidence}는 Financial 소유라
	 * 생산자가 없어 {@code null}로 둔다(FR-TWIN-008). {@code limitations}는
	 * {@code MonthlyProjection.limitations}를 그대로 저장한 값이다(V14 마이그레이션 COMMENT).
	 */
	private Map<String, Object> dataBasis(ResultRow row) {
		Map<String, Object> d = new LinkedHashMap<>();
		d.put("actualRange", null);
		d.put("confidence", null);
		d.put("limitations", readJsonOrEmptyList(row.dataBasisLimitationsJson()));
		return d;
	}

	private static String toDate(Instant instant) {
		return instant == null ? null : instant.atZone(KST).toLocalDate().toString();
	}

	private static String toMonth(LocalDate date) {
		return date == null ? null : YearMonth.from(date).toString();
	}

	@SuppressWarnings("unchecked")
	private Map<String, Object> readJson(String json) {
		if (json == null) {
			return new LinkedHashMap<>();
		}
		return objectMapper.readValue(json, Map.class);
	}

	@SuppressWarnings("unchecked")
	private List<Object> readJsonOrEmptyList(String json) {
		if (json == null) {
			return List.of();
		}
		return objectMapper.readValue(json, List.class);
	}
}
