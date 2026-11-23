package com.ssafy.apseogage.simulation.optimization.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.card.domain.CardEffectSnapshot;
import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyProjectionInput;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import com.ssafy.apseogage.simulation.optimization.domain.AutoPlacementSearch;
import com.ssafy.apseogage.simulation.optimization.domain.LexicographicRanking.KeepReserveCandidate;
import com.ssafy.apseogage.simulation.optimization.domain.LexicographicRanking.MaxRevenueCandidate;
import com.ssafy.apseogage.simulation.optimization.domain.LexicographicRanking.PlacementAssignment;
import com.ssafy.apseogage.simulation.optimization.domain.OptimizationResultState;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** {@link OptimizationJobExecutor} — CardSnapshot -&gt; AutoPlacementSearch 조립 (BE-033 Spec §구현범위 1). */
class OptimizationJobExecutorTest {
	/**
	 * 축소가 이제 외부 플러그인(AI-003 리듀서)이 아니라 {@code OptimizationJobExecutor} 내부
	 * 결정론적 단계라 가로챌 지점이 없다 — 그래서 리듀서 목(mock) 없이 결과만으로 비활성 카드
	 * 배제를 확인한다(2b9aea21 원래 의도, Backend 축소 이관에 맞춰 단순화).
	 */
	@Test
	void inactiveCardsCannotChangeSearchWinnerOrReductionSpace() {
		var active = autoPlacedCard("active", 1_000_000L, BASE_MONTH, BASE_MONTH.plusMonths(1));
		var inactiveFixed = fixedCard("inactive-fixed", 20_000_000L, BASE_MONTH).toBuilder().enabled(false).build();
		var inactiveAuto = autoPlacedCard("inactive-auto", 20_000_000L, BASE_MONTH,
				BASE_MONTH.plusMonths(1), BASE_MONTH.plusMonths(2)).toBuilder().enabled(false).build();
		var cards = List.of(active, inactiveFixed, inactiveAuto);
		var result = OptimizationJobExecutor.runWithReduction(cards, baselineInput(), keepReserve(),
				flatRevenue(10_000_000L), null, FAR_DEADLINE, FIXED_CLOCK,
				2, 1, null, null).result();
		assertThat(result.generatedCandidates()).isEqualTo(2);
		assertThat(result.rankedCandidates()).hasSize(2);
		assertThat(result.rankedCandidates().getFirst().minimumCashBuffer()).isEqualTo(Money.of(9_000_000L));
		var winner = OptimizationJobExecutor.evaluateWinner(cards,
				List.of(new PlacementAssignment("active", BASE_MONTH)), baselineInput(), keepReserve(),
				flatRevenue(10_000_000L), null);
		assertThat(winner.monthly().getFirst().endingBalance()).isEqualTo(Money.of(9_000_000L));
	}

	@Test
	void currentMonthCostIsRejectedWhenMidMonthBalanceCannotCoverIt() {
		LocalDate midMonth = BASE.withDayOfMonth(20);
		var baseline = new MonthlyProjectionInput(1L, 1L, midMonth, midMonth,
				Money.of(10_000_000L), Money.of(10_000_000L), Money.ZERO, Money.ZERO,
				Money.ZERO, null, BASE_MONTH.plusMonths(11).atEndOfMonth(), "HIGH", List.of(), List.of());
		var result = OptimizationJobExecutor.run(List.of(autoPlacedCard("cost", 12_000_000L, BASE_MONTH)),
				baseline, keepReserve(), flatRevenue(10_000_000L), null, FAR_DEADLINE, FIXED_CLOCK);
		assertThat(result.resultState()).isEqualTo(OptimizationResultState.INFEASIBLE);
		assertThat(result.rankedCandidates()).isEmpty();
	}

