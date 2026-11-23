package com.ssafy.apseogage.simulation.engine.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link CauseAttribution} — BE-025, Spec 2026-09-11-baseline-plan-comparison §핵심 설계 3,
 * §테스트 기준 5~9, 13, 15~16, 19~20.
 */
class CauseAttributionTest {

	private static final LocalDate BASE = LocalDate.of(2026, 9, 1);
	private static final YearMonth BASE_MONTH = YearMonth.of(2026, 9);
	private static final long STORE_ID = 42L;
	private static final long TWIN_VERSION = 7L;

	private final SimulationEngine engine = new SimulationEngine();

	private static CashflowEntry entry(LocalDate date, long won, String eventId) {
		return new CashflowEntry(date, Money.of(won), CashflowEntry.Origin.SCENARIO,
				eventId, "CARD", null);
	}

	private static MonthlyProjectionInput input(List<CashflowEntry> entries) {
		return new MonthlyProjectionInput(STORE_ID, TWIN_VERSION, BASE, BASE, Money.of(1_000_000L),
				Money.of(1_000_000L), Money.ZERO, Money.ZERO, Money.of(100_000L), null,
				BASE_MONTH.plusMonths(11).atEndOfMonth(), "HIGH", List.of(), entries);
	}

	@Test
	@DisplayName("카드 1장이면 impact = totalDelta, residual = 0, share = 1.0")
	void singleCardTakesFullAttribution() {
		MonthlyProjectionInput planInput = input(List.of(entry(BASE.plusDays(1), -300_000L, "e1")));
		MonthlyProjection baseline = engine.runMonthly(input(List.of()));
		MonthlyProjection plan = engine.runMonthly(planInput);
		ComparisonDelta delta = ComparisonDelta.of(baseline, plan);

		CauseAttribution.CardGroup card = new CauseAttribution.CardGroup(
				"card_01", "광고", List.of(entry(BASE.plusDays(1), -300_000L, "e1")));

		CauseAttribution result = CauseAttribution.compute(engine, planInput, baseline, delta, List.of(card), 10);

		assertThat(result.limitExceeded()).isFalse();
		assertThat(result.residual()).isEqualTo(Money.ZERO);
		assertThat(result.cards()).hasSize(1);
		CauseAttribution.CardAttribution attribution = result.cards().get(0);
		assertThat(attribution.impactAmount()).isEqualTo(result.totalDelta());
		assertThat(attribution.share()).isEqualByComparingTo(BigDecimal.ONE);
	}

	@Test
	@DisplayName("상호작용이 없는 2장 — residual = 0 이고 Σ share = 1.0")
	void twoNonInteractingCardsSumToOne() {
		CashflowEntry a = entry(BASE.plusDays(1), -200_000L, "a");
		CashflowEntry b = entry(BASE.plusMonths(3).plusDays(1), 500_000L, "b");
		MonthlyProjectionInput planInput = input(List.of(a, b));
		MonthlyProjection baseline = engine.runMonthly(input(List.of()));
		MonthlyProjection plan = engine.runMonthly(planInput);
		ComparisonDelta delta = ComparisonDelta.of(baseline, plan);

		List<CauseAttribution.CardGroup> groups = List.of(
				new CauseAttribution.CardGroup("card_a", "카드A", List.of(a)),
				new CauseAttribution.CardGroup("card_b", "카드B", List.of(b)));

		CauseAttribution result = CauseAttribution.compute(engine, planInput, baseline, delta, groups, 10);

		assertThat(result.residual()).isEqualTo(Money.ZERO);
		BigDecimal shareSum = result.cards().stream().map(CauseAttribution.CardAttribution::share)
				.reduce(BigDecimal.ZERO, BigDecimal::add);
		assertThat(shareSum).isEqualByComparingTo(BigDecimal.ONE);
		for (CauseAttribution.CardAttribution c : result.cards()) {
			assertThat(c.share()).isGreaterThanOrEqualTo(BigDecimal.ZERO).isLessThanOrEqualTo(BigDecimal.ONE);
		}
	}

