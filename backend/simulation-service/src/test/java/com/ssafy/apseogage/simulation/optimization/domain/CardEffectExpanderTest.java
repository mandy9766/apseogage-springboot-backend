package com.ssafy.apseogage.simulation.optimization.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.ssafy.apseogage.simulation.card.domain.CardEffectSnapshot;
import com.ssafy.apseogage.simulation.engine.domain.CashflowEntry;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** {@link CardEffectExpander} — 카드 효과 -&gt; 현금흐름 전개 (BE-033 Spec §4). */
class CardEffectExpanderTest {

	private static final YearMonth FAR_FUTURE = YearMonth.of(2030, 12);

	private static CardEffectSnapshot.CardEffectSnapshotBuilder base() {
		return CardEffectSnapshot.builder()
				.name("effect")
				.inputMode("DIRECT")
				.valueType("AMOUNT")
				.recurrence("NONE")
				.displayOrder(0)
				.effectSource("USER")
				.userConfirmed(true)
				.effectRole("DIRECT")
				.enabled(true)
				.valueDirection("INCREASE")
				.valueOperation("DELTA")
				.scopeType("STORE")
				.changeCause("COST_CHANGE");
	}

	@Test
	@DisplayName("RECURRING/AMOUNT/OUT 효과는 회차마다 duration 개월 동안 매월 적용된다")
	void recurringExpenseAppliesEachMonthPerRun() {
		CardEffectSnapshot effect = base()
				.effectType("RECURRING")
				.unit("AMOUNT")
				.direction("OUT")
				.amount(300_000L)
				.recurrence("MONTHLY")
				.periodAnchor("EACH_EXECUTION")
				.startOffsetMonth(0)
				.durationMonths(3)
				.build();

		var result = CardEffectExpander.expand(
				List.of(effect), List.of(YearMonth.of(2026, 9)), FAR_FUTURE, null, null);

		assertThat(result.fullyResolved()).isTrue();
		assertThat(result.entries()).hasSize(3);
		assertThat(result.entries())
				.extracting(e -> e.date().getMonth().getValue(), e -> e.amount().won())
				.containsExactlyInAnyOrder(
						org.assertj.core.groups.Tuple.tuple(9, -300_000L),
						org.assertj.core.groups.Tuple.tuple(10, -300_000L),
						org.assertj.core.groups.Tuple.tuple(11, -300_000L));
		assertThat(result.entries()).allMatch(e -> e.origin() == CashflowEntry.Origin.SCENARIO);
	}

	@Test
	@DisplayName("RECURRING + valueDirection=DECREASE 는 부호가 뒤집힌다 (비용 절감 카드)")
	void recurringWithDecreaseFlipsSign() {
		CardEffectSnapshot effect = base()
				.effectType("RECURRING")
				.unit("AMOUNT")
				.direction("OUT")
				.valueDirection("DECREASE")
				.amount(100_000L)
				.recurrence("MONTHLY")
				.periodAnchor("EACH_EXECUTION")
				.startOffsetMonth(0)
				.durationMonths(1)
				.build();

		var result = CardEffectExpander.expand(
				List.of(effect), List.of(YearMonth.of(2026, 9)), FAR_FUTURE, null, null);

		assertThat(result.entries()).singleElement().satisfies(e -> assertThat(e.amount()).isEqualTo(Money.of(100_000L)));
	}

	@Test
	@DisplayName("RECURRING 의 회차 적용 구간이 겹치면 중복 누적하지 않고 unresolved 로 뺀다 (BR-047)")
	void recurringOverlappingRunsAreUnresolvedNotDoubleCounted() {
		// 1월 시작(3개월: 1,2,3월) + 2월 시작(3개월: 2,3,4월) -> 2·3월이 겹친다
		CardEffectSnapshot effect = base()
				.effectId("eff_overlap")
				.effectType("RECURRING")
				.unit("AMOUNT")
				.direction("OUT")
				.amount(100_000L)
				.recurrence("MONTHLY")
				.periodAnchor("EACH_EXECUTION")
				.startOffsetMonth(0)
				.durationMonths(3)
				.build();

		var result = CardEffectExpander.expand(
				List.of(effect),
				List.of(YearMonth.of(2026, 1), YearMonth.of(2026, 2)),
				FAR_FUTURE, null, null);

		assertThat(result.entries()).isEmpty();
		assertThat(result.unresolvedEffectIds()).containsExactly("eff_overlap");
	}