	@Test
	@DisplayName("기간을 넘는 후보는 기간 안에 끝나는 후보가 없을 때만 비교한다 (BR-047)")
	void runPastTheHorizonCompetesOnlyWhenNoCandidateFits() {
		// 잘라 계산한 후보는 실제보다 싸 보인다 — 기간 안에 끝나는 후보가 있으면 그것만 남긴다.
		var mixed = autoPlacedCard("duration", 1_000_000L, BASE_MONTH.plusMonths(10), BASE_MONTH.plusMonths(11))
				.toBuilder().runDurationMonths(2).build();
		var fits = OptimizationJobExecutor.run(List.of(mixed), baselineInput(), keepReserve(),
				flatRevenue(10_000_000L), null, FAR_DEADLINE, FIXED_CLOCK);
		assertThat(fits.rankedCandidates()).extracting(c -> c.assignments().getFirst())
				.containsExactly(new PlacementAssignment("duration", BASE_MONTH.plusMonths(10)));

		var onlyOverflow = autoPlacedCard("duration", 1_000_000L, BASE_MONTH.plusMonths(11)).toBuilder()
				.runDurationMonths(2).build();
		var overflow = OptimizationJobExecutor.run(List.of(onlyOverflow), baselineInput(), keepReserve(),
				flatRevenue(10_000_000L), null, FAR_DEADLINE, FIXED_CLOCK);
		assertThat(overflow.resultState()).isEqualTo(OptimizationResultState.OPTIMAL);
		assertThat(overflow.rankedCandidates()).extracting(c -> c.assignments().getFirst())
				.containsExactly(new PlacementAssignment("duration", BASE_MONTH.plusMonths(11)));
	}
	@Test
	void noFullRepeatedScheduleWithinAllowedMonthsIsInfeasible() {
		var card = autoPlacedCard("repeat", 1_000_000L, YearMonth.of(2026, 10)).toBuilder()
				.executionMonths(List.of(
						new CardSnapshot.ExecutionMonth(YearMonth.of(2026, 9), "AUTO_PLACED", true, null, null, 0, null),
						new CardSnapshot.ExecutionMonth(YearMonth.of(2026, 11), "AUTO_PLACED", true, null, null, 1, null)))
				.build();
		var result = OptimizationJobExecutor.run(List.of(card), baselineInput(), keepReserve(),
				flatRevenue(10_000_000L), null, FAR_DEADLINE, FIXED_CLOCK);
		assertThat(result.resultState()).isEqualTo(OptimizationResultState.INFEASIBLE);
		assertThat(result.rankedCandidates()).isEmpty();
	}
	@Test
	void repeatedExecutionsAreEvaluatedTogetherAndStayWithinAllowedMonths() {
		var card = autoPlacedCard("repeat", 1_000_000L,
				YearMonth.of(2026, 10), YearMonth.of(2026, 12)).toBuilder()
				.executionMonths(List.of(
						new CardSnapshot.ExecutionMonth(YearMonth.of(2026, 9), "AUTO_PLACED", true, null, null, 0, null),
						new CardSnapshot.ExecutionMonth(YearMonth.of(2026, 11), "AUTO_PLACED", true, null, null, 1, null)))
				.build();
		var result = OptimizationJobExecutor.run(List.of(card), baselineInput(), keepReserve(),
				flatRevenue(10_000_000L), null, FAR_DEADLINE, FIXED_CLOCK);
		assertThat(result.rankedCandidates()).hasSize(1);
		assertThat(result.rankedCandidates().get(0).minimumCashBuffer()).isEqualTo(Money.of(8_000_000L));
		assertThat(result.rankedCandidates().get(0).assignments()).containsExactly(
				new PlacementAssignment("repeat", YearMonth.of(2026, 10)));
	}

	private static final LocalDate BASE = LocalDate.of(2026, 9, 1);
	private static final YearMonth BASE_MONTH = YearMonth.of(2026, 9);
	private static final Clock FIXED_CLOCK =
			Clock.fixed(Instant.parse("2026-09-14T00:00:00Z"), ZoneOffset.UTC);
	private static final Instant FAR_DEADLINE = Instant.parse("2026-09-14T01:00:00Z");

	private static MonthlyProjectionInput baselineInput() {
		return new MonthlyProjectionInput(
				1L, 1L, BASE, BASE, Money.of(10_000_000L), Money.of(10_000_000L), Money.ZERO, Money.ZERO,
				Money.of(1_000_000L), null, BASE_MONTH.plusMonths(11).atEndOfMonth(), "HIGH", List.of(), List.of());
	}