	@Test
	@DisplayName("상호작용이 있는 2장 — Σ impact ≠ totalDelta 이고 residual ≠ 0 이며 Σ share < 1.0 (FR-SIM-012 핵심 회귀)")
	void twoInteractingCardsLeaveResidual() {
		// 공유 이벤트 s 는 두 카드 모두의 시나리오 흐름 목록에 함께 실린다 — 두 카드가 함께 있을 때만
		// 나타나는 결합 효과를 leave-one-out 이 어느 한쪽에도 온전히 귀속하지 못하게 만든다.
		CashflowEntry a = entry(BASE.plusDays(1), 100_000L, "a");
		CashflowEntry b = entry(BASE.plusDays(2), 100_000L, "b");
		CashflowEntry s = entry(BASE.plusDays(3), -500_000L, "shared");
		MonthlyProjectionInput planInput = input(List.of(a, b, s));
		MonthlyProjection baseline = engine.runMonthly(input(List.of()));
		MonthlyProjection plan = engine.runMonthly(planInput);
		ComparisonDelta delta = ComparisonDelta.of(baseline, plan);

		List<CauseAttribution.CardGroup> groups = List.of(
				new CauseAttribution.CardGroup("card_a", "카드A", List.of(a, s)),
				new CauseAttribution.CardGroup("card_b", "카드B", List.of(b, s)));

		CauseAttribution result = CauseAttribution.compute(engine, planInput, baseline, delta, groups, 10);

		assertThat(result.totalDelta()).isEqualTo(Money.of(-300_000L));
		Money impactSum = result.cards().stream().map(CauseAttribution.CardAttribution::impactAmount)
				.reduce(Money.ZERO, Money::plus);
		assertThat(impactSum).isNotEqualTo(result.totalDelta());
		assertThat(result.residual()).isEqualTo(Money.of(-500_000L)).isNotEqualTo(Money.ZERO);
		BigDecimal shareSum = result.cards().stream().map(CauseAttribution.CardAttribution::share)
				.reduce(BigDecimal.ZERO, BigDecimal::add);
		assertThat(shareSum).isLessThan(BigDecimal.ONE);
	}

	@Test
	@DisplayName("유입 카드와 유출 카드가 섞여도 모든 share 가 0.0~1.0 이다 (음수가 나오지 않는다)")
	void mixedDirectionSharesStayNonNegative() {
		CashflowEntry inflow = entry(BASE.plusDays(1), 900_000L, "in");
		CashflowEntry outflow = entry(BASE.plusMonths(2).plusDays(1), -400_000L, "out");
		MonthlyProjectionInput planInput = input(List.of(inflow, outflow));
		MonthlyProjection baseline = engine.runMonthly(input(List.of()));
		MonthlyProjection plan = engine.runMonthly(planInput);
		ComparisonDelta delta = ComparisonDelta.of(baseline, plan);

		List<CauseAttribution.CardGroup> groups = List.of(
				new CauseAttribution.CardGroup("card_in", "유입카드", List.of(inflow)),
				new CauseAttribution.CardGroup("card_out", "유출카드", List.of(outflow)));

		CauseAttribution result = CauseAttribution.compute(engine, planInput, baseline, delta, groups, 10);

		for (CauseAttribution.CardAttribution c : result.cards()) {
			assertThat(c.share()).isGreaterThanOrEqualTo(BigDecimal.ZERO).isLessThanOrEqualTo(BigDecimal.ONE);
		}
	}

	@Test
	@DisplayName("차이가 전부 음수인 계획에서 share 가 전부 양수다")
	void allNegativeDeltaSharesAllPositive() {
		CashflowEntry a = entry(BASE.plusDays(1), -100_000L, "a");
		CashflowEntry b = entry(BASE.plusMonths(1).plusDays(1), -200_000L, "b");
		MonthlyProjectionInput planInput = input(List.of(a, b));
		MonthlyProjection baseline = engine.runMonthly(input(List.of()));
		MonthlyProjection plan = engine.runMonthly(planInput);
		ComparisonDelta delta = ComparisonDelta.of(baseline, plan);

		List<CauseAttribution.CardGroup> groups = List.of(
				new CauseAttribution.CardGroup("card_a", "카드A", List.of(a)),
				new CauseAttribution.CardGroup("card_b", "카드B", List.of(b)));

		CauseAttribution result = CauseAttribution.compute(engine, planInput, baseline, delta, groups, 10);

		for (CauseAttribution.CardAttribution c : result.cards()) {
			assertThat(c.share()).isGreaterThan(BigDecimal.ZERO);
		}
	}

