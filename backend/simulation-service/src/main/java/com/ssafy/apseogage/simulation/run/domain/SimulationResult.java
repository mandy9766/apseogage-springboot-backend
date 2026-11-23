package com.ssafy.apseogage.simulation.run.domain;

import com.ssafy.apseogage.simulation.engine.domain.DailyLedger;
import com.ssafy.apseogage.simulation.engine.domain.DailyRisk;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyProjection;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyRisk;
import com.ssafy.apseogage.simulation.engine.domain.TwelveMonthSummary;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Engine 결과 한 벌의 영속 형태 — 일별·월별 두 해상도를 서로 다른 컬럼에 담는다
 * (FR-SIM-005~010, FR-SIM-009, BR-007, BR-008, FR-RES-014,
 * Spec 2026-09-10-simulation-result-persistence §핵심설계 1·4).
 *
 * <p>모든 금액은 원 단위 정수다 (NFR-001). Engine 값을 <b>그대로</b> 옮긴다 — 여기서 계산하지 않는다.
 *
 * <p>Cash Gap(BR-005) 과 최소 유지 잔액 위반(BR-006) 은 <b>다른 컬럼</b>이다. 화면은 둘을 다른 문구로 표시한다.
 * 일별·월별도 <b>다른 컬럼</b>이다 — {@code minimum_reserve_margin}(일별)과
 * {@code minimum_goal_margin}(월별)을 섞지 않는다 (§핵심설계 4).
 *
 * <p>{@code safety_margin} 은 DEPRECATED 다. 일별 {@code minimumReserveMargin} 값이 그대로 들어가고
 * {@code minimum_reserve_margin} 이 같은 값을 갖는다(전환 기간 불변식, V8).
 */
@Entity
@Table(name = "simulation_result")
public class SimulationResult {