	@Test
	@DisplayName("RECURRING 의 회차 적용 구간이 겹치지 않으면 정상 계산된다")
	void recurringNonOverlappingRunsResolve() {
		CardEffectSnapshot effect = base()
				.effectType("RECURRING")
				.unit("AMOUNT")
				.direction("OUT")
				.amount(100_000L)
				.recurrence("MONTHLY")
				.periodAnchor("EACH_EXECUTION")
				.startOffsetMonth(0)
				.durationMonths(2)
				.build();

		// 1월(1,2월) + 3월(3,4월) -> 겹치지 않는다
		var result = CardEffectExpander.expand(
				List.of(effect),
				List.of(YearMonth.of(2026, 1), YearMonth.of(2026, 3)),
				FAR_FUTURE, null, null);

		assertThat(result.fullyResolved()).isTrue();
		assertThat(result.entries()).hasSize(4);
	}

	@Test
	@DisplayName("RECURRING + recurrence=WEEKLY 는 월 단위로 계산하지 않고 unresolved 로 뺀다")
	void recurringWeeklyIsUnresolved() {
		CardEffectSnapshot effect = base()
				.effectId("eff_weekly")
				.effectType("RECURRING")
				.unit("AMOUNT")
				.direction("OUT")
				.amount(50_000L)
				.recurrence("WEEKLY")
				.periodAnchor("EACH_EXECUTION")
				.startOffsetMonth(0)
				.durationMonths(1)
				.build();

		var result = CardEffectExpander.expand(
				List.of(effect), List.of(YearMonth.of(2026, 9)), FAR_FUTURE, null, null);

		assertThat(result.entries()).isEmpty();
		assertThat(result.unresolvedEffectIds()).containsExactly("eff_weekly");
	}

	@Test
	@DisplayName("valueOperation=REPLACE 는 델타로 계산하지 않고 unresolved 로 뺀다")
	void replaceOperationIsUnresolved() {
		CardEffectSnapshot effect = base()
				.effectId("eff_replace")
				.effectType("RECURRING")
				.unit("AMOUNT")
				.direction("OUT")
				.amount(100_000L)
				.recurrence("MONTHLY")
				.periodAnchor("EACH_EXECUTION")
				.startOffsetMonth(0)
				.durationMonths(1)
				.valueOperation("REPLACE")
				.build();

		var result = CardEffectExpander.expand(
				List.of(effect), List.of(YearMonth.of(2026, 9)), FAR_FUTURE, null, null);

		assertThat(result.entries()).isEmpty();
		assertThat(result.unresolvedEffectIds()).containsExactly("eff_replace");
	}

	@Test
	@DisplayName("scopeType 이 STORE 가 아니면 unresolved 로 뺀다")
	void nonStoreScopeIsUnresolved() {
		CardEffectSnapshot effect = base()
				.effectId("eff_menu")
				.effectType("ONE_TIME")
				.unit("AMOUNT")
				.direction("OUT")
				.amount(100_000L)
				.periodAnchor("EACH_EXECUTION")
				.startOffsetMonth(0)
				.durationMonths(1)
				.scopeType("MENU")
				.build();

		var result = CardEffectExpander.expand(
				List.of(effect), List.of(YearMonth.of(2026, 9)), FAR_FUTURE, null, null);

		assertThat(result.entries()).isEmpty();
		assertThat(result.unresolvedEffectIds()).containsExactly("eff_menu");
	}

	@Test
	@DisplayName("전개 결과가 평가 기간(latestCoveredMonth)을 넘어가면 기간 안 달만 계산한다 (BR-047)")
	void exceedingCoverageWindowKeepsOnlyMonthsInside() {
		CardEffectSnapshot effect = base()
				.effectId("eff_over")
				.effectType("RECURRING")
				.unit("AMOUNT")
				.direction("OUT")
				.amount(100_000L)
				.recurrence("MONTHLY")
				.periodAnchor("EACH_EXECUTION")
				.startOffsetMonth(0)
				.durationMonths(3)
				.build();

		// 2026-12 부터 3개월(12,1,2) 인데 평가 기간이 2026-12 까지만 있다
		var result = CardEffectExpander.expand(
				List.of(effect), List.of(YearMonth.of(2026, 12)), YearMonth.of(2026, 12), null, null);

		assertThat(result.entries()).extracting(CashflowEntry::date, CashflowEntry::amount)
				.containsExactly(tuple(LocalDate.of(2026, 12, 1), Money.of(-100_000L)));
		assertThat(result.unresolvedEffectIds()).isEmpty();
	}

