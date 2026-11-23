package com.ssafy.apseogage.simulation.backtest.application;

import com.ssafy.apseogage.simulation.backtest.application.BacktestExecutor.MethodOutcome;
import com.ssafy.apseogage.simulation.backtest.application.BacktestExecutor.Result;
import com.ssafy.apseogage.simulation.backtest.domain.BenchmarkCalculator;
import com.ssafy.apseogage.simulation.backtest.domain.ForecastRule;
import com.ssafy.apseogage.simulation.backtest.domain.MetricsCalculator.ErrorMetric;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@link BacktestExecutor.Result}를 BT-02 계약(docs/api-spec/endpoints/bt.md)이 이미 정한 모양의
 * JSON 으로 평탄화한다 — {@code backtest_run.metrics_by_horizon}·{@code benchmarks}·
 * {@code versions}·{@code limitations}·{@code wape_unavailable_reasons}에 그대로 저장하고,
 * BT-02 조회는 이 값을 다시 계산하지 않고 그대로 돌려준다({@code JdbcOptimizationRunRepository}의
 * {@code goalEvaluation} 패턴과 같다).
 *
 * <p>매출·비용(revenue/cost)은 어디에서도 값을 만들지 않는다 — 항상 {@code null} +
 * {@link #REVENUE_UNAVAILABLE}/{@link #COST_UNAVAILABLE} 사유다. 예측값은 예측 생산자가 없어서
 * (OQ-031·OQ-036), 실제값은 매출·비용 분류 축 자체가 없고 집계 방식도 정해지지 않아서(OQ-053) —
 * 두 사유는 서로 다르다(§제외범위).
 */
public final class BacktestResponseAssembler {

	// code 값은 계약(bt.md)·테스트가 참조하는 필드라 그대로 둔다 — message 만 정정한다
	// (실제값이 예측과 다른 사유로 비는데도 예측 부재 코드 하나로 뭉쳐 있는 것은 별도 결정 사항이다,
	// OQ-053 참조).
	private static final Map<String, Object> REVENUE_UNAVAILABLE = reasonOf(
			"REVENUE_FORECAST_UNAVAILABLE",
			"매출 예측 생산자가 없고(OQ-031) 실제값 집계 방식도 정해지지 않았습니다(OQ-053).");
	private static final Map<String, Object> COST_UNAVAILABLE = reasonOf(
			"COST_FORECAST_UNAVAILABLE",
			"비용 예측 생산자가 없고(OQ-036) 실제값 집계 방식도 정해지지 않았습니다(OQ-053).");

	private BacktestResponseAssembler() {
	}

	/**
	 * {@code wapeUnavailableReasons.revenue} — 호출자(worker)가 이 문자열을 다시 적지 않게 한다.
	 * 리터럴이 두 곳에 복사되면 한쪽만 고쳐 드리프트가 난다(2026-09-16 3라운드 리뷰에서 실제로 그랬다).
	 */
	public static Map<String, Object> revenueUnavailableReason() {
		return REVENUE_UNAVAILABLE;
	}

	/** {@code wapeUnavailableReasons.cost} — 위와 같은 이유로 재사용한다. */
	public static Map<String, Object> costUnavailableReason() {
		return COST_UNAVAILABLE;
	}

	/** {@code evaluationMethod} JSONB. */
	public static Map<String, Object> evaluationMethod(YearMonth evaluationBaseMonth, LocalDate futureLeakageCutoff) {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("type", "HOLDOUT");
		json.put("trainMonths", 9);
		json.put("testMonths", 3);
		json.put("evaluationBaseMonth", evaluationBaseMonth.toString());
		json.put("futureLeakageCutoff", futureLeakageCutoff.toString());
		return json;
	}

	/**
	 * {@code versions} JSONB — bt.md 가 요구하는 6개 버전 문자열.
	 *
	 * @param computationVersion 이 실행을 실제로 계산한 것의 버전. {@code SimulationEngine} 을
	 *     거치지 않으므로(§핵심설계 5) 호출자는 {@code BacktestExecutor.VERSION} 을 넘긴다 —
	 *     계약상 필드명은 {@code simulationEngineVersion} 이지만 "이 실행을 계산한 로직의 버전"을
	 *     담는다는 목적은 바뀌지 않는다(FR-BT-007).
	 */
	public static Map<String, Object> versions(String seedVersion, String computationVersion) {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("dataVersion", seedVersion);
		json.put("inputSchemaVersion", "1");
		// featureVersion·modelVersion·assumptionVersion — Feature/모델/가정 계층은 이 배선에
		// 실제로 없다(§구현범위 3 이 만드는 것은 규칙 하나뿐이다). 지어내지 않고 규칙 이름을 그대로 적는다.
		json.put("featureVersion", ForecastRule.VERSION);
		json.put("modelVersion", ForecastRule.VERSION);
		json.put("simulationEngineVersion", computationVersion);
		json.put("forecastRuleVersion", ForecastRule.VERSION);
		json.put("benchmarkVersion", BenchmarkCalculator.VERSION);
		json.put("assumptionVersion", ForecastRule.VERSION);
		return json;
	}

	/**
	 * {@code limitations} JSONB — FR-BT-008·BR-023, 고정 정확도를 과장하지 않는다.
	 *
	 * <p>이번 결과의 가장 큰 한계(매출·비용 지표 전부 미제공, Twin 미사용)를 여기서도 명시한다
	 * (FR-TWIN-008 "부족 항목·근사 가정·검증 한계를 표시해야 한다" — {@code wapeUnavailableReason}
	 * 필드만으로는 이 표시 의무를 채우지 못한다. {@code monthly[].actualRevenue} 등에는 사유 필드
	 * 자체가 없어 `null` 만 나가기 때문이다).
	 */
	public static List<Map<String, Object>> limitations() {
		return List.of(
				reasonOf("SEED_DATASET", "비식별 합성 Seed 결과이며 실제 점포 성능이 아닙니다."),
				reasonOf("THREE_MONTH_HOLDOUT", "3개월 검증으로 12개월 전망 정확도를 입증하지 않습니다."),
				reasonOf("REVENUE_COST_METRICS_UNAVAILABLE",
						"매출·비용 지표는 예측 생산자 부재(OQ-031·OQ-036)와 실적 집계 방식 미정(OQ-053)으로 제공되지 않습니다."),
				reasonOf("TWIN_NOT_USED",
						"이 실행은 SEED Fixture 만 사용했습니다 — 접수 시 고정한 twinVersion 은 재현용 기록값이며 계산에 반영되지 않았습니다."));
	}

	/** {@code metrics_by_horizon} JSONB — 전체(overall) + 예측 거리 1·2·3개월. */
	public static Map<String, Object> metricsByHorizon(Result result) {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("overall", metricsOf(result.forecast().netCashFlowOverall(), result.forecast().balanceOverall()));
		List<Map<String, Object>> byHorizon = new ArrayList<>(3);
		for (int i = 0; i < result.forecast().netCashFlowByHorizon().size(); i++) {
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("horizonMonths", i + 1);
			row.put("sampleCount", 1);
			row.put("metrics", metricsOf(result.forecast().netCashFlowByHorizon().get(i), null));
			byHorizon.add(row);
		}
		json.put("byHorizon", byHorizon);
		return json;
	}

	/** {@code benchmarks} JSONB — PRIMARY·SECONDARY 각각의 method 와 전체(overall) 지표. */
	public static List<Map<String, Object>> benchmarks(Result result) {
		return List.of(
				benchmarkOf("PRIMARY", "RECENT_3_MONTH_SAME_WEEKDAY_AVERAGE", result.primaryBenchmark()),
				benchmarkOf("SECONDARY", "PREVIOUS_MONTH_SAME_DAY", result.secondaryBenchmark()));
	}

	private static Map<String, Object> benchmarkOf(String role, String method, MethodOutcome outcome) {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("role", role);
		json.put("method", method);
		json.put("metrics", metricsOf(outcome.netCashFlowOverall(), outcome.balanceOverall()));
		return json;
	}

	/** {@code metrics.{revenue,cost,netCashFlow,endingBalance}} 네 키 — revenue/cost 는 항상 null. */
	private static Map<String, Object> metricsOf(ErrorMetric netCashFlow, ErrorMetric balance) {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("revenue", metricEntry(null, REVENUE_UNAVAILABLE));
		json.put("cost", metricEntry(null, COST_UNAVAILABLE));
		json.put("netCashFlow", metricEntry(netCashFlow, null));
		if (balance != null) {
			Map<String, Object> endingBalance = new LinkedHashMap<>();
			endingBalance.put("mae", balance.mae());
			json.put("endingBalance", endingBalance);
		}
		return json;
	}

	private static Map<String, Object> metricEntry(ErrorMetric metric, Map<String, Object> unavailableReason) {
		Map<String, Object> entry = new LinkedHashMap<>();
		if (metric == null) {
			entry.put("mae", null);
			entry.put("wape", null);
			entry.put("wapeUnavailableReason", unavailableReason);
			return entry;
		}
		entry.put("mae", metric.mae());
		entry.put("wape", metric.wape());
		entry.put("wapeUnavailableReason", metric.wapeUnavailableReason() == null ? null
				: reasonOf(metric.wapeUnavailableReason().code(), metric.wapeUnavailableReason().message()));
		return entry;
	}

	private static Map<String, Object> reasonOf(String code, String message) {
		Map<String, Object> reason = new LinkedHashMap<>();
		reason.put("code", code);
		reason.put("message", message);
		return reason;
	}
}
