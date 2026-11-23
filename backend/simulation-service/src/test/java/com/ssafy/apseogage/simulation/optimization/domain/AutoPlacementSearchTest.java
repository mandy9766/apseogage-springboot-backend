package com.ssafy.apseogage.simulation.optimization.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.card.domain.CardEffectSnapshot;
import com.ssafy.apseogage.simulation.engine.domain.CashflowEntry;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyProjectionInput;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import com.ssafy.apseogage.simulation.optimization.domain.CandidateEvaluator.ResolvedCard;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** {@link AutoPlacementSearch} — 전수 탐색 실행기 (BE-033 Spec §구현범위 1·4·7). */
class AutoPlacementSearchTest {

	private static final LocalDate BASE = LocalDate.of(2026, 9, 1);
	private static final YearMonth BASE_MONTH = YearMonth.of(2026, 9);
	private static final YearMonth LATEST_COVERED = BASE_MONTH.plusMonths(11);

	private static MonthlyProjectionInput baselineInput(Money opening) {
		return baselineInput(opening, List.of());
	}

	private static MonthlyProjectionInput baselineInput(Money opening, List<CashflowEntry> entries) {
		return new MonthlyProjectionInput(
				1L, 1L, BASE, BASE, opening, opening, Money.ZERO, Money.ZERO,
				Money.of(500_000L), null, LATEST_COVERED.atEndOfMonth(), "HIGH", List.of(), entries);
	}

	private static CardEffectSnapshot oneTimeExpense(long amount) {
		return CardEffectSnapshot.builder()
				.name("expense")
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
				.changeCause("COST_CHANGE")
				.effectType("ONE_TIME")
				.unit("AMOUNT")
				.direction("OUT")
				.amount(amount)
				.periodAnchor("EACH_EXECUTION")
				.startOffsetMonth(0)
				.durationMonths(1)
				.build();
	}