	@Test
	@DisplayName("분할 결제가 평가 기간을 넘으면 기간 안 회차만 두고 금액을 앞으로 당기지 않는다 (BR-047)")
	void installmentPastCoverageWindowDropsLaterInstallments() {
		CardEffectSnapshot effect = base()
				.effectId("eff_split")
				.effectType("ONE_TIME")
				.unit("AMOUNT")
				.direction("OUT")
				.amount(600_000L)
				.periodAnchor("EACH_EXECUTION")
				.startOffsetMonth(0)
				.durationMonths(1)
				.paymentTerms("{\"mode\":\"INSTALLMENT\",\"installmentMonths\":6,\"upfrontRate\":0}")
				.build();

		var result = CardEffectExpander.expand(
				List.of(effect), List.of(YearMonth.of(2026, 11)), YearMonth.of(2026, 12), null, null);

		assertThat(result.entries()).extracting(CashflowEntry::date, CashflowEntry::amount)
				.containsExactly(tuple(LocalDate.of(2026, 12, 1), Money.of(-120_000L)));
		assertThat(result.unresolvedEffectIds()).isEmpty();
	}

	@Test
	@DisplayName("비율 효과는 평가 기간 밖 달의 분모를 찾지 않는다 — 분모 없음으로 빠지지 않는다 (BR-047)")
	void rateEffectPastCoverageWindowDoesNotNeedOutsideDenominator() {
		CardEffectSnapshot effect = base()
				.effectId("eff_rate")
				.effectType("SALES_RATE")
				.unit("RATE")
				.direction("IN")
				.valueDirection("INCREASE")
				.rate(new BigDecimal("0.10"))
				.periodAnchor("EACH_EXECUTION")
				.startOffsetMonth(0)
				.durationMonths(3)
				.build();

		var result = CardEffectExpander.expand(
				List.of(effect), List.of(YearMonth.of(2026, 12)), YearMonth.of(2026, 12),
				Map.of(YearMonth.of(2026, 12), Money.of(1_000_000L)), null);

		assertThat(result.entries()).extracting(CashflowEntry::date, CashflowEntry::amount)
				.containsExactly(tuple(LocalDate.of(2026, 12, 1), Money.of(100_000L)));
		assertThat(result.unresolvedEffectIds()).isEmpty();
	}

	@Test
	@DisplayName("평가 기간 밖에서 시작하는 나비효과는 오류 없이 계산에서 빠진다 — 아주 큰 시작 오프셋도 같다 (BR-047 · OQ-062)")
	void rateEffectStartingPastCoverageWindowContributesNothing() {
		for (int offset : new int[] {1, Integer.MAX_VALUE}) {
			CardEffectSnapshot effect = base()
					.effectId("eff_rate")
					.effectRole("BUTTERFLY")
					.effectType("SALES_RATE")
					.unit("RATE")
					.direction("IN")
					.rate(new BigDecimal("0.10"))
					.periodAnchor("FIRST_EXECUTION")
					.startOffsetMonth(offset)
					.durationMonths(3)
					.build();

			var result = CardEffectExpander.expand(
					List.of(effect), List.of(YearMonth.of(2026, 12)), YearMonth.of(2026, 12),
					Map.of(YearMonth.of(2026, 12), Money.of(1_000_000L)), null);

			assertThat(result.entries()).isEmpty();
			assertThat(result.unresolvedEffectIds()).isEmpty();
		}
	}