	/** 전 구간 KST — 컬럼은 TIMESTAMPTZ, 기준일은 LocalDate 다. */
	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "simulation_result_id", nullable = false)
	private Long simulationResultId;

	@Column(name = "public_id", nullable = false, unique = true, length = 40)
	private String publicId;

	@Column(name = "simulation_run_id", nullable = false)
	private long simulationRunId;

	// ── 일별 축 (BE-021 DailyRisk) ──────────────────────────────

	@Column(name = "first_cash_gap_at")
	private Instant firstCashGapAt;

	@Column(name = "cash_gap_recovery_at")
	private Instant cashGapRecoveryAt;

	@Column(name = "first_reserve_breach_at")
	private Instant firstReserveBreachAt;

	@Column(name = "reserve_recovery_at")
	private Instant reserveRecoveryAt;

	@Column(name = "minimum_balance", nullable = false)
	private long minimumBalance;

	@Column(name = "minimum_balance_at")
	private Instant minimumBalanceAt;

	@Column(name = "maximum_shortfall", nullable = false)
	private long maximumShortfall;

	/** DEPRECATED — 일별 minimumReserveMargin. 신규 코드는 {@link #minimumReserveMargin}을 쓴다. */
	@Column(name = "safety_margin", nullable = false)
	private long safetyMargin;

	@Column(name = "minimum_reserve_margin")
	private Long minimumReserveMargin;

	@Column(name = "effective_reserve_amount", nullable = false)
	private long effectiveReserveAmount;

	@Column(name = "ending_balance", nullable = false)
	private long endingBalance;

	/** SAFE / RESERVE_BREACH / CASH_GAP — 화면 첫 문장의 근거. 30일 일별 축 기준이다. */
	@Column(name = "risk_verdict", nullable = false, length = 20)
	private String riskVerdict;

	// ── 월별 축 (BE-022 MonthlyRisk·CurrentMonthBasis) ──────────

	@Column(name = "first_cash_gap_month")
	private LocalDate firstCashGapMonth;

	@Column(name = "first_reserve_breach_month")
	private LocalDate firstReserveBreachMonth;

	@Column(name = "minimum_month_end_balance")
	private Long minimumMonthEndBalance;

	@Column(name = "minimum_month_end_balance_month")
	private LocalDate minimumMonthEndBalanceMonth;

	@Column(name = "maximum_month_end_shortfall")
	private Long maximumMonthEndShortfall;

	/** BR-007, FR-SIM-009. 월별 보유 목표가 없으면 {@code null} — 0원으로 채우지 않는다. */
	@Column(name = "minimum_goal_margin")
	private Long minimumGoalMargin;

	@Column(name = "cash_gap_recovery_month")
	private LocalDate cashGapRecoveryMonth;

	@Column(name = "reserve_recovery_month")
	private LocalDate reserveRecoveryMonth;

	@Column(name = "reserve_breach_month_count")
	private Integer reserveBreachMonthCount;

	/** {@code currentMonthBasis} 7키 원본. 조회·집계에 쓰지 않는다 (§핵심설계 6). */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "current_month_basis")
	private String currentMonthBasis;

	/** {@code dailyRisk.riskBasis} 그대로 저장 (SIM-02·SIM-03, V13 마이그레이션 COMMENT). Engine 값을 다시 계산하지 않는다. */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "daily_risk_basis")
	private String dailyRiskBasis;

	/** {@code monthlyRisk.riskBasis} 그대로 저장 (SIM-02, V13 마이그레이션 COMMENT). Engine 값을 다시 계산하지 않는다. */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "monthly_risk_basis")
	private String monthlyRiskBasis;

	/** {@code dataBasis.limitations} 그대로 저장 (SIM-02, V14 마이그레이션 COMMENT). {@code MonthlyProjection.limitations}를 다시 계산하지 않는다. */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "data_basis_limitations")
	private String dataBasisLimitations;

	@Column(name = "base_month", nullable = false)
	private LocalDate baseMonth;

	// ── 12개월 요약·목표 평가 (BE-024, Spec 2026-09-11-dashboard-goal-metrics) ──

	@Column(name = "three_month_net_cash_flow")
	private Long threeMonthNetCashFlow;

	@Column(name = "annual_net_cash_flow")
	private Long annualNetCashFlow;

	@Column(name = "average_monthly_net_cash_flow")
	private Long averageMonthlyNetCashFlow;

	@Column(name = "negative_net_cash_flow_month_count")
	private Integer negativeNetCashFlowMonthCount;

	/** {@code goalEvaluation} 객체 그대로 (prototype-v6.md §3). BASELINE(정책 없음)은 SQL {@code NULL}. */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "profile_evaluation")
	private String profileEvaluation;

	/** 유효 최소 유지 잔액의 출처. 현재는 SIM-01 요청값 하나뿐이라 항상 {@code PROFILE}이다 (§핵심설계 3 표 참조 전 상태). */
	@Column(name = "reserve_source", length = 20)
	private String reserveSource;

	/**
	 * 계산 당시 가정 Snapshot — {@code operatingPolicy} 하나만 담는다 (V2 마이그레이션 COMMENT,
	 * BE-024 리뷰 M-1). goalEvaluation 과 같은 트랜잭션으로 저장하며, 이후 정책이 바뀌어도 이 값은
	 * 바뀌지 않는다 — 현재 매장 설정으로 과거 결과를 재해석하지 않는다. BASELINE(정책 없음)은 SQL {@code NULL}.
	 */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "assumption_snapshot")
	private String assumptionSnapshot;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	// ── 기본 예상·계획 비교와 원인 기여도 (BE-025, Spec 2026-09-11-baseline-plan-comparison) ──

	/**
	 * {@code [{cardId, label, impactAmount, share}]}. {@code AI-06} {@code ResultExplanationReader}가
	 * 읽는 4키와 정확히 같은 이름이다 — 다른 이름으로 저장하면 이미 배포된 설명이 금액을 0으로 읽는다.
	 * 카드가 없거나 상한을 넘었으면 빈 배열이다(§예외상황 1·5).
	 */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "cause_contributions")
	private String causeContributions;

	/** 추가 금융비용·신규 부채·일정 지연·계획 변경량 (V1 마이그레이션 COMMENT). 카드 전개 전엔 네 값 다 0이다. */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "comparison_metrics")
	private String comparisonMetrics;

	/** 저장 당시 기본 예상과의 차이 요약 (FR-RES-002, FR-RES-017). */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "comparison_summary")
	private String comparisonSummary;

	protected SimulationResult() {
		// JPA
	}

	/**
	 * 일별·월별 Engine 결과를 옮긴다. 값을 다시 계산하지 않는다 — Engine 이 Single Source of Truth 다.
	 *
	 * @param daily {@code SimulationEngine.runDaily} 결과 (BE-021)
	 * @param monthly {@code SimulationEngine.runMonthly} 결과 (BE-022)
	 * @param summary {@code TwelveMonthSummary.of(monthly)} 결과 (BE-024)
	 * @param currentMonthBasisJson {@code monthly.currentMonthBasis()}를 7키 그대로 직렬화한 JSON.
	 *     엔티티는 ObjectMapper 를 몰라도 되게 호출자(Worker)가 만들어 넘긴다
	 * @param dailyRiskBasisJson {@code daily.risk().riskBasis()}를 그대로 직렬화한 JSON (SIM-02·SIM-03)
	 * @param monthlyRiskBasisJson {@code monthly.risk().riskBasis()}를 그대로 직렬화한 JSON (SIM-02)
	 * @param profileEvaluationJson {@code goalEvaluation} 객체를 직렬화한 JSON. BASELINE(정책 없음)이면
	 *     {@code null} — 빈 객체를 저장하지 않는다 (Spec §핵심설계 3, 예외상황 16)
	 * @param assumptionSnapshotJson 계산 당시 {@code operatingPolicy} 를 담은 JSON. BASELINE(정책 없음)이면
	 *     {@code null} (V2 마이그레이션 COMMENT, BE-024 리뷰 M-1)
	 * @param reserveSource 유효 최소 유지 잔액의 출처 (Spec §구현범위 7)
	 * @param causeContributionsJson {@code [{cardId,label,impactAmount,share}]} 직렬화. 카드가 없으면
	 *     빈 배열(BE-025, Spec 2026-09-11-baseline-plan-comparison §구현범위 3·6)
	 * @param comparisonMetricsJson 추가 금융비용·신규 부채·일정 지연·계획 변경량 직렬화(§구현범위 4)
	 * @param comparisonSummaryJson 기본 예상과의 차이 요약 직렬화(§구현범위 6)
	 * @param dataBasisLimitationsJson {@code monthly.limitations()}를 그대로 직렬화한 JSON 배열 (SIM-02 dataBasis.limitations)
	 */
	public static SimulationResult from(String publicId, long simulationRunId,
			DailyLedger daily, MonthlyProjection monthly, TwelveMonthSummary summary,
			String currentMonthBasisJson, String profileEvaluationJson, String assumptionSnapshotJson,
			String reserveSource, String causeContributionsJson, String comparisonMetricsJson,
			String comparisonSummaryJson, String dailyRiskBasisJson, String monthlyRiskBasisJson,
			String dataBasisLimitationsJson, Instant now) {

		SimulationResult r = new SimulationResult();
		r.publicId = publicId;
		r.simulationRunId = simulationRunId;

		DailyRisk d = daily.risk();
		r.minimumBalance = d.minimumBalance().won();
		r.minimumBalanceAt = startOfDay(d.minimumBalanceAt());
		r.maximumShortfall = d.maximumShortfall().won();
		r.effectiveReserveAmount = d.minimumReserveAmount().won();
		r.safetyMargin = d.minimumReserveMargin().won();
		r.minimumReserveMargin = d.minimumReserveMargin().won();
		r.firstCashGapAt = startOfDay(d.firstCashGapAt());
		r.cashGapRecoveryAt = startOfDay(d.cashGapRecoveryAt());
		r.firstReserveBreachAt = startOfDay(d.firstReserveBreachAt());
		r.reserveRecoveryAt = startOfDay(d.reserveRecoveryAt());

		// SIM-02 summary and saved history use the twelve-month ending balance.
		r.endingBalance = summary.endingBalance().won();
		r.riskVerdict = d.firstCashGapAt() != null ? "CASH_GAP"
				: d.firstReserveBreachAt() != null ? "RESERVE_BREACH" : "SAFE";

		MonthlyRisk m = monthly.risk();
		r.firstCashGapMonth = toDate(m.firstCashGapMonth());
		r.firstReserveBreachMonth = toDate(m.firstReserveBreachMonth());
		r.minimumMonthEndBalance = m.minimumMonthEndBalance().won();
		r.minimumMonthEndBalanceMonth = toDate(m.minimumMonthEndBalanceMonth());
		r.maximumMonthEndShortfall = m.maximumMonthEndShortfall().won();
		r.minimumGoalMargin = m.minimumGoalMargin() == null ? null : m.minimumGoalMargin().won();
		r.cashGapRecoveryMonth = toDate(m.cashGapRecoveryMonth());
		r.reserveRecoveryMonth = toDate(m.reserveRecoveryMonth());
		r.reserveBreachMonthCount = m.reserveBreachMonthCount();
		r.currentMonthBasis = currentMonthBasisJson;

		r.baseMonth = monthly.baseMonth().atDay(1);

		r.threeMonthNetCashFlow = summary.nextThreeMonthsNetCashFlow().won();
		r.annualNetCashFlow = summary.annualNetCashFlow().won();
		r.averageMonthlyNetCashFlow = summary.averageMonthlyNetCashFlow().won();
		r.negativeNetCashFlowMonthCount = summary.negativeNetCashFlowMonthCount();
		r.profileEvaluation = profileEvaluationJson;
		r.assumptionSnapshot = assumptionSnapshotJson;
		r.reserveSource = reserveSource;
		r.causeContributions = causeContributionsJson;
		r.comparisonMetrics = comparisonMetricsJson;
		r.comparisonSummary = comparisonSummaryJson;
		r.dailyRiskBasis = dailyRiskBasisJson;
		r.monthlyRiskBasis = monthlyRiskBasisJson;
		r.dataBasisLimitations = dataBasisLimitationsJson;

		r.createdAt = now;
		return r;
	}

	private static Instant startOfDay(LocalDate date) {
		return date == null ? null : date.atStartOfDay(KST).toInstant();
	}

	private static LocalDate toDate(YearMonth month) {
		return month == null ? null : month.atDay(1);
	}

	public Long getSimulationResultId() {
		return simulationResultId;
	}

	public String getPublicId() {
		return publicId;
	}

	public long getSimulationRunId() {
		return simulationRunId;
	}

	public long getMinimumBalance() {
		return minimumBalance;
	}

	public long getMaximumShortfall() {
		return maximumShortfall;
	}

	public long getSafetyMargin() {
		return safetyMargin;
	}

	public Long getMinimumReserveMargin() {
		return minimumReserveMargin;
	}

	public long getEndingBalance() {
		return endingBalance;
	}

	public String getRiskVerdict() {
		return riskVerdict;
	}

	public Instant getFirstCashGapAt() {
		return firstCashGapAt;
	}

	public Instant getMinimumBalanceAt() {
		return minimumBalanceAt;
	}

	public Instant getCashGapRecoveryAt() {
		return cashGapRecoveryAt;
	}

	public Instant getFirstReserveBreachAt() {
		return firstReserveBreachAt;
	}

	public Instant getReserveRecoveryAt() {
		return reserveRecoveryAt;
	}

	public LocalDate getFirstCashGapMonth() {
		return firstCashGapMonth;
	}

	public LocalDate getFirstReserveBreachMonth() {
		return firstReserveBreachMonth;
	}

	public Long getMinimumMonthEndBalance() {
		return minimumMonthEndBalance;
	}

	public LocalDate getMinimumMonthEndBalanceMonth() {
		return minimumMonthEndBalanceMonth;
	}

	public Long getMaximumMonthEndShortfall() {
		return maximumMonthEndShortfall;
	}

	public Long getMinimumGoalMargin() {
		return minimumGoalMargin;
	}

	public LocalDate getCashGapRecoveryMonth() {
		return cashGapRecoveryMonth;
	}

	public LocalDate getReserveRecoveryMonth() {
		return reserveRecoveryMonth;
	}

	public Integer getReserveBreachMonthCount() {
		return reserveBreachMonthCount;
	}

	public String getCurrentMonthBasis() {
		return currentMonthBasis;
	}

	public LocalDate getBaseMonth() {
		return baseMonth;
	}

	public Long getThreeMonthNetCashFlow() {
		return threeMonthNetCashFlow;
	}

	public Long getAnnualNetCashFlow() {
		return annualNetCashFlow;
	}

	public Long getAverageMonthlyNetCashFlow() {
		return averageMonthlyNetCashFlow;
	}

	public Integer getNegativeNetCashFlowMonthCount() {
		return negativeNetCashFlowMonthCount;
	}

	public String getProfileEvaluation() {
		return profileEvaluation;
	}

	public String getAssumptionSnapshot() {
		return assumptionSnapshot;
	}

	public String getReserveSource() {
		return reserveSource;
	}

	public String getCauseContributions() {
		return causeContributions;
	}

	public String getComparisonMetrics() {
		return comparisonMetrics;
	}

	public String getComparisonSummary() {
		return comparisonSummary;
	}

	public String getDailyRiskBasis() {
		return dailyRiskBasis;
	}

	public String getMonthlyRiskBasis() {
		return monthlyRiskBasis;
	}

	public String getDataBasisLimitations() {
		return dataBasisLimitations;
	}
}
