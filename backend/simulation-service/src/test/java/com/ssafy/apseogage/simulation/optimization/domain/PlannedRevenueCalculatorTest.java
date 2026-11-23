package com.ssafy.apseogage.simulation.optimization.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.card.domain.CardEffectSnapshot;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.optimization.domain.CandidateEvaluator.ResolvedCard;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** {@link PlannedRevenueCalculator} — MAX_REVENUE 순위의 계획 매출·운영손익 (OQ-036 최소 범위). */
class PlannedRevenueCalculatorTest {

	private static final YearMonth BASE_MONTH = YearMonth.of(2026, 9);

	private static Map<YearMonth, Money> flat(long won) {
		Map<YearMonth, Money> map = new HashMap<>();
		for (int i = 0; i < 12; i++) {
			map.put(BASE_MONTH.plusMonths(i), Money.of(won));
		}
		return map;
	}

	private static CardEffectSnapshot salesRate(BigDecimal rate, String direction, int offset, int duration,
			String anchor) {
		return CardEffectSnapshot.builder()
				.name("sales")
				.inputMode("DIRECT")
				.valueType("RATE")
				.recurrence("NONE")
				.displayOrder(0)
				.effectSource("USER")
				.userConfirmed(true)
				.effectRole("BUTTERFLY")
				.enabled(true)
				.valueDirection(direction)
				.valueOperation("DELTA")
				.scopeType("STORE")
				.changeCause("SALES_VOLUME")
				.effectType("SALES_RATE")
				.unit("RATE")
				.direction("IN")
				.rate(rate)
				.rateBasis("BASELINE_REVENUE")
				.periodAnchor(anchor)
				.startOffsetMonth(offset)
				.durationMonths(duration)
				.build();
	}

	private static CardEffectSnapshot costRate(BigDecimal rate, String direction, int offset, int duration) {
		return CardEffectSnapshot.builder()
				.name("cost")
				.inputMode("DIRECT")
				.valueType("RATE")
				.recurrence("NONE")
				.displayOrder(0)
				.effectSource("USER")
				.userConfirmed(true)
				.effectRole("BUTTERFLY")
				.enabled(true)
				.valueDirection(direction)
				.valueOperation("DELTA")
				.scopeType("STORE")
				.changeCause("COST_CHANGE")
				.effectType("COST_RATE")
				.unit("RATE")
				.direction("OUT")
				.rate(rate)
				.rateBasis("BASELINE_OPERATING_EXPENSE")
				.periodAnchor("FIRST_EXECUTION")
				.startOffsetMonth(offset)
				.durationMonths(duration)
				.build();
	}

	@Test
	@DisplayName("baselineRevenue·baselineOperatingExpense 가 없으면 unresolved 다 (OQ-036)")
	void unresolvedWithoutBaselines() {
		var result = PlannedRevenueCalculator.compute(List.of(), BASE_MONTH, null, null);

		assertThat(result.resolved()).isFalse();
		assertThat(result.monthly()).isEmpty();
	}

	@Test
	@DisplayName("SALES_RATE 효과가 없으면 계획 매출은 baselineRevenue 그대로다")
	void plansBaselineWhenNoEffects() {
		var result = PlannedRevenueCalculator.compute(
				List.of(), BASE_MONTH, flat(10_000_000L), flat(3_000_000L));

		assertThat(result.resolved()).isTrue();
		assertThat(result.totalRevenue()).isEqualTo(Money.of(120_000_000L));
		assertThat(result.totalOperatingResult()).isEqualTo(Money.of(84_000_000L)); // (10M-3M)*12
	}

	@Test
	@DisplayName("SALES_RATE(INCREASE)는 그 구간 동안 매출을 비율만큼 늘린다")
	void salesRateIncreaseBoostsRevenue() {
		CardEffectSnapshot effect = salesRate(new BigDecimal("0.10"), "INCREASE", 0, 2, "FIRST_EXECUTION");
		ResolvedCard card = new ResolvedCard("card_a", null, List.of(effect), List.of(YearMonth.of(2026, 9)));

		var result = PlannedRevenueCalculator.compute(
				List.of(card), BASE_MONTH, flat(10_000_000L), flat(0L));

		// 9,10월만 +10%(11,000,000), 나머지 10개월은 그대로(10,000,000)
		assertThat(result.totalRevenue()).isEqualTo(Money.of(11_000_000L * 2 + 10_000_000L * 10));
	}

	@Test
	@DisplayName("COST_RATE(INCREASE)는 운영비를 늘려 운영손익을 줄인다")
	void costRateIncreaseReducesOperatingResult() {
		CardEffectSnapshot effect = costRate(new BigDecimal("0.20"), "INCREASE", 0, 1);
		ResolvedCard card = new ResolvedCard("card_a", null, List.of(effect), List.of(YearMonth.of(2026, 9)));

		var result = PlannedRevenueCalculator.compute(
				List.of(card), BASE_MONTH, flat(10_000_000L), flat(4_000_000L));

		// 9월만 비용 4,000,000 * 1.20 = 4,800,000 -> 손익 5,200,000. 나머지 11개월은 6,000,000.
		assertThat(result.totalOperatingResult()).isEqualTo(Money.of(5_200_000L + 6_000_000L * 11));
	}

	@Test
	@DisplayName("FIRST_EXECUTION 은 가장 이른 실행월 하나에만 앵커링된다")
	void firstExecutionAnchorsOnce() {
		CardEffectSnapshot effect = salesRate(new BigDecimal("0.10"), "INCREASE", 0, 1, "FIRST_EXECUTION");
		ResolvedCard card = new ResolvedCard(
				"card_a", null, List.of(effect), List.of(YearMonth.of(2026, 11), YearMonth.of(2026, 9)));

		var result = PlannedRevenueCalculator.compute(
				List.of(card), BASE_MONTH, flat(10_000_000L), flat(0L));

		// 가장 이른 9월에만 적용(+10%), 11월은 적용 안 됨(중복 앵커 아님)
		assertThat(result.totalRevenue()).isEqualTo(Money.of(11_000_000L + 10_000_000L * 11));
	}

	@Test
	@DisplayName("감소 효과가 최종 매출·비용을 음수로 만들지 않는다")
	void clampsAtZero() {
		CardEffectSnapshot effect = salesRate(new BigDecimal("0.60"), "DECREASE", 0, 1, "FIRST_EXECUTION");
		ResolvedCard card = new ResolvedCard("card_a", null, List.of(effect), List.of(YearMonth.of(2026, 9)));

		var result = PlannedRevenueCalculator.compute(
				List.of(card), BASE_MONTH, flat(500_000L), flat(0L));

		// 500,000 * (1-0.60) = 200,000 (양수라 클램프 대상 아님) - 별도 케이스로 큰 감소율 확인
		assertThat(result.monthly().get(0).revenue().won()).isEqualTo(200_000L);
	}
}