	@Test
	@DisplayName("ONE_TIME + LUMP_SUM 은 한 달에 전액이 유출된다")
	void oneTimeLumpSumIsSingleEntry() {
		CardEffectSnapshot effect = base()
				.effectType("ONE_TIME")
				.unit("AMOUNT")
				.direction("OUT")
				.amount(1_000_000L)
				.paymentTerms("{\"mode\":\"LUMP_SUM\",\"installmentMonths\":1,\"upfrontRate\":0}")
				.periodAnchor("EACH_EXECUTION")
				.startOffsetMonth(0)
				.durationMonths(1)
				.build();

		var result = CardEffectExpander.expand(
				List.of(effect), List.of(YearMonth.of(2026, 11)), FAR_FUTURE, null, null);

		assertThat(result.entries()).hasSize(1);
		assertThat(result.entries().get(0).amount()).isEqualTo(Money.of(-1_000_000L));
		assertThat(result.entries().get(0).date()).isEqualTo(YearMonth.of(2026, 11).atDay(1));
	}

	@Test
	@DisplayName("ONE_TIME + INSTALLMENT 은 upfront + 분할로 나뉘고 합이 원금과 같다 (원 단위 보존)")
	void oneTimeInstallmentConservesTotal() {
		CardEffectSnapshot effect = base()
				.effectType("ONE_TIME")
				.unit("AMOUNT")
				.direction("OUT")
				.amount(1_000_000L)
				.paymentTerms("{\"mode\":\"INSTALLMENT\",\"installmentMonths\":3,\"upfrontRate\":0.34}")
				.periodAnchor("EACH_EXECUTION")
				.startOffsetMonth(0)
				.durationMonths(1)
				.build();

		var result = CardEffectExpander.expand(
				List.of(effect), List.of(YearMonth.of(2026, 3)), FAR_FUTURE, null, null);

		assertThat(result.entries()).hasSize(3);
		long sum = result.entries().stream().mapToLong(e -> e.amount().won()).sum();
		assertThat(sum).isEqualTo(-1_000_000L);
		assertThat(result.entries().get(0).date()).isEqualTo(YearMonth.of(2026, 3).atDay(1));
		assertThat(result.entries().get(0).amount()).isEqualTo(Money.of(-340_000L));
	}

	@Test
	@DisplayName("ONE_TIME + IN(수입) 은 paymentTerms 없이 anchor 월에 전액 유입된다 (예: 추가 대출)")
	void oneTimeIncomeWithoutPaymentTerms() {
		CardEffectSnapshot effect = base()
				.effectType("ONE_TIME")
				.unit("AMOUNT")
				.direction("IN")
				.amount(30_000_000L)
				.periodAnchor("EACH_EXECUTION")
				.startOffsetMonth(0)
				.durationMonths(1)
				.build();

		var result = CardEffectExpander.expand(
				List.of(effect), List.of(YearMonth.of(2026, 1)), FAR_FUTURE, null, null);

		assertThat(result.entries()).singleElement().satisfies(e -> {
			assertThat(e.amount()).isEqualTo(Money.of(30_000_000L));
			assertThat(e.direction()).isEqualTo(CashflowEntry.Direction.IN);
		});
	}

	@Test
	@DisplayName("SALES_RATE 는 FIRST_EXECUTION 기준 가장 이른 실행월에 한 번만 앵커링된다")
	void salesRateAnchorsAtEarliestExecutionMonth() {
		CardEffectSnapshot effect = base()
				.effectType("SALES_RATE")
				.unit("RATE")
				.direction("IN")
				.rate(new BigDecimal("0.10"))
				.rateBasis("BASELINE_REVENUE")
				.periodAnchor("FIRST_EXECUTION")
				.effectRole("BUTTERFLY")
				.startOffsetMonth(0)
				.durationMonths(2)
				.build();

		Map<YearMonth, Money> revenue = Map.of(
				YearMonth.of(2026, 6), Money.of(10_000_000L),
				YearMonth.of(2026, 7), Money.of(20_000_000L),
				YearMonth.of(2026, 9), Money.of(99_000_000L));

		var result = CardEffectExpander.expand(
				List.of(effect), List.of(YearMonth.of(2026, 9), YearMonth.of(2026, 6)), FAR_FUTURE, revenue, null);

		assertThat(result.fullyResolved()).isTrue();
		assertThat(result.entries())
				.extracting(e -> e.date().getMonth().getValue(), e -> e.amount().won())
				.containsExactlyInAnyOrder(
						org.assertj.core.groups.Tuple.tuple(6, 1_000_000L),
						org.assertj.core.groups.Tuple.tuple(7, 2_000_000L));
	}