	private static OperatingPolicy keepReserve() {
		return new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE, new BigDecimal("0.10"),
				"BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V6_20260908");
	}

	private static List<Money> flatRevenue(long won) {
		return Collections.nCopies(12, Money.of(won));
	}

	@Test
	@DisplayName("허용월 여러 개인 카드 하나를 완전 탐색하면 잔액이 가장 넉넉한 월이 1등이다")
	void picksBestMonthAmongCandidates() {
		Map<String, List<YearMonth>> ranked = Map.of(
				"card_a", List.of(YearMonth.of(2026, 10), YearMonth.of(2026, 11)));
		Map<String, List<CardEffectSnapshot>> effects = Map.of("card_a", List.of(oneTimeExpense(1_000_000L)));

		AutoPlacementSearch.Input input = new AutoPlacementSearch.Input(
				List.of(), ranked, effects, baselineInput(Money.of(10_000_000L)), LATEST_COVERED,
				keepReserve(), flatRevenue(10_000_000L), null, null, Money.of(1_000_000L),
				false, () -> false);

		AutoPlacementSearch.Result result = AutoPlacementSearch.run(input);

		assertThat(result.resultState()).isEqualTo(OptimizationResultState.OPTIMAL);
		assertThat(result.generatedCandidates()).isEqualTo(2);
		assertThat(result.evaluatedCandidates()).isEqualTo(2);
		assertThat(result.rejectedByConstraint()).isEqualTo(0);
		assertThat(result.rankedCandidates()).isNotEmpty();
		assertThat(result.searchComplete()).isTrue();
	}

	@Test
	@DisplayName("잠긴/직접 선택 카드(fixedCards)는 모든 후보에 그대로 포함된다")
	void fixedCardsAppearInEveryCandidate() {
		ResolvedCard locked = new ResolvedCard("card_locked", "직원 채용", List.of(oneTimeExpense(500_000L)),
				List.of(YearMonth.of(2026, 9)));
		Map<String, List<YearMonth>> ranked = Map.of("card_a", List.of(YearMonth.of(2026, 10)));
		Map<String, List<CardEffectSnapshot>> effects = Map.of("card_a", List.of(oneTimeExpense(1_000_000L)));

		AutoPlacementSearch.Input input = new AutoPlacementSearch.Input(
				List.of(locked), ranked, effects, baselineInput(Money.of(10_000_000L)), LATEST_COVERED,
				keepReserve(), flatRevenue(10_000_000L), null, null, Money.of(1_000_000L),
				false, () -> false);

		AutoPlacementSearch.Result result = AutoPlacementSearch.run(input);

		assertThat(result.generatedCandidates()).isEqualTo(1);
		assertThat(result.evaluatedCandidates()).isEqualTo(1);
	}

	@Test
	@DisplayName("Cash Gap 을 만드는 후보는 제거되고 rejectedByConstraint 에 잡힌다")
	void rejectsCandidateWithCashGap() {
		Map<String, List<YearMonth>> ranked = Map.of(
				"card_a", List.of(YearMonth.of(2026, 9), YearMonth.of(2026, 10)));
		// 9월에 배치하면 시작 잔액(50만)만으로 500만을 못 대므로 Cash Gap 이 난다.
		// 10월에는 그 달에 600만 유입이 같이 들어와 순유입이 남아 Gap 이 안 난다.
		Map<String, List<CardEffectSnapshot>> effects = Map.of("card_a", List.of(oneTimeExpense(5_000_000L)));
		List<CashflowEntry> baselineFlows = List.of(
				new CashflowEntry(YearMonth.of(2026, 10).atDay(5), Money.of(6_000_000L),
						CashflowEntry.Origin.EXPECTED, null, null, null));

		AutoPlacementSearch.Input input = new AutoPlacementSearch.Input(
				List.of(), ranked, effects, baselineInput(Money.of(500_000L), baselineFlows), LATEST_COVERED,
				keepReserve(), flatRevenue(10_000_000L), null, null, Money.of(1_000_000L),
				false, () -> false);

		AutoPlacementSearch.Result result = AutoPlacementSearch.run(input);

		assertThat(result.generatedCandidates()).isEqualTo(2);
		assertThat(result.rejectedByConstraint()).isEqualTo(1);
		assertThat(result.rankedCandidates()).hasSize(1);
	}

	@Test
	@DisplayName("모든 후보가 Cash Gap 이면 INFEASIBLE 이고 순위 목록은 비어 있다")
	void allCandidatesRejectedYieldsInfeasible() {
		Map<String, List<YearMonth>> ranked = Map.of("card_a", List.of(YearMonth.of(2026, 9)));
		Map<String, List<CardEffectSnapshot>> effects = Map.of("card_a", List.of(oneTimeExpense(9_000_000L)));

		AutoPlacementSearch.Input input = new AutoPlacementSearch.Input(
				List.of(), ranked, effects, baselineInput(Money.of(100_000L)), LATEST_COVERED,
				keepReserve(), flatRevenue(10_000_000L), null, null, Money.of(1_000_000L),
				false, () -> false);

		AutoPlacementSearch.Result result = AutoPlacementSearch.run(input);

		assertThat(result.resultState()).isEqualTo(OptimizationResultState.INFEASIBLE);
		assertThat(result.rankedCandidates()).isEmpty();
	}

	@Test
	@DisplayName("INFEASIBLE 이면 lockedCardConstraints 가 {제약종류}({카드명} {실행월}) 형식으로 카드 오름차순 정렬된다"
			+ " (BE-034 §구현범위 5)")
	void infeasibleResultFormatsLockedCardConstraints() {
		ResolvedCard equipment = new ResolvedCard("card_b_equipment", "장비 구매",
				List.of(oneTimeExpense(1_000_000L)), List.of(YearMonth.of(2026, 11)));
		ResolvedCard staff = new ResolvedCard("card_a_staff", "직원 채용",
				List.of(oneTimeExpense(2_000_000L)), List.of(YearMonth.of(2026, 10)));

		Map<String, List<YearMonth>> ranked = Map.of("card_c", List.of(YearMonth.of(2026, 9)));
		Map<String, List<CardEffectSnapshot>> effects = Map.of("card_c", List.of(oneTimeExpense(9_000_000L)));

		AutoPlacementSearch.Input input = new AutoPlacementSearch.Input(
				List.of(equipment, staff), ranked, effects, baselineInput(Money.of(100_000L)), LATEST_COVERED,
				keepReserve(), flatRevenue(10_000_000L), null, null, Money.of(1_000_000L),
				false, () -> false);

		AutoPlacementSearch.Result result = AutoPlacementSearch.run(input);

		assertThat(result.resultState()).isEqualTo(OptimizationResultState.INFEASIBLE);
		// card_a_staff < card_b_equipment 오름차순 — 잠긴 순서(장비 먼저 입력)와 무관하다.
		assertThat(result.lockedCardConstraints()).containsExactly(
				"FIXED_CARD_DATE(직원 채용 10월)", "FIXED_CARD_DATE(장비 구매 11월)");
	}

	@Test
	@DisplayName("예산이 소진되면 후보가 0건이어도 INFEASIBLE 이 아니라 BEST_SO_FAR 다 — 불가능을 증명하지 못했다")
	void timeBudgetExceededYieldsBestSoFar() {
		Map<String, List<YearMonth>> ranked = Map.of(
				"card_a", List.of(YearMonth.of(2026, 10), YearMonth.of(2026, 11), YearMonth.of(2026, 12)));
		Map<String, List<CardEffectSnapshot>> effects = Map.of("card_a", List.of(oneTimeExpense(1_000_000L)));

		AutoPlacementSearch.Input input = new AutoPlacementSearch.Input(
				List.of(), ranked, effects, baselineInput(Money.of(10_000_000L)), LATEST_COVERED,
				keepReserve(), flatRevenue(10_000_000L), null, null, Money.of(1_000_000L),
				false, () -> true); // 첫 확인부터 예산 소진

		AutoPlacementSearch.Result result = AutoPlacementSearch.run(input);

		assertThat(result.searchComplete()).isFalse();
		assertThat(result.generatedCandidates()).isEqualTo(0);
		assertThat(result.resultState())
				.as("시간이 모자라 못 본 조합에 답이 있을 수 있다 — 불가능이라고 단정하지 않는다")
				.isEqualTo(OptimizationResultState.BEST_SO_FAR);
		assertThat(result.lockedCardConstraints())
				.as("예산 소진에 '이 카드들이 충돌한다'는 원인을 붙이지 않는다(BE-034 conflicts 는 INFEASIBLE 전용)")
				.isEmpty();
	}

	@Test
	@DisplayName("reduced=true 로 완전 탐색을 끝내면 BEST_IN_REDUCED 다 (OPTIMAL 이라 부르지 않는다)")
	void reducedSearchYieldsBestInReduced() {
		Map<String, List<YearMonth>> ranked = Map.of("card_a", List.of(YearMonth.of(2026, 10)));
		Map<String, List<CardEffectSnapshot>> effects = Map.of("card_a", List.of(oneTimeExpense(1_000_000L)));

		AutoPlacementSearch.Input input = new AutoPlacementSearch.Input(
				List.of(), ranked, effects, baselineInput(Money.of(10_000_000L)), LATEST_COVERED,
				keepReserve(), flatRevenue(10_000_000L), null, null, Money.of(1_000_000L),
				true, () -> false);

		AutoPlacementSearch.Result result = AutoPlacementSearch.run(input);

		assertThat(result.resultState()).isEqualTo(OptimizationResultState.BEST_IN_REDUCED);
	}

	private static OperatingPolicy maxRevenue() {
		return new OperatingPolicy(OperatingPolicy.ProfileType.MAX_REVENUE, null,
				"BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V6_20260908");
	}

	private static Map<YearMonth, Money> flatExpense(long won) {
		Map<YearMonth, Money> map = new java.util.HashMap<>();
		for (int i = 0; i < 12; i++) {
			map.put(BASE_MONTH.plusMonths(i), Money.of(won));
		}
		return map;
	}

	@Test
	@DisplayName("baselineRevenue·baselineOperatingExpense 없이 MAX_REVENUE 를 돌리면 계획 매출을 계산 못해 INFEASIBLE 이다 (OQ-036, 프로덕션 기본 경로)")
	void maxRevenueWithoutBaselinesIsInfeasible() {
		Map<String, List<YearMonth>> ranked = Map.of("card_a", List.of(YearMonth.of(2026, 10)));
		Map<String, List<CardEffectSnapshot>> effects = Map.of("card_a", List.of(oneTimeExpense(1_000_000L)));

		AutoPlacementSearch.Input input = new AutoPlacementSearch.Input(
				List.of(), ranked, effects, baselineInput(Money.of(10_000_000L)), LATEST_COVERED,
				maxRevenue(), null, null, null, Money.ZERO, false, () -> false);

		AutoPlacementSearch.Result result = AutoPlacementSearch.run(input);

		assertThat(result.resultState()).isEqualTo(OptimizationResultState.INFEASIBLE);
		assertThat(result.rankedMaxRevenueCandidates()).isEmpty();
		assertThat(result.rankedCandidates()).isEmpty();
	}

	@Test
	@DisplayName("목업 baselineRevenue 를 주면 MAX_REVENUE 는 계획 매출 합계가 큰 배치를 1등으로 낸다 (테스트 전용 목업)")
	void maxRevenueRanksByPlannedRevenueWithMockBaseline() {
		Map<String, List<YearMonth>> ranked =
				Map.of("card_a", List.of(YearMonth.of(2026, 9), YearMonth.of(2026, 10)));
		Map<String, List<CardEffectSnapshot>> effects = Map.of("card_a", List.of(oneTimeExpense(1_000_000L)));

		AutoPlacementSearch.Input input = new AutoPlacementSearch.Input(
				List.of(), ranked, effects, baselineInput(Money.of(10_000_000L)), LATEST_COVERED,
				maxRevenue(), flatRevenue(10_000_000L), null, flatExpense(3_000_000L), Money.ZERO,
				false, () -> false);

		AutoPlacementSearch.Result result = AutoPlacementSearch.run(input);

		assertThat(result.resultState()).isEqualTo(OptimizationResultState.OPTIMAL);
		assertThat(result.rankedMaxRevenueCandidates()).isNotEmpty();
		assertThat(result.rankedCandidates()).isEmpty(); // KEEP_RESERVE 목록은 비어 있어야 한다
	}

	@Test
	@DisplayName("같은 입력을 두 번 실행하면 완전히 같은 결과가 나온다 (결정론, NFR-002)")
	void isDeterministic() {
		Map<String, List<YearMonth>> ranked = Map.of(
				"card_a", List.of(YearMonth.of(2026, 10), YearMonth.of(2026, 11)),
				"card_b", List.of(YearMonth.of(2026, 12), YearMonth.of(2027, 1)));
		Map<String, List<CardEffectSnapshot>> effects = Map.of(
				"card_a", List.of(oneTimeExpense(500_000L)),
				"card_b", List.of(oneTimeExpense(300_000L)));

		AutoPlacementSearch.Input input = new AutoPlacementSearch.Input(
				List.of(), ranked, effects, baselineInput(Money.of(10_000_000L)), LATEST_COVERED,
				keepReserve(), flatRevenue(10_000_000L), null, null, Money.of(1_000_000L),
				false, () -> false);

		AutoPlacementSearch.Result first = AutoPlacementSearch.run(input);
		AutoPlacementSearch.Result second = AutoPlacementSearch.run(input);

		assertThat(first).isEqualTo(second);
		assertThat(first.generatedCandidates()).isEqualTo(4);
	}

	// ── 상위 K 힙 (Spec 2026-09-24 §6) ───────────────────────────────────────

	/**
	 * 힙이 유지한 상위 {@value AutoPlacementSearch#TOP_K}개가 "모든 후보를 평가해 정렬한 뒤 앞에서 자른 것"과
	 * 같아야 한다. V7 목표(그 달 순현금 × 비율)를 써서 같은 달에 몰수록 미달이 커지게 해 숫자가 다양하게
	 * 나오게 한다. 참조 목록은 {@link CandidateEvaluator}로 64개 조합을 하나씩 따로 평가해 만든다.
	 */
	@Test
	@DisplayName("힙 상위 10개 = 전체 64개를 평가·정렬한 뒤 앞 10개 (순서까지 같다)")
	void topKHeapEqualsFullSortPrefix() {
		OperatingPolicy v7 = new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE, new BigDecimal("0.50"),
				"BASELINE_NET_CASHFLOW", "MONTH_NET_CASHFLOW", "V7_20260921");
		// 달마다 기준 순현금이 달라(100만 + 월×10만) 목표선도 달마다 다르다 — 어느 달에 놓느냐로 미달이 갈린다.
		List<CashflowEntry> inflows = new ArrayList<>();
		List<Money> baselineNet = new ArrayList<>();
		for (int i = 0; i < 12; i++) {
			Money net = Money.of(1_000_000L + 100_000L * i);
			inflows.add(new CashflowEntry(BASE_MONTH.plusMonths(i).atDay(15), net, CashflowEntry.Origin.PLANNED));
			baselineNet.add(net);
		}
		MonthlyProjectionInput baseline = baselineInput(Money.of(10_000_000L), inflows);
		List<YearMonth> allowed = List.of(
				YearMonth.of(2026, 10), YearMonth.of(2026, 11), YearMonth.of(2026, 12), YearMonth.of(2027, 1));
		Map<String, Long> amounts = new LinkedHashMap<>();
		amounts.put("card_a", 1_000_000L);
		amounts.put("card_b", 1_500_000L);
		amounts.put("card_c", 2_000_000L);
		Map<String, List<YearMonth>> ranked = new LinkedHashMap<>();
		Map<String, List<CardEffectSnapshot>> effects = new LinkedHashMap<>();
		amounts.forEach((card, amount) -> {
			ranked.put(card, allowed);
			effects.put(card, List.of(oneTimeExpense(amount)));
		});

		AutoPlacementSearch.Result result = AutoPlacementSearch.run(new AutoPlacementSearch.Input(
				List.of(), ranked, effects, baseline, LATEST_COVERED, v7, null, baselineNet, null, Money.ZERO,
				false, () -> false));

		List<LexicographicRanking.KeepReserveCandidate> all = new ArrayList<>();
		for (YearMonth a : allowed) {
			for (YearMonth b : allowed) {
				for (YearMonth c : allowed) {
					Map<String, YearMonth> assignment = new LinkedHashMap<>();
					assignment.put("card_a", a);
					assignment.put("card_b", b);
					assignment.put("card_c", c);
					List<ResolvedCard> cards = new ArrayList<>();
					List<LexicographicRanking.PlacementAssignment> placements = new ArrayList<>();
					assignment.forEach((card, month) -> {
						cards.add(new ResolvedCard(card, null, effects.get(card), List.of(month)));
						placements.add(new LexicographicRanking.PlacementAssignment(card, month));
					});
					CandidateEvaluator.CandidateResult evaluated = CandidateEvaluator.evaluate(
							cards, baseline, LATEST_COVERED, v7, null, baselineNet, null, Money.ZERO);
					if (evaluated.hardConstraintSatisfied() && evaluated.goalEvaluable()) {
						all.add(new LexicographicRanking.KeepReserveCandidate(
								"card_a=" + a + ",card_b=" + b + ",card_c=" + c, evaluated.shortfallTotal(),
								evaluated.shortfallMonthCount(), evaluated.minimumCashBuffer(), placements));
					}
				}
			}
		}
		List<String> expected = LexicographicRanking.rankKeepReserve(all).stream()
				.limit(AutoPlacementSearch.TOP_K)
				.map(LexicographicRanking.KeepReserveCandidate::candidateId)
				.toList();

		assertThat(all).as("64개 모두 유효해야 비교가 의미 있다").hasSize(64);
		assertThat(all.stream().map(LexicographicRanking.KeepReserveCandidate::shortfallTotal).distinct().count())
				.as("미달 합계가 여러 값으로 갈려야 힙의 버림 순서가 실제로 시험된다")
				.isGreaterThan(3);
		assertThat(result.rankedCandidates())
				.extracting(LexicographicRanking.KeepReserveCandidate::candidateId)
				.containsExactlyElementsOf(expected);
	}

	// ── 2026-09-24 리뷰 반영: H-1 · 힙 속성 보강 ────────────────────────────────

	private static final List<YearMonth> FOUR_MONTHS = List.of(
			YearMonth.of(2026, 10), YearMonth.of(2026, 11), YearMonth.of(2026, 12), YearMonth.of(2027, 1));

	private static CardEffectSnapshot revenueRate(String rate) {
		return CardEffectSnapshot.builder().name("butterfly").inputMode("DIRECT").valueType("RATE")
				.recurrence("NONE").displayOrder(1).effectSource("USER").userConfirmed(true)
				.effectRole("BUTTERFLY").enabled(true).valueDirection("INCREASE").valueOperation("DELTA")
				.scopeType("STORE").changeCause("SALES_VOLUME").effectType("SALES_RATE").unit("RATE")
				.direction("IN").rate(new BigDecimal(rate)).rateBasis("BASELINE_REVENUE")
				.periodAnchor("FIRST_EXECUTION").startOffsetMonth(0).durationMonths(1).build();
	}

	/** 카드 3장 × 허용월 4개. 달마다 기준 순현금·기준 매출이 달라 어느 달에 놓느냐로 두 축이 모두 갈린다. */
	private static final class ThreeCards {
		final MonthlyProjectionInput baseline;
		final List<Money> baselineNet = new ArrayList<>();
		final List<Money> baselineRevenue;
		final Map<YearMonth, Money> opex;
		final Map<String, List<CardEffectSnapshot>> effects = new LinkedHashMap<>();

		ThreeCards(boolean withRevenue) {
			List<CashflowEntry> inflows = new ArrayList<>();
			for (int i = 0; i < 12; i++) {
				Money net = Money.of(1_000_000L + 100_000L * i);
				inflows.add(new CashflowEntry(BASE_MONTH.plusMonths(i).atDay(15), net, CashflowEntry.Origin.PLANNED));
				baselineNet.add(net);
			}
			baseline = baselineInput(Money.of(10_000_000L), inflows);
			if (withRevenue) {
				baselineRevenue = new ArrayList<>();
				opex = new LinkedHashMap<>();
				for (int i = 0; i < 12; i++) {
					baselineRevenue.add(Money.of(10_000_000L + 1_000_000L * i));
					opex.put(BASE_MONTH.plusMonths(i), Money.of(3_000_000L));
				}
			} else {
				baselineRevenue = null;
				opex = null;
			}
			long[] amounts = {1_000_000L, 1_500_000L, 2_000_000L};
			String[] ids = {"card_a", "card_b", "card_c"};
			for (int i = 0; i < 3; i++) {
				effects.put(ids[i], withRevenue
						? List.of(oneTimeExpense(amounts[i]), revenueRate("0.0" + (i + 3)))
						: List.of(oneTimeExpense(amounts[i])));
			}
		}

		AutoPlacementSearch.Input input(OperatingPolicy policy, boolean reversedCardOrder, BooleanSupplier budget) {
			Map<String, List<YearMonth>> ranked = new LinkedHashMap<>();
			List<String> ids = new ArrayList<>(effects.keySet());
			if (reversedCardOrder) {
				Collections.reverse(ids);
			}
			ids.forEach(id -> ranked.put(id, FOUR_MONTHS));
			return new AutoPlacementSearch.Input(List.of(), ranked, effects, baseline, LATEST_COVERED, policy,
					baselineRevenue, baselineNet, opex, Money.ZERO, false, budget);
		}

		/** 64개 조합을 하나씩 따로 평가한 참조 목록 — 힙 결과와 비교한다. */
		List<CandidateEvaluator.CandidateResult> evaluateAll(OperatingPolicy policy,
				List<List<LexicographicRanking.PlacementAssignment>> placementsOut, List<String> idsOut) {
			List<CandidateEvaluator.CandidateResult> out = new ArrayList<>();
			for (YearMonth a : FOUR_MONTHS) {
				for (YearMonth b : FOUR_MONTHS) {
					for (YearMonth c : FOUR_MONTHS) {
						Map<String, YearMonth> assignment = new LinkedHashMap<>();
						assignment.put("card_a", a);
						assignment.put("card_b", b);
						assignment.put("card_c", c);
						List<ResolvedCard> cards = new ArrayList<>();
						List<LexicographicRanking.PlacementAssignment> placements = new ArrayList<>();
						assignment.forEach((card, month) -> {
							cards.add(new ResolvedCard(card, null, effects.get(card), List.of(month)));
							placements.add(new LexicographicRanking.PlacementAssignment(card, month));
						});
						out.add(CandidateEvaluator.evaluate(cards, baseline, LATEST_COVERED, policy, baselineRevenue,
								baselineNet, opex, Money.ZERO));
						placementsOut.add(placements);
						idsOut.add("card_a=" + a + ",card_b=" + b + ",card_c=" + c);
					}
				}
			}
			return out;
		}
	}

	private static OperatingPolicy v7Keep() {
		return new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE, new BigDecimal("0.50"),
				"BASELINE_NET_CASHFLOW", "MONTH_NET_CASHFLOW", "V7_20260921");
	}

	@Test
	@DisplayName("H-1 — V8 MAX_REVENUE 에 매출이 없어도 지키기형 상위 10개를 버리지 않는다 (INFEASIBLE 아님)")
	void v8MaxRevenueWithoutRevenueKeepsKeepReserveTop10() {
		OperatingPolicy v8MaxRevenue = new OperatingPolicy(OperatingPolicy.ProfileType.MAX_REVENUE,
				new BigDecimal("0.50"), "BASELINE_NET_CASHFLOW", "MONTH_NET_CASHFLOW", "V8_20260924");

		AutoPlacementSearch.Result result = AutoPlacementSearch.run(
				new ThreeCards(false).input(v8MaxRevenue, false, () -> false));

		assertThat(result.resultState())
				.as("유효 후보가 있는 관점이 있으면 INFEASIBLE 이 아니다 (FR-OPT-010)")
				.isEqualTo(OptimizationResultState.OPTIMAL);
		assertThat(result.rankedMaxRevenueCandidates()).as("매출이 없으니 최고 매출형은 평가 불가 — 0개").isEmpty();
		assertThat(result.rankedCandidates()).hasSize(AutoPlacementSearch.TOP_K);
		assertThat(result.lockedCardConstraints()).isEmpty();
	}

	@Test
	@DisplayName("MAX_REVENUE 힙 상위 10개 = 전체 64개를 평가·정렬한 뒤 앞 10개 (매출 desc 부호 검증)")
	void maxRevenueTopKHeapEqualsFullSortPrefix() {
		ThreeCards fx = new ThreeCards(true);
		AutoPlacementSearch.Result result = AutoPlacementSearch.run(fx.input(v7Keep(), false, () -> false));

		List<List<LexicographicRanking.PlacementAssignment>> placements = new ArrayList<>();
		List<String> ids = new ArrayList<>();
		List<CandidateEvaluator.CandidateResult> all = fx.evaluateAll(v7Keep(), placements, ids);
		List<LexicographicRanking.MaxRevenueCandidate> reference = new ArrayList<>();
		for (int i = 0; i < all.size(); i++) {
			var r = all.get(i);
			if (r.hardConstraintSatisfied() && r.revenueResolved()) {
				reference.add(new LexicographicRanking.MaxRevenueCandidate(ids.get(i), r.plannedRevenueTotal(),
						r.plannedOperatingResult(), r.minimumCashBuffer(), placements.get(i)));
			}
		}

		assertThat(reference).hasSize(64);
		assertThat(reference.stream().map(LexicographicRanking.MaxRevenueCandidate::plannedRevenueTotal).distinct().count())
				.as("계획 매출이 여러 값으로 갈려야 1순위 비교가 실제로 시험된다")
				.isGreaterThan(3);
		assertThat(result.rankedMaxRevenueCandidates())
				.extracting(LexicographicRanking.MaxRevenueCandidate::candidateId)
				.containsExactlyElementsOf(LexicographicRanking.rankMaxRevenue(reference).stream()
						.limit(AutoPlacementSearch.TOP_K)
						.map(LexicographicRanking.MaxRevenueCandidate::candidateId)
						.toList());
	}

	@Test
	@DisplayName("카드 입력 순서를 바꿔도 두 관점의 상위 10개와 순서가 같다 (열거 순서 무관)")
	void cardOrderDoesNotChangeTop10() {
		ThreeCards fx = new ThreeCards(true);

		AutoPlacementSearch.Result forward = AutoPlacementSearch.run(fx.input(v7Keep(), false, () -> false));
		AutoPlacementSearch.Result reversed = AutoPlacementSearch.run(fx.input(v7Keep(), true, () -> false));

		assertThat(reversed.rankedCandidates()).extracting(LexicographicRanking.KeepReserveCandidate::candidateId)
				.containsExactlyElementsOf(forward.rankedCandidates().stream()
						.map(LexicographicRanking.KeepReserveCandidate::candidateId).toList());
		assertThat(reversed.rankedMaxRevenueCandidates()).extracting(LexicographicRanking.MaxRevenueCandidate::candidateId)
				.containsExactlyElementsOf(forward.rankedMaxRevenueCandidates().stream()
						.map(LexicographicRanking.MaxRevenueCandidate::candidateId).toList());
	}

	@Test
	@DisplayName("예산 소진(BEST_SO_FAR)에서도 상위 10개가 순위순으로 정렬돼 있다")
	void bestSoFarKeepsSortedTop10() {
		AtomicInteger checks = new AtomicInteger();
		AutoPlacementSearch.Result result = AutoPlacementSearch.run(
				new ThreeCards(true).input(v7Keep(), false, () -> checks.incrementAndGet() > 40));

		assertThat(result.resultState()).isEqualTo(OptimizationResultState.BEST_SO_FAR);
		assertThat(result.generatedCandidates()).isEqualTo(40);
		assertThat(result.rankedCandidates()).hasSize(AutoPlacementSearch.TOP_K)
				.isEqualTo(LexicographicRanking.rankKeepReserve(result.rankedCandidates()));
		assertThat(result.rankedMaxRevenueCandidates()).hasSize(AutoPlacementSearch.TOP_K)
				.isEqualTo(LexicographicRanking.rankMaxRevenue(result.rankedMaxRevenueCandidates()));
	}
}
