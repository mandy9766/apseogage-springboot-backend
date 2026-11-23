package com.ssafy.apseogage.simulation.optimization.domain;

import com.ssafy.apseogage.simulation.card.domain.CardEffectSnapshot;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.optimization.domain.CandidateEvaluator.ResolvedCard;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * {@code MAX_REVENUE} 순위(BR-040)가 필요로 하는 "12개월 계획 매출 합계·운영손익"을
 * 계산한다(BE-033 Spec §구현범위 1, OQ-036 최소 범위).
 *
 * <p>엔진({@code SimulationEngine})은 매출·운영비를 만들지 않는다(OQ-036) — 현금 유입·유출만
 * 안다. 이 클래스는 엔진을 부르지 않고, {@code baselineRevenue}·{@code baselineOperatingExpense}
 * (외부 입력, 프로덕션에서는 항상 {@code null})에 카드의 매출·지출 나비효과
 * ({@code SALES_RATE}·{@code COST_RATE}) 비율만 곱해 <b>매출·비용 축</b>을 별도로 만든다.
 * 현금 축({@code CardEffectExpander}가 만드는 {@code CashflowEntry})과는 완전히 분리된 계산이며
 * 서로 섞이지 않는다(BR-001 — POS 매출은 현금 유입이 아니다).
 *
 * <p><b>운영손익은 단순화다.</b> {@code plannedOperatingResult = plannedRevenue - plannedOperatingExpense}
 * 로만 계산한다 — 실제 손익계산(감가상각·이자 등 포함)과 다르다. 이 프로젝트 범위에서 두 유형
 * 순위를 사전식으로 비교할 수 있는 최소한의 값이다.
 *
 * <p>{@code baselineRevenue} 또는 {@code baselineOperatingExpense}가 없으면(둘 다 프로덕션
 * 기본값이다) {@link Result#resolved()}가 {@code false}다 — 0원으로 대체하지 않는다(BR-007과
 * 같은 원칙).
 */
public final class PlannedRevenueCalculator {

	private PlannedRevenueCalculator() {
	}

	/**
	 * @param month 캘린더 월
	 * @param revenue 그 달의 계획 매출(음수 불가, 0 이상으로 clamp)
	 * @param operatingExpense 그 달의 계획 운영비(음수 불가, 0 이상으로 clamp)
	 */
	public record MonthlyPlan(YearMonth month, Money revenue, Money operatingExpense) {

		public Money operatingResult() {
			return revenue.minus(operatingExpense);
		}
	}

	/**
	 * @param monthly 12개월 계획. {@code resolved=false}면 빈 리스트
	 * @param resolved {@code false}면 분모가 없어 계산하지 못했다는 뜻이다
	 */
	public record Result(List<MonthlyPlan> monthly, boolean resolved) {

		public Result {
			monthly = List.copyOf(monthly);
		}

		public Money totalRevenue() {
			return monthly.stream().map(MonthlyPlan::revenue).reduce(Money.ZERO, Money::plus);
		}

		public Money totalOperatingResult() {
			return monthly.stream().map(MonthlyPlan::operatingResult).reduce(Money.ZERO, Money::plus);
		}

		static Result unresolved() {
			return new Result(List.of(), false);
		}
	}