	@Test
	@DisplayName("분모(baselineRevenue)가 없으면 0원으로 대체하지 않고 unresolved 로 남긴다")
	void missingBaselineIsUnresolvedNotZero() {
		CardEffectSnapshot effect = base()
				.effectId("eff_1")
				.effectType("SALES_RATE")
				.unit("RATE")
				.direction("IN")
				.rate(new BigDecimal("0.10"))
				.rateBasis("BASELINE_REVENUE")
				.periodAnchor("FIRST_EXECUTION")
				.effectRole("BUTTERFLY")
				.startOffsetMonth(0)
				.durationMonths(1)
				.build();

		var result = CardEffectExpander.expand(
				List.of(effect), List.of(YearMonth.of(2026, 9)), FAR_FUTURE, null, null);

		assertThat(result.entries()).isEmpty();
		assertThat(result.unresolvedEffectIds()).containsExactly("eff_1");
		assertThat(result.fullyResolved()).isFalse();
	}

	@Test
	@DisplayName("COST_RATE 의 rateBasis 가 BASELINE_COST_ITEM 이면 아직 지원하지 않아 unresolved")
	void costRateWithCostItemBasisIsUnresolved() {
		CardEffectSnapshot effect = base()
				.effectId("eff_2")
				.effectType("COST_RATE")
				.unit("RATE")
				.direction("OUT")
				.rate(new BigDecimal("0.05"))
				.rateBasis("BASELINE_COST_ITEM")
				.periodAnchor("FIRST_EXECUTION")
				.effectRole("BUTTERFLY")
				.startOffsetMonth(0)
				.durationMonths(1)
				.build();

		var result = CardEffectExpander.expand(
				List.of(effect), List.of(YearMonth.of(2026, 9)), FAR_FUTURE,
				Map.of(YearMonth.of(2026, 9), Money.of(1_000_000L)), null);

		assertThat(result.unresolvedEffectIds()).containsExactly("eff_2");
	}

	@Test
	@DisplayName("EXPENSE_RATE_CHANGE(COST_RATE) 의 INCREASE 는 현금을 감소시킨다")
	void costRateIncreaseReducesCash() {
		CardEffectSnapshot effect = base()
				.effectType("COST_RATE")
				.unit("RATE")
				.direction("OUT")
				.rate(new BigDecimal("0.10"))
				.rateBasis("BASELINE_OPERATING_EXPENSE")
				.periodAnchor("FIRST_EXECUTION")
				.effectRole("BUTTERFLY")
				.startOffsetMonth(0)
				.durationMonths(1)
				.build();

		var result = CardEffectExpander.expand(
				List.of(effect), List.of(YearMonth.of(2026, 9)), FAR_FUTURE, null,
				Map.of(YearMonth.of(2026, 9), Money.of(5_000_000L)));

		assertThat(result.entries()).singleElement().satisfies(
				e -> assertThat(e.amount()).isEqualTo(Money.of(-500_000L)));
	}

	@Test
	@DisplayName("enabled=false 인 효과는 건너뛰고 unresolved 에도 담지 않는다")
	void disabledEffectIsSkipped() {
		CardEffectSnapshot effect = base()
				.effectType("ONE_TIME")
				.unit("AMOUNT")
				.direction("OUT")
				.amount(500_000L)
				.enabled(false)
				.periodAnchor("EACH_EXECUTION")
				.startOffsetMonth(0)
				.durationMonths(1)
				.build();

		var result = CardEffectExpander.expand(
				List.of(effect), List.of(YearMonth.of(2026, 9)), FAR_FUTURE, null, null);

		assertThat(result.entries()).isEmpty();
		assertThat(result.unresolvedEffectIds()).isEmpty();
	}

	@Test
	@DisplayName("executionMonths 가 비어 있으면 거부한다")
	void rejectsEmptyExecutionMonths() {
		assertThatThrownBy(() -> CardEffectExpander.expand(List.of(), List.of(), FAR_FUTURE, null, null))
				.isInstanceOf(IllegalArgumentException.class);
	}
}