	private static CardEffectSnapshot expense(long amount) {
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

	private static CardSnapshot autoPlacedCard(String id, long amount, YearMonth... allowed) {
		return CardSnapshot.builder()
				.cardId(id)
				.kind("DECISION")
				.actionType("EQUIPMENT")
				.title("card")
				.source("USER_INPUT")
				.locked(false)
				.enabled(true)
				.userConfirmed(true)
				.scheduleMode("AUTO_PLACED")
				.creationMethod("DIRECT")
				.runDurationMonths(1)
				.effects(List.of(expense(amount)))
				.executionMonths(List.of())
				.allowedMonths(List.of(allowed).stream()
						.map(m -> new CardSnapshot.AllowedMonth(m, null))
						.toList())
				.build();
	}

	private static CardSnapshot fixedCard(String id, long amount, YearMonth month) {
		return CardSnapshot.builder()
				.cardId(id)
				.kind("DECISION")
				.actionType("STAFF")
				.title("fixed card")
				.source("USER_INPUT")
				.locked(true)
				.enabled(true)
				.userConfirmed(true)
				.scheduleMode("USER_SELECTED")
				.creationMethod("DIRECT")
				.runDurationMonths(1)
				.effects(List.of(expense(amount)))
				.executionMonths(List.of(
						new CardSnapshot.ExecutionMonth(month, "USER_SELECTED", true, null, null, 0, null)))
				.allowedMonths(List.of())
				.build();
	}

	private static OperatingPolicy keepReserve() {
		return new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE, new BigDecimal("0.10"),
				"BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V6_20260908");
	}