	@Test
	@DisplayName("residual 이 totalDelta 보다 큰 강한 상호작용에서도 share 는 0.0~1.0 범위 안이다")
	void strongInteractionSharesStayWithinRange() {
		CashflowEntry a = entry(BASE.plusDays(1), 100_000L, "a");
		CashflowEntry b = entry(BASE.plusDays(2), 100_000L, "b");
		CashflowEntry s = entry(BASE.plusDays(3), -1_000_000L, "shared");
		MonthlyProjectionInput planInput = input(List.of(a, b, s));
		MonthlyProjection baseline = engine.runMonthly(input(List.of()));
		MonthlyProjection plan = engine.runMonthly(planInput);
		ComparisonDelta delta = ComparisonDelta.of(baseline, plan);

		List<CauseAttribution.CardGroup> groups = List.of(
				new CauseAttribution.CardGroup("card_a", "카드A", List.of(a, s)),
				new CauseAttribution.CardGroup("card_b", "카드B", List.of(b, s)));

		CauseAttribution result = CauseAttribution.compute(engine, planInput, baseline, delta, groups, 10);

		assertThat(result.residual().abs()).isGreaterThan(result.totalDelta().abs());
		for (CauseAttribution.CardAttribution c : result.cards()) {
			assertThat(c.share()).isGreaterThanOrEqualTo(BigDecimal.ZERO).isLessThanOrEqualTo(BigDecimal.ONE);
		}
	}

	@Test
	@DisplayName("totalDelta = 0 인데 카드가 있으면 모든 share = 0 이고 항목이 빠지지 않는다 (같은 카드가 자기 안에서 상계)")
	void selfCancelingCardKeepsItemWithZeroShare() {
		// 카드 하나가 같은 달에 유입·유출을 동시에 만들어 그 카드 자체의 순영향이 0 이다.
		CashflowEntry in = entry(BASE.plusDays(1), 500_000L, "in");
		CashflowEntry out = entry(BASE.plusDays(1), -500_000L, "out");
		MonthlyProjectionInput planInput = input(List.of(in, out));
		MonthlyProjection baseline = engine.runMonthly(input(List.of()));
		MonthlyProjection plan = engine.runMonthly(planInput);
		ComparisonDelta delta = ComparisonDelta.of(baseline, plan);
		assertThat(delta.annualNetCashFlowDelta()).isEqualTo(Money.ZERO);

		CauseAttribution.CardGroup card =
				new CauseAttribution.CardGroup("card_01", "상계카드", List.of(in, out));

		CauseAttribution result = CauseAttribution.compute(engine, planInput, baseline, delta, List.of(card), 10);

		assertThat(result.totalDelta()).isEqualTo(Money.ZERO);
		assertThat(result.residual()).isEqualTo(Money.ZERO);
		assertThat(result.cards()).hasSize(1);
		CauseAttribution.CardAttribution attribution = result.cards().get(0);
		assertThat(attribution.impactAmount()).isEqualTo(Money.ZERO);
		assertThat(attribution.share()).isEqualByComparingTo(BigDecimal.ZERO);
	}

	@Test
	@DisplayName("카드 수가 상한을 넘으면 causeContributions 가 빈 배열이고 limitExceeded = true 다 — 부분 목록을 만들지 않는다")
	void exceedingMaxCardsSkipsWithoutPartialList() {
		CashflowEntry a = entry(BASE.plusDays(1), -100_000L, "a");
		CashflowEntry b = entry(BASE.plusMonths(1).plusDays(1), -200_000L, "b");
		MonthlyProjectionInput planInput = input(List.of(a, b));
		MonthlyProjection baseline = engine.runMonthly(input(List.of()));
		MonthlyProjection plan = engine.runMonthly(planInput);
		ComparisonDelta delta = ComparisonDelta.of(baseline, plan);

		List<CauseAttribution.CardGroup> groups = List.of(
				new CauseAttribution.CardGroup("card_a", "카드A", List.of(a)),
				new CauseAttribution.CardGroup("card_b", "카드B", List.of(b)));

		CauseAttribution result = CauseAttribution.compute(engine, planInput, baseline, delta, groups, 1);

		assertThat(result.limitExceeded()).isTrue();
		assertThat(result.cards()).isEmpty();
	}

