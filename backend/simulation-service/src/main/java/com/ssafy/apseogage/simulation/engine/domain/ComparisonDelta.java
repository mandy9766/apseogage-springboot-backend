package com.ssafy.apseogage.simulation.engine.domain;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 기본 예상(BASELINE)과 계획(SCENARIO) 두 {@link MonthlyProjection}의 월별 차이 (BE-025,
 * Spec 2026-09-11-baseline-plan-comparison §핵심 설계 2).
 *
 * <p>순현금흐름 차이를 정본으로 둔다. {@code endingBalance} 차이는 누적값이라 한 달의 결정이
 * 그 뒤 여러 달의 차이 칸을 함께 물들인다 — 그래서 <b>연간 합계는 반드시 {@code netCashFlow}
 * 차이 12개의 합</b>으로 만든다. {@code endingBalance} 차이의 합을 쓰면 같은 지출을 여러 번
 * 세게 된다.
 */
public record ComparisonDelta(
		String engineVersion,
		long storeId,
		long twinVersion,
		YearMonth baseMonth,
		List<MonthDelta> months,
		Money annualNetCashFlowDelta) {

	public ComparisonDelta {
		Objects.requireNonNull(engineVersion, "engineVersion");
		Objects.requireNonNull(baseMonth, "baseMonth");
		Objects.requireNonNull(months, "months");
		Objects.requireNonNull(annualNetCashFlowDelta, "annualNetCashFlowDelta");
		months = List.copyOf(months);
	}

	/**
	 * 한 달의 {@code plan - baseline} 차이. {@code cashIn}·{@code cashOut}·{@code endingBalance}는
	 * {@code netCashFlow}와 다른 필드로 둔다(NFR-035) — 화면에서 섞이지 않게 하기 위해서다.
	 */
	public record MonthDelta(
			YearMonth month, Money cashIn, Money cashOut, Money netCashFlow, Money endingBalance) {

		public MonthDelta {
			Objects.requireNonNull(month, "month");
			Objects.requireNonNull(cashIn, "cashIn");
			Objects.requireNonNull(cashOut, "cashOut");
			Objects.requireNonNull(netCashFlow, "netCashFlow");
			Objects.requireNonNull(endingBalance, "endingBalance");
		}
	}

	/**
	 * @throws IllegalStateException baseline·plan 의 {@code twinVersion}·{@code baseMonth}·
	 *     {@code engineVersion}이 다르다 — 같은 Snapshot에서 나온 두 계열이라면 있을 수 없는
	 *     상태다(§예외상황 3). 호출자가 {@code ENGINE_ERROR}(기존 {@code ENGINE_EXECUTION_FAILED})로 옮긴다
	 * @throws IllegalArgumentException 월별 차이 합산 중 금액 overflow(§예외상황 4) — 호출자가
	 *     {@code INVALID_JOB_INPUT}으로 옮긴다
	 */
	public static ComparisonDelta of(MonthlyProjection baseline, MonthlyProjection plan) {
		Objects.requireNonNull(baseline, "baseline");
		Objects.requireNonNull(plan, "plan");

		if (baseline.twinVersion() != plan.twinVersion()
				|| !baseline.baseMonth().equals(plan.baseMonth())
				|| !baseline.engineVersion().equals(plan.engineVersion())) {
			throw new IllegalStateException(
					"baseline·plan 의 twinVersion/baseMonth/engineVersion 이 다르다: baseline=("
							+ baseline.twinVersion() + ", " + baseline.baseMonth() + ", " + baseline.engineVersion()
							+ ") plan=(" + plan.twinVersion() + ", " + plan.baseMonth() + ", " + plan.engineVersion()
							+ ")");
		}

		List<MonthlyProjection.Month> baseMonths = baseline.months();
		List<MonthlyProjection.Month> planMonths = plan.months();
		if (baseMonths.size() != planMonths.size()) {
			throw new IllegalStateException("baseline·plan 의 월 수가 다르다: baseline="
					+ baseMonths.size() + " plan=" + planMonths.size());
		}

		try {
			List<MonthDelta> months = new ArrayList<>(baseMonths.size());
			Money annual = Money.ZERO;
			for (int i = 0; i < baseMonths.size(); i++) {
				MonthlyProjection.Month b = baseMonths.get(i);
				MonthlyProjection.Month p = planMonths.get(i);
				if (!b.month().equals(p.month())) {
					throw new IllegalStateException(
							"baseline·plan 의 " + i + "번째 월이 다르다: " + b.month() + " vs " + p.month());
				}
				Money netCashFlow = p.netCashFlow().minus(b.netCashFlow());
				months.add(new MonthDelta(b.month(), p.cashIn().minus(b.cashIn()),
						p.cashOut().minus(b.cashOut()), netCashFlow, p.endingBalance().minus(b.endingBalance())));
				annual = annual.plus(netCashFlow);
			}
			return new ComparisonDelta(
					baseline.engineVersion(), baseline.storeId(), baseline.twinVersion(),
					baseline.baseMonth(), months, annual);
		} catch (ArithmeticException overflow) {
			throw new IllegalArgumentException(
					"비교 차이 계산이 overflow 됐다: " + overflow.getMessage(), overflow);
		}
	}
}