	/**
	 * @param cards 이 후보에 참여하는 모든 카드(잠금·직접 선택·자동 배치 전부)
	 * @param baseMonth 계획 12개월의 첫 달
	 * @param baselineRevenueByMonth 월별 기본 예상 매출. 없으면 {@code null}
	 * @param baselineOperatingExpenseByMonth 월별 기본 예상 운영비. 없으면 {@code null}
	 */
	public static Result compute(
			List<ResolvedCard> cards,
			YearMonth baseMonth,
			Map<YearMonth, Money> baselineRevenueByMonth,
			Map<YearMonth, Money> baselineOperatingExpenseByMonth) {
		Objects.requireNonNull(cards, "cards");
		Objects.requireNonNull(baseMonth, "baseMonth");
		if (baselineRevenueByMonth == null || baselineOperatingExpenseByMonth == null) {
			return Result.unresolved();
		}

		List<YearMonth> months = new ArrayList<>(12);
		for (int i = 0; i < 12; i++) {
			months.add(baseMonth.plusMonths(i));
		}

		Map<YearMonth, BigDecimal> revenueRate = zeroed(months);
		Map<YearMonth, BigDecimal> expenseRate = zeroed(months);

		for (ResolvedCard card : cards) {
			for (CardEffectSnapshot effect : card.effects()) {
				accumulateRate(effect, card.executionMonths(), months, revenueRate, expenseRate);
			}
		}

		List<MonthlyPlan> monthly = new ArrayList<>(12);
		for (YearMonth month : months) {
			Money baseRevenue = baselineRevenueByMonth.get(month);
			Money baseExpense = baselineOperatingExpenseByMonth.get(month);
			if (baseRevenue == null || baseExpense == null) {
				return Result.unresolved();
			}
			Money revenue = applyRate(baseRevenue, revenueRate.get(month));
			Money expense = applyRate(baseExpense, expenseRate.get(month));
			monthly.add(new MonthlyPlan(month, revenue, expense));
		}
		return new Result(monthly, true);
	}

	private static void accumulateRate(
			CardEffectSnapshot effect,
			List<YearMonth> executionMonths,
			List<YearMonth> horizon,
			Map<YearMonth, BigDecimal> revenueRate,
			Map<YearMonth, BigDecimal> expenseRate) {
		if (Boolean.FALSE.equals(effect.enabled())) {
			return;
		}
		if (!"RATE".equals(effect.unit()) || effect.rate() == null) {
			return;
		}
		Integer duration = effect.durationMonths();
		if (duration == null) {
			return;
		}
		boolean isSales = "SALES_RATE".equals(effect.effectType());
		boolean isCost = "COST_RATE".equals(effect.effectType())
				&& "BASELINE_OPERATING_EXPENSE".equals(effect.rateBasis());
		if (!isSales && !isCost) {
			return;
		}
		int offset = effect.startOffsetMonth() == null ? 0 : effect.startOffsetMonth();
		// 매출·비용의 INCREASE 는 그 값 자체가 늘어난다는 뜻이라 부호가 direction 과 무관하게
		// 동일하다(현금 부호를 만드는 CardEffectExpander.cashSign 과는 다른 계산이다 — 여기는
		// 현금이 아니라 매출·비용 "값"을 만든다).
		BigDecimal signedRate =
				"DECREASE".equals(effect.valueDirection()) ? effect.rate().negate() : effect.rate();

		List<YearMonth> anchors = CardEffectExpander.resolveAnchors(effect.periodAnchor(), executionMonths);
		for (YearMonth anchor : anchors) {
			YearMonth windowStart = anchor.plusMonths(offset);
			for (int i = 0; i < duration; i++) {
				YearMonth month = windowStart.plusMonths(i);
				if (!horizon.contains(month)) {
					continue; // 평가 기간(12개월) 밖은 계획 매출·비용에 반영하지 않는다
				}
				Map<YearMonth, BigDecimal> target = isSales ? revenueRate : expenseRate;
				target.merge(month, signedRate, BigDecimal::add);
			}
		}
	}

	private static Money applyRate(Money base, BigDecimal rate) {
		BigDecimal multiplier = BigDecimal.ONE.add(rate);
		long won = BigDecimal.valueOf(base.won())
				.multiply(multiplier)
				.setScale(0, RoundingMode.HALF_UP)
				.longValueExact();
		return Money.of(Math.max(0L, won)); // card-effect.md — 감소 효과가 최종값을 음수로 만들지 않는다
	}

	private static Map<YearMonth, BigDecimal> zeroed(List<YearMonth> months) {
		Map<YearMonth, BigDecimal> map = new HashMap<>();
		for (YearMonth month : months) {
			map.put(month, BigDecimal.ZERO);
		}
		return map;
	}
}