	@Test
	@DisplayName("카드가 0장이면 빈 결과다 — Job 실패가 아니다")
	void noCardsProduceEmptyResult() {
		MonthlyProjectionInput planInput = input(List.of());
		MonthlyProjection baseline = engine.runMonthly(planInput);
		MonthlyProjection plan = engine.runMonthly(planInput);
		ComparisonDelta delta = ComparisonDelta.of(baseline, plan);

		CauseAttribution result = CauseAttribution.compute(engine, planInput, baseline, delta, List.of(), 10);

		assertThat(result.limitExceeded()).isFalse();
		assertThat(result.cards()).isEmpty();
		assertThat(result.totalDelta()).isEqualTo(Money.ZERO);
		assertThat(result.residual()).isEqualTo(Money.ZERO);
	}

	@Test
	@DisplayName("카드를 역순으로 넣어도 결과는 cardPublicId 오름차순이다 (NFR-001 — HashMap/HashSet 순회 금지)")
	void cardsAreOrderedByCardPublicIdAscendingRegardlessOfInputOrder() {
		CashflowEntry c = entry(BASE.plusDays(1), -100_000L, "c");
		CashflowEntry a = entry(BASE.plusMonths(1).plusDays(1), -200_000L, "a");
		CashflowEntry b = entry(BASE.plusMonths(2).plusDays(1), -300_000L, "b");
		MonthlyProjectionInput planInput = input(List.of(c, a, b));
		MonthlyProjection baseline = engine.runMonthly(input(List.of()));
		MonthlyProjection plan = engine.runMonthly(planInput);
		ComparisonDelta delta = ComparisonDelta.of(baseline, plan);

		// 입력 순서를 일부러 역순(card_c, card_b, card_a)으로 준다 — 정렬이 없으면
		// 그대로 c,b,a 순서로 나온다.
		List<CauseAttribution.CardGroup> groups = List.of(
				new CauseAttribution.CardGroup("card_c", "카드C", List.of(c)),
				new CauseAttribution.CardGroup("card_b", "카드B", List.of(b)),
				new CauseAttribution.CardGroup("card_a", "카드A", List.of(a)));

		CauseAttribution result = CauseAttribution.compute(engine, planInput, baseline, delta, groups, 10);

		assertThat(result.cards()).extracting(CauseAttribution.CardAttribution::cardPublicId)
				.containsExactly("card_a", "card_b", "card_c");
	}

	@Test
	@DisplayName("카드 흐름이 planInput 에 없으면 조용히 넘어가지 않고 즉시 실패한다 (REVIEW MEDIUM-3, 2026-09-11 재검토)")
	void cardEntryMissingFromPlanInputFailsFast() {
		CashflowEntry inPlan = entry(BASE.plusDays(1), -100_000L, "in-plan");
		CashflowEntry notInPlan = entry(BASE.plusDays(2), -999_000L, "missing");
		MonthlyProjectionInput planInput = input(List.of(inPlan));
		MonthlyProjection baseline = engine.runMonthly(input(List.of()));
		MonthlyProjection plan = engine.runMonthly(planInput);
		ComparisonDelta delta = ComparisonDelta.of(baseline, plan);

		// card_01 의 시나리오 흐름이 planInput.entries() 에 실제로는 없다 — List.remove(Object) 가
		// 조용히 no-op 이 되던 지점이다.
		CauseAttribution.CardGroup card =
				new CauseAttribution.CardGroup("card_01", "누락카드", List.of(notInPlan));

		assertThatThrownBy(() ->
				CauseAttribution.compute(engine, planInput, baseline, delta, List.of(card), 10))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("card_01");
	}

	@Test
	@DisplayName("가정에서 온 원인(cardId=null)은 이 범위에서 만들지 않는다 — CardGroup 은 cardPublicId 를 필수로 요구한다")
	void assumptionCauseCardIdNullIsNotConstructible() {
		assertThatThrownBy(() -> new CauseAttribution.CardGroup(null, "겨울 매출 감소 가정", List.of()))
				.isInstanceOf(NullPointerException.class);
	}
}
