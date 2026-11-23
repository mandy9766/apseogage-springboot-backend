package com.ssafy.apseogage.simulation.engine.domain;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 월별 유보 목표 평가 (BE-024, Spec 2026-09-11-dashboard-goal-metrics, prototype-v6.md §3;
 * BE-047, Spec 2026-09-21-keep-reserve-net-cashflow-goal §3-1 — V7 순현금 유보).
 *
 * <p><b>비교 대상이 정책 버전에 따라 갈린다.</b> V6({@code targetMetric=MONTH_END_CASH_BALANCE})은
 * {@code monthly[].endingBalance}(월말 누적 잔액)를, V7({@code targetMetric=MONTH_NET_CASHFLOW})은
 * {@code monthly[].netCashflow}(그 달 순현금흐름)를 목표선과 비교한다 — {@code targetMetric} 필드가
 * 어느 쪽인지 그대로 담고 있다.
 *
 * <p>{@code minimumGoalMargin}은 {@code min(비교대상 - targetBalance)}를 이 클래스가 직접
 * 계산한다. V6에서는 {@link MonthlyRisk#minimumGoalMargin()}과 값이 같다({@code endingBalance}
 * 기준으로 같은 식이라서다) — 다만 <b>인용하지 않고 여기서 다시 계산한다.</b> V7의 비교 대상
 * (순현금흐름)은 {@link SimulationEngine}의 위험 계산({@code MonthlyRisk}, Cash Gap 판정용,
 * 항상 {@code endingBalance} 기준)과 축이 달라 그대로 인용할 수 없기 때문이다 — 엔진 코어
 * ({@code SimulationEngine}·{@code MonthlyProjectionInput})는 이 변경으로 건드리지 않는다
 * (CLAUDE.md §8, 골든 회귀 안전).
 *
 * <p>{@code totalRevenue}·{@code totalOperatingResult}는 이 Spec의 생산 범위 밖이다(OQ-036) —
 * 항상 {@code null}이고 0으로 가장하지 않는다. {@code hardConstraintsSatisfied}는 BE-034부터
 * {@link MonthlyRisk#firstCashGapMonth()}로 채운다 — Hard Constraint는 <b>버전과 무관하게</b>
 * 월말 잔액 &lt; 0원(Cash Gap) 하나이며(OQ-042 2안, BR-005·BR-046, FR-SCN-028), 유보 목표 미달은
 * 이 값에 포함하지 않는다(아래 {@code shortfallMonthCount}가 그 몫이다).
 *
 * @param monthly 기준월 포함 12개(목표를 평가할 수 없으면 빈 리스트)
 * @param shortfallMonthCount {@code shortfall > 0}인 월 수
 * @param totalShortfall 월별 {@code shortfall} 합계. 대출 필요액·최대 부족액이 아니다
 * @param minimumGoalMargin {@code min(비교대상 - targetBalance)}. 평가 불가면 {@code null}
 * @param totalRevenue 12개월 계획 매출 합계. 생산자가 없어 항상 {@code null} (OQ-036)
 * @param totalOperatingResult 모델 포함 운영손익 합계. 생산자가 없어 항상 {@code null} (OQ-036)
 * @param hardConstraintsSatisfied Cash Gap(월말 잔액 &lt; 0원) 미발생 여부. {@code status=NOT_EVALUABLE}면
 *     {@code null} (BE-034, FR-SIM-005·BR-005)
 * @param status MET / TARGET_SHORTFALL / INFEASIBLE / NOT_EVALUABLE
 * @param riskResolution DAILY / MONTHLY / MIXED. 이 계산 경로는 항상 {@code MONTHLY}
 * @param limitations 평가 한계 목록
 * @param targetMetric 이 평가가 비교한 대상. {@code MONTH_END_CASH_BALANCE}(V6) 또는
 *     {@code MONTH_NET_CASHFLOW}(V7). {@code status=NOT_EVALUABLE}면 {@code null}
 */
public record GoalEvaluation(
		List<MonthlyGoal> monthly,
		int shortfallMonthCount,
		Money totalShortfall,
		Money minimumGoalMargin,
		Long totalRevenue,
		Long totalOperatingResult,
		Boolean hardConstraintsSatisfied,
		Status status,
		String riskResolution,
		List<String> limitations,
		String targetMetric) {

	public GoalEvaluation {
		Objects.requireNonNull(monthly, "monthly");
		Objects.requireNonNull(totalShortfall, "totalShortfall");
		Objects.requireNonNull(status, "status");
		Objects.requireNonNull(riskResolution, "riskResolution");
		Objects.requireNonNull(limitations, "limitations");
		if (shortfallMonthCount < 0) {
			throw new IllegalArgumentException("shortfallMonthCount 는 음수일 수 없다: " + shortfallMonthCount);
		}
		monthly = List.copyOf(monthly);
		limitations = List.copyOf(limitations);

		if (status != Status.NOT_EVALUABLE) {
			boolean netCashflowBasis = OperatingPolicy.TARGET_METRIC_MONTH_NET_CASHFLOW.equals(targetMetric);
			Money recomputed = null;
			for (MonthlyGoal row : monthly) {
				Money basisValue = netCashflowBasis ? row.netCashflow() : row.endingBalance();
				Money margin = basisValue.minus(row.targetBalance());
				if (recomputed == null || margin.isLessThan(recomputed)) {
					recomputed = margin;
				}
			}
			if (!Objects.equals(recomputed, minimumGoalMargin)) {
				throw new IllegalArgumentException(
						"minimumGoalMargin 이 monthly[] 재계산 값과 다르다: 인용=" + minimumGoalMargin
								+ ", 재계산=" + recomputed);
			}
		}
	}

	/**
	 * {@link MonthlyProjection} + {@link MonthlyGoals} + {@link MonthlyRisk}로 평가한다.
	 *
	 * @param policy 운영 유형 정책. {@code null}(BASELINE)이면 {@code null}을 반환한다
	 * @param goals 월별 유보 목표. 필요한 분모가 없어 {@code null}이면 {@code NOT_EVALUABLE}
	 * @return {@code policy}가 {@code null}이면 {@code null}
	 */
	public static GoalEvaluation evaluate(
			OperatingPolicy policy, MonthlyGoals goals, MonthlyProjection projection, MonthlyRisk risk) {
		Objects.requireNonNull(projection, "projection");
		Objects.requireNonNull(risk, "risk");

		if (policy == null) {
			return null;
		}
		if (goals == null) {
			String reason = policy.isNetCashflowGoal()
					? "baselineNetCashflow 12칸이 없어 목표를 평가할 수 없습니다."
					: "baselineRevenue 12칸이 없어 목표를 평가할 수 없습니다 (OQ-031).";
			return new GoalEvaluation(List.of(), 0, Money.ZERO, null, null, null, null,
					Status.NOT_EVALUABLE, "MONTHLY", List.of(reason), null);
		}

		List<MonthlyProjection.Month> months = projection.months();
		List<Money> targets = goals.targetBalance();
		if (months.size() != targets.size()) {
			throw new IllegalArgumentException(
					"months 와 targetBalance 의 칸 수가 다르다: " + months.size() + " vs " + targets.size());
		}
		List<Money> baselineRevenue = goals.baselineRevenue();
		List<Money> baselineNetCashflow = goals.baselineNetCashflow();
		boolean netCashflowBasis = policy.isNetCashflowGoal();

		List<MonthlyGoal> monthly = new ArrayList<>(months.size());
		int shortfallCount = 0;
		Money totalShortfall = Money.ZERO;
		Money minimumMargin = null;
		for (int i = 0; i < months.size(); i++) {
			MonthlyProjection.Month month = months.get(i);
			Money target = targets.get(i);
			Money netCashflow = month.netCashFlow();
			// V6 은 월말 누적 잔액, V7 은 그 달 순현금흐름과 비교한다 — 클래스 문서 참조.
			Money basisValue = netCashflowBasis ? netCashflow : month.endingBalance();
			Money rawShortfall = target.minus(basisValue);
			Money shortfall = rawShortfall.isNegative() ? Money.ZERO : rawShortfall;
			if (shortfall.won() > 0) {
				shortfallCount++;
			}
			totalShortfall = totalShortfall.plus(shortfall);
			Money margin = basisValue.minus(target);
			if (minimumMargin == null || margin.isLessThan(minimumMargin)) {
				minimumMargin = margin;
			}
			Money revenue = baselineRevenue == null ? null : baselineRevenue.get(i);
			Money netCf = baselineNetCashflow == null ? null : baselineNetCashflow.get(i);
			monthly.add(new MonthlyGoal(month.month(), revenue, netCf, goals.storeReserveWish(), target,
					month.endingBalance(), netCashflow, shortfall));
		}

		Status status = shortfallCount > 0 ? Status.TARGET_SHORTFALL : Status.MET;
		Boolean hardConstraintsSatisfied = risk.firstCashGapMonth() == null;
		return new GoalEvaluation(monthly, shortfallCount, totalShortfall, minimumMargin,
				null, null, hardConstraintsSatisfied, status, "MONTHLY", List.of(), policy.targetMetric());
	}

	/** MET / TARGET_SHORTFALL / INFEASIBLE / NOT_EVALUABLE (prototype-v6.md §3). */
	public enum Status {
		MET,
		TARGET_SHORTFALL,
		INFEASIBLE,
		NOT_EVALUABLE
	}

	/**
	 * 한 달 유보 목표 평가 행.
	 *
	 * @param month 예측 월
	 * @param baselineRevenue V6 목표선 분모. 없으면 {@code null}. V7에서는 표시용으로만 남는다
	 * @param baselineNetCashflow V7 목표선 분모(음수 가능). 없으면 {@code null}
	 * @param storeReserveWish 해당 실행에서 확인한 사업장 희망 잔액
	 * @param targetBalance 유보 목표. V6: {@code max(storeReserveWish, baselineRevenue × ratio)}.
	 *     V7: {@code baselineNetCashflow >= 0 ? baselineNetCashflow × ratio : baselineNetCashflow}.
	 *     MAX_REVENUE 는 V6 {@code storeReserveWish}, V7 {@code 0}
	 * @param endingBalance 계획 월말 현금 잔액
	 * @param netCashflow 계획 반영 후 그 달 순현금흐름. V7의 미달 판정 대상
	 * @param shortfall V6: {@code max(0, targetBalance - endingBalance)}. V7:
	 *     {@code max(0, targetBalance - netCashflow)}
	 */
	public record MonthlyGoal(
			YearMonth month,
			Money baselineRevenue,
			Money baselineNetCashflow,
			Money storeReserveWish,
			Money targetBalance,
			Money endingBalance,
			Money netCashflow,
			Money shortfall) {

		public MonthlyGoal {
			Objects.requireNonNull(month, "month");
			Objects.requireNonNull(storeReserveWish, "storeReserveWish");
			Objects.requireNonNull(targetBalance, "targetBalance");
			Objects.requireNonNull(endingBalance, "endingBalance");
			Objects.requireNonNull(netCashflow, "netCashflow");
			Objects.requireNonNull(shortfall, "shortfall");
		}
	}
}