	private static OperatingPolicy keepReserveV7() {
		return new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE, new BigDecimal("0.10"),
				"BASELINE_NET_CASHFLOW", "MONTH_NET_CASHFLOW", "V7_20260921");
	}

	private static List<Money> flatRevenue(long won) {
		return Collections.nCopies(12, Money.of(won));
	}

	@Test
	@DisplayName("AUTO_PLACED 카드 하나를 허용월 후보로 완전 탐색해 결과를 낸다")
	void assemblesAndRunsAutoPlacedCard() {
		List<CardSnapshot> cards =
				List.of(autoPlacedCard("card_a", 1_000_000L, YearMonth.of(2026, 10), YearMonth.of(2026, 11)));

		var result = OptimizationJobExecutor.run(
				cards, baselineInput(), keepReserve(), flatRevenue(10_000_000L), null,
				FAR_DEADLINE, FIXED_CLOCK);

		assertThat(result.resultState()).isEqualTo(OptimizationResultState.OPTIMAL);
		assertThat(result.generatedCandidates()).isEqualTo(2);
		assertThat(result.rankedCandidates()).isNotEmpty();
	}

	@Test
	@DisplayName("잠긴 카드는 조합에 곱해지지 않고(N에 기여 안 함) 모든 후보에 그대로 포함된다")
	void lockedCardDoesNotMultiplySearchSpace() {
		List<CardSnapshot> cards = List.of(
				fixedCard("card_locked", 500_000L, YearMonth.of(2026, 9)),
				autoPlacedCard("card_a", 1_000_000L, YearMonth.of(2026, 10), YearMonth.of(2026, 11),
						YearMonth.of(2026, 12)));

		var result = OptimizationJobExecutor.run(
				cards, baselineInput(), keepReserve(), flatRevenue(10_000_000L), null,
				FAR_DEADLINE, FIXED_CLOCK);

		assertThat(result.generatedCandidates()).isEqualTo(3); // 잠긴 카드는 N에 기여하지 않는다
	}

	@Test
	@DisplayName("모든 카드가 잠겨 있으면(탐색 변수 없음) NoSearchableVariableException 이다")
	void throwsWhenNoSearchableVariable() {
		List<CardSnapshot> cards = List.of(fixedCard("card_locked", 500_000L, YearMonth.of(2026, 9)));

		assertThatThrownBy(() -> OptimizationJobExecutor.run(
				cards, baselineInput(), keepReserve(), flatRevenue(10_000_000L), null,
				FAR_DEADLINE, FIXED_CLOCK))
				.isInstanceOf(OptimizationJobExecutor.NoSearchableVariableException.class);
	}

	// ── V7 — BE-047, Spec 2026-09-21-keep-reserve-net-cashflow-goal ──────────

	@Test
	@DisplayName("V7 — baselineRevenue 없이도(OQ-031) KEEP_RESERVE 후보가 순위를 낸다")
	void v7RanksWithoutBaselineRevenue() {
		List<CardSnapshot> cards =
				List.of(autoPlacedCard("card_a", 1_000_000L, YearMonth.of(2026, 10), YearMonth.of(2026, 11)));

		var result = OptimizationJobExecutor.run(
				cards, baselineInput(), keepReserveV7(), null, null,
				FAR_DEADLINE, FIXED_CLOCK);

		assertThat(result.resultState()).isEqualTo(OptimizationResultState.OPTIMAL);
		assertThat(result.rankedCandidates())
				.as("V6 이었다면 baselineRevenue=null 로 모든 후보가 goalEvaluable=false 였다(OQ-031) — "
						+ "V7 은 순현금흐름을 스스로 재서 이 의존에서 풀린다")
				.isNotEmpty();
	}

	/**
	 * <b>기준 순현금은 잠금 카드까지 반영하고 자동 배치 카드 자신은 뺀다</b>(BE-047 결정 ①).
	 * 잠금 카드가 이미 9월을 붐비게 만들어 뒀으므로, 같은 자동 배치 카드를 9월에 더 얹는 배치보다
	 * 깨끗한 10월에 놓는 배치가 더 낫거나 같아야 한다 — 잠금 카드 때문에 자동 배치 카드가
	 * 부당하게 감점되지 않는다는 뜻이다.
	 */
	@Test
	@DisplayName("V7 — 기준 순현금이 잠금 카드 효과를 반영해 이미 붐비는 달을 더 나쁘게 본다")
	void v7BaselineReflectsLockedCardBurden() {
		List<CardSnapshot> cards = List.of(
				fixedCard("card_locked", 8_000_000L, YearMonth.of(2026, 9)),
				autoPlacedCard("card_a", 1_000_000L, YearMonth.of(2026, 9), YearMonth.of(2026, 10)));

		var result = OptimizationJobExecutor.run(
				cards, baselineInput(), keepReserveV7(), null, null,
				FAR_DEADLINE, FIXED_CLOCK);

		var byMonth = new java.util.HashMap<YearMonth, KeepReserveCandidate>();
		for (KeepReserveCandidate c : result.rankedCandidates()) {
			byMonth.put(c.assignments().get(0).month(), c);
		}
		KeepReserveCandidate placedInSeptember = byMonth.get(YearMonth.of(2026, 9));
		KeepReserveCandidate placedInOctober = byMonth.get(YearMonth.of(2026, 10));
		assertThat(placedInSeptember).isNotNull();
		assertThat(placedInOctober).isNotNull();
		assertThat(placedInOctober.shortfallTotal().won())
				.as("잠금 카드로 이미 붐빈 9월에 몰아넣기보다 깨끗한 기준의 10월이 낫거나 같아야 한다")
				.isLessThanOrEqualTo(placedInSeptember.shortfallTotal().won());
	}

	@Test
	@DisplayName("같은 입력을 두 번 실행하면 완전히 같은 결과가 나온다 (결정론, NFR-002)")
	void isDeterministic() {
		List<CardSnapshot> cards = List.of(
				autoPlacedCard("card_a", 1_000_000L, YearMonth.of(2026, 10), YearMonth.of(2026, 11)),
				autoPlacedCard("card_b", 500_000L, YearMonth.of(2026, 12), YearMonth.of(2027, 1)));

		var first = OptimizationJobExecutor.run(
				cards, baselineInput(), keepReserve(), flatRevenue(10_000_000L), null,
				FAR_DEADLINE, FIXED_CLOCK);
		var second = OptimizationJobExecutor.run(
				cards, baselineInput(), keepReserve(), flatRevenue(10_000_000L), null,
				FAR_DEADLINE, FIXED_CLOCK);

		assertThat(first).isEqualTo(second);
	}

	// ── 탐색공간 축소 연동 (Spec 2026-09-18-optimization-search-capacity §6) ──

	@Test
	@DisplayName("N <= nMax 면 줄이지 않고 run() 과 같은 결과를 낸다(회귀 없음)")
	void runWithReductionMatchesPlainRunWhenUnderTarget() {
		List<CardSnapshot> cards = List.of(
				autoPlacedCard("card_a", 1_000_000L, YearMonth.of(2026, 10), YearMonth.of(2026, 11)));

		var plain = OptimizationJobExecutor.run(
				cards, baselineInput(), keepReserve(), flatRevenue(10_000_000L), null,
				FAR_DEADLINE, FIXED_CLOCK);
		var withReduction = OptimizationJobExecutor.runWithReduction(
				cards, baselineInput(), keepReserve(), flatRevenue(10_000_000L), null,
				FAR_DEADLINE, FIXED_CLOCK, 200, 20, null, null);

		assertThat(withReduction.result()).isEqualTo(plain);
		assertThat(withReduction.reductionRounds()).isZero();
	}

	/**
	 * 이 신호가 빠지면 호출자가 {@code phase}를 {@code CALCULATING}으로 넘기지 못해 전수 탐색
	 * 내내 {@code PREPARING}이 떠 있는다. 축소를 탔는지는 {@code N}을 아는 이쪽만 알기 때문에
	 * 신호를 여기서 낸다(REVIEW HIGH-1 정정).
	 *
	 * <p>축소 라운드 진행률({@code phase=REDUCING x/3}, AI-012)은 2026-09-21 에 없앴다 — Backend
	 * 축소가 1초 미만이라 진행률 바가 뜰 시간이 없다. 그래서 신호가 이것 하나뿐이다.
	 */
	@org.junit.jupiter.params.ParameterizedTest(name = "nMax={0}")
	@org.junit.jupiter.params.provider.ValueSource(longs = {1L, 1_000_000L})
	@DisplayName("탐색 시작 신호는 축소를 타든 안 타든 정확히 한 번 온다")
	void alwaysEmitsSearchStartedOnce(long nMax) {
		List<CardSnapshot> cards = List.of(
				autoPlacedCard("card_a", 1_000_000L, YearMonth.of(2026, 10), YearMonth.of(2026, 11),
						YearMonth.of(2026, 12)));
		List<String> signals = new ArrayList<>();

		OptimizationJobExecutor.runWithReduction(
				cards, baselineInput(), keepReserve(), flatRevenue(10_000_000L), null,
				FAR_DEADLINE, FIXED_CLOCK, nMax, 1, null, () -> signals.add("search"));

		assertThat(signals).containsExactly("search");
	}

	@Test
	@DisplayName("N > nMax 면 Backend 가 줄이고 BEST_IN_REDUCED 다. reductionRounds 는 뺀 슬롯 수다")
	void trimsAndMarksBestInReduced() {
		// 카드 1장 × 허용월 3개 = 3. nMax=1 로 낮춰 축소를 강제한다 — 2칸을 빼야 1이 된다.
		List<CardSnapshot> cards = List.of(
				autoPlacedCard("card_a", 1_000_000L, YearMonth.of(2026, 10), YearMonth.of(2026, 11),
						YearMonth.of(2026, 12)));

		var result = OptimizationJobExecutor.runWithReduction(
				cards, baselineInput(), keepReserve(), flatRevenue(10_000_000L), null,
				FAR_DEADLINE, FIXED_CLOCK, 1, 1, null, null);

		assertThat(result.reductionRounds()).isEqualTo(2);
		assertThat(result.result().resultState()).isEqualTo(OptimizationResultState.BEST_IN_REDUCED);
		assertThat(result.result().generatedCandidates())
				.as("축소된 공간(허용월 1개)만 열거한다")
				.isEqualTo(1);
	}

	/**
	 * <b>줄이지 못해도 Job 을 실패시키지 않는다</b>(FR-OPT-003, FR-AI-013). 예전에는 여기서
	 * {@code SEARCH_SPACE_TOO_LARGE} 로 끊었는데, 그 상한은 원래 OOM 을 막으려던 것이고
	 * 메모리는 이제 상수다.
	 */
	@Test
	@DisplayName("더 뺄 슬롯이 없으면 거절하지 않고 원본 공간을 그대로 전수 탐색한다")
	void keepsSearchingWhenNothingLeftToTrim() {
		// 카드마다 허용월이 1개뿐이라 뺄 수 있는 슬롯이 없다. nMax=0 이라 목표에는 영원히 못 닿는다.
		List<CardSnapshot> cards = List.of(
				autoPlacedCard("card_a", 1_000_000L, YearMonth.of(2026, 10)),
				autoPlacedCard("card_b", 500_000L, YearMonth.of(2026, 11)));

		var result = OptimizationJobExecutor.runWithReduction(
				cards, baselineInput(), keepReserve(), flatRevenue(10_000_000L), null,
				FAR_DEADLINE, FIXED_CLOCK, 0, 0, null, null);

		assertThat(result.reductionRounds()).isZero();
		assertThat(result.result().resultState())
				.as("원본을 그대로 다 봤으므로 축소 공간의 최선이 아니라 진짜 최적이다")
				.isEqualTo(OptimizationResultState.OPTIMAL);
		assertThat(result.result().generatedCandidates()).isEqualTo(1);
	}

	@Test
	@DisplayName("같은 입력을 두 번 줄이면 완전히 같은 공간이 나온다 (NFR-002)")
	void trimmingIsDeterministic() {
		List<CardSnapshot> cards = List.of(
				autoPlacedCard("card_a", 1_000_000L, YearMonth.of(2026, 10), YearMonth.of(2026, 11),
						YearMonth.of(2026, 12)),
				autoPlacedCard("card_b", 900_000L, YearMonth.of(2026, 10), YearMonth.of(2026, 11),
						YearMonth.of(2026, 12)));

		var first = OptimizationJobExecutor.runWithReduction(
				cards, baselineInput(), keepReserve(), flatRevenue(10_000_000L), null,
				FAR_DEADLINE, FIXED_CLOCK, 2, 1, null, null);
		var second = OptimizationJobExecutor.runWithReduction(
				cards, baselineInput(), keepReserve(), flatRevenue(10_000_000L), null,
				FAR_DEADLINE, FIXED_CLOCK, 2, 1, null, null);

		assertThat(second.reductionRounds()).isEqualTo(first.reductionRounds());
		assertThat(second.result()).isEqualTo(first.result());
	}

	// ── BE-035 §구현범위 2·3·4: selectForPersistence — 추천안 선정·유사 후보 표시·선정 근거 ──

	private static PlacementAssignment cardAAssignment(int month) {
		return new PlacementAssignment("card_a", YearMonth.of(2026, month));
	}

	/**
	 * 선정 근거는 화면에 그대로 나간다(OPT-02 {@code plans[].selectionReason}). 숫자를 V7 로
	 * 계산해 놓고 문장만 "월말 목표"라고 하면, 통장에 2억이 있는 사장님이 "월말에 뭐가
	 * 부족하다는 거냐"고 읽는다 — 실제로는 통장이 아니라 그 달 현금 흐름 이야기다
	 * (2026-09-21 E2E 배치2 에서 발견).
	 */
	@Test
	@DisplayName("선정 근거 문구가 정책 기준을 따라간다 — V7 은 '월 순현금 유보 목표', V6 는 '월말 목표'")
	void selectionReasonNamesTheGoalBasisOfThePolicy() {
		List<CardSnapshot> cards =
				List.of(autoPlacedCard("card_a", 1_000_000L, YearMonth.of(2026, 10)));
		KeepReserveCandidate candidate = new KeepReserveCandidate(
				"c1", Money.of(100_000L), 1, Money.of(500_000L), List.of(cardAAssignment(10)));
		var result = new AutoPlacementSearch.Result(
				OptimizationResultState.OPTIMAL, 1, 1, 0, List.of(candidate), List.of(), true, List.of());

		String v7Reason = OptimizationJobExecutor.selectForPersistence(
				cards, result, baselineInput(), keepReserveV7(), flatRevenue(10_000_000L), null)
				.getFirst().selectionReason();
		String v6Reason = OptimizationJobExecutor.selectForPersistence(
				cards, result, baselineInput(), keepReserve(), flatRevenue(10_000_000L), null)
				.getFirst().selectionReason();

		assertThat(v7Reason)
				.as("V7 은 월말 잔액이 아니라 그 달 순현금이 목표선에 못 미친 것이다")
				.contains("월 순현금 유보 목표 미달").doesNotContain("월말 목표");
		assertThat(v6Reason)
				.as("V6 저장분은 옛 문구를 그대로 유지한다 — 그때의 기준이 실제로 월말 잔액이었다")
				.contains("월말 목표 미달");
	}

	/**
	 * 2026-09-24 요구사항 변경(FR-OPT-008) — 유형 안에서 지표가 같은 후보를 중복으로 묶지 않는다. 배치가
	 * 다르면 다른 안이고, OPT-02 가 관점별 상위 10개를 모두 내리므로 전부 평가한다. 예전 테스트
	 * ({@code marksIntraPerspectiveDuplicatesAndSkipsTheirEvaluation})는 이 규칙으로 바꿨다.
	 */
	@Test
	@DisplayName("같은 관점 안에서 지표가 같아도 중복으로 묶지 않고, 저장 대상 전부를 평가한다")
	void keepsSameMetricCandidatesAndEvaluatesAll() {
		List<CardSnapshot> cards =
				List.of(autoPlacedCard("card_a", 1_000_000L, YearMonth.of(2026, 10), YearMonth.of(2026, 11)));

		KeepReserveCandidate c1 = new KeepReserveCandidate(
				"c1", Money.of(100_000L), 1, Money.of(500_000L), List.of(cardAAssignment(10)));
		KeepReserveCandidate c2 = new KeepReserveCandidate( // c1과 지표가 완전히 같다 — 그래도 다른 안
				"c2", Money.of(100_000L), 1, Money.of(500_000L), List.of(cardAAssignment(11)));
		KeepReserveCandidate c3 = new KeepReserveCandidate(
				"c3", Money.of(200_000L), 2, Money.of(300_000L), List.of(cardAAssignment(10)));
		var result = new AutoPlacementSearch.Result(
				OptimizationResultState.OPTIMAL, 3, 3, 0, List.of(c1, c2, c3), List.of(), true, List.of());

		var rows = OptimizationJobExecutor.selectForPersistence(
				cards, result, baselineInput(), keepReserve(), flatRevenue(10_000_000L), null);

		assertThat(rows).extracting(AutoPlacementSearch.PersistableCandidate::candidateId)
				.containsExactly("c1", "c2", "c3");
		assertThat(rows).extracting(AutoPlacementSearch.PersistableCandidate::rankNo).containsExactly(1, 2, 3);
		assertThat(rows).extracting(AutoPlacementSearch.PersistableCandidate::selected)
				.containsExactly(true, false, false);
		assertThat(rows.get(1).selectionReason())
				.isEqualTo("2순위 — 현금 부족 없이 월말 목표 미달 합계 100000원, 최저 잔액 500000원");
		assertThat(rows).allSatisfy(row -> {
			assertThat(row.isDuplicate()).as("유형 안 중복 묶음은 폐기됐다").isFalse();
			assertThat(row.goalEvaluation()).as("plans[] 는 모두 simulationResultId 가 필요하다").isNotNull();
		});
	}

	/** 2026-09-24 FR-OPT-008 — 두 1등이 같아도 둘 다 남긴다. 한쪽을 내리면 그 관점 목록이 9개가 된다. */
	@Test
	@DisplayName("두 관점의 1등이 같은 배치면 둘 다 추천안으로 남고 둘 다 duplicateAcrossProfiles=true (FR-OPT-008)")
	void marksDuplicateAcrossProfilesKeepingBoth() {
		List<CardSnapshot> cards =
				List.of(autoPlacedCard("card_a", 1_000_000L, YearMonth.of(2026, 10)));

		KeepReserveCandidate keep = new KeepReserveCandidate(
				"same", Money.of(100_000L), 1, Money.of(500_000L), List.of(cardAAssignment(10)));
		MaxRevenueCandidate revenue = new MaxRevenueCandidate(
				"same", Money.of(120_000_000L), Money.of(20_000_000L), Money.of(500_000L),
				List.of(cardAAssignment(10)));
		var result = new AutoPlacementSearch.Result(
				OptimizationResultState.OPTIMAL, 1, 1, 0, List.of(keep), List.of(revenue), true, List.of());

		var rows = OptimizationJobExecutor.selectForPersistence(
				cards, result, baselineInput(), keepReserve(), flatRevenue(10_000_000L), flatExpense(3_000_000L));

		assertThat(rows).hasSize(2);
		var keepRow = rows.stream().filter(r -> "KEEP_RESERVE".equals(r.perspective())).findFirst().orElseThrow();
		var revenueRow = rows.stream().filter(r -> "MAX_REVENUE".equals(r.perspective())).findFirst().orElseThrow();

		for (var row : List.of(keepRow, revenueRow)) {
			assertThat(row.selected()).isTrue();
			assertThat(row.duplicateAcrossProfiles()).isTrue();
			assertThat(row.isDuplicate()).isFalse();
			assertThat(row.goalEvaluation()).isNotNull();
		}
		assertThat(revenueRow.selectionReason()).isEqualTo("현금 부족 없이 12개월 계획 매출 120000000원, 최저 잔액 500000원");
		assertThat(keepRow.selectionReason()).isEqualTo("현금 부족 없이 월말 목표 미달 합계 100000원, 최저 잔액 500000원");
		assertThat(revenueRow.goalEvaluation())
				.as("두 관점에 같은 배치가 나오면 한 번만 계산해 재사용한다")
				.isSameAs(keepRow.goalEvaluation());
	}

	@Test
	@DisplayName("MAX_REVENUE 축은 실행 정책이 KEEP_RESERVE여도 분모만 있으면 함께 채워진다 (보너스 관점)")
	void collectsMaxRevenueBonusPerspectiveUnderKeepReservePolicy() {
		List<CardSnapshot> cards = List.of(
				autoPlacedCard("card_a", 1_000_000L, YearMonth.of(2026, 10), YearMonth.of(2026, 11)));

		var result = OptimizationJobExecutor.run(
				cards, baselineInput(), keepReserve(), flatRevenue(10_000_000L), flatExpense(3_000_000L),
				FAR_DEADLINE, FIXED_CLOCK);

		assertThat(result.rankedCandidates()).as("실행 정책 자신의 관점").isNotEmpty();
		assertThat(result.rankedMaxRevenueCandidates())
				.as("baselineRevenue·baselineOperatingExpense 가 있으면 정책과 무관하게 채워진다")
				.isNotEmpty();
	}

	@Test
	@DisplayName("V6·V7 실행 정책이 MAX_REVENUE면 KEEP_RESERVE 축은 채워지지 않는다 — reserveRatio 가 null 이다")
	void neverCollectsKeepReserveUnderMaxRevenuePolicy() {
		List<CardSnapshot> cards = List.of(
				autoPlacedCard("card_a", 1_000_000L, YearMonth.of(2026, 10), YearMonth.of(2026, 11)));
		var maxRevenue = new OperatingPolicy(OperatingPolicy.ProfileType.MAX_REVENUE, null,
				"BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V6_20260908");

		var result = OptimizationJobExecutor.run(
				cards, baselineInput(), maxRevenue, flatRevenue(10_000_000L), flatExpense(3_000_000L),
				FAR_DEADLINE, FIXED_CLOCK);

		assertThat(result.rankedMaxRevenueCandidates()).isNotEmpty();
		assertThat(result.rankedCandidates())
				.as("V6·V7 MAX_REVENUE 정책에는 KEEP_RESERVE 의 reserveRatio 가 저장돼 있지 않다")
				.isEmpty();
	}

	@Test
	@DisplayName("V8 실행 정책이 MAX_REVENUE여도 비율이 있어 KEEP_RESERVE 축이 함께 채워진다 (FR-SCN-027)")
	void collectsKeepReserveUnderV8MaxRevenuePolicy() {
		List<CardSnapshot> cards = List.of(
				autoPlacedCard("card_a", 1_000_000L, YearMonth.of(2026, 10), YearMonth.of(2026, 11)));
		var maxRevenueV8 = new OperatingPolicy(OperatingPolicy.ProfileType.MAX_REVENUE, new BigDecimal("0.30"),
				"BASELINE_NET_CASHFLOW", "MONTH_NET_CASHFLOW", "V8_20260924");

		var result = OptimizationJobExecutor.run(
				cards, baselineInput(), maxRevenueV8, flatRevenue(10_000_000L), flatExpense(3_000_000L),
				FAR_DEADLINE, FIXED_CLOCK);

		assertThat(result.rankedMaxRevenueCandidates()).isNotEmpty();
		assertThat(result.rankedCandidates())
				.as("V8 은 두 유형 모두 비율을 받아 지키기형 목표선을 그릴 수 있다")
				.hasSize(2);
	}

	private static Map<YearMonth, Money> flatExpense(long won) {
		Map<YearMonth, Money> map = new java.util.HashMap<>();
		for (int i = 0; i < 12; i++) {
			map.put(BASE_MONTH.plusMonths(i), Money.of(won));
		}
		return map;
	}

}
