package com.ssafy.apseogage.simulation.optimization.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.card.domain.CardEffectSnapshot;
import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import com.ssafy.apseogage.simulation.engine.domain.CashflowEntry;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyProjectionInput;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import com.ssafy.apseogage.simulation.optimization.domain.AutoPlacementSearch;
import com.ssafy.apseogage.simulation.optimization.domain.CandidateEvaluator;
import com.ssafy.apseogage.simulation.optimization.domain.LexicographicRanking;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * <b>최대 부하 — 카드 20장 × 허용월 12개, 카드마다 지출·매출 나비효과·지출 나비효과 3종.</b>
 *
 * <p>이 구성이 실제 상한이다. 카드 20장이 각각 12개월 어디든 갈 수 있으면 조합 수는
 * {@code 12²⁰ = 3,833,759,992,447,475,122,176} 이고, 이는 {@code Long.MAX_VALUE}
 * ({@code 9,223,372,036,854,775,807}) 의 <b>약 416배</b>다 — 조합 수를 {@code long} 으로
 * 셀 수조차 없다. {@code 12¹⁸} 부터 이미 넘친다.
 *
 * <p>카드 효과도 실제와 같게 셋을 다 넣는다.
 *
 * <ul>
 *   <li>{@code ONE_TIME} 지출 — 배치한 달에 현금이 빠진다</li>
 *   <li>{@code SALES_RATE} 매출 나비효과 — 배치 <b>2개월 뒤부터 3개월간</b> 매출의 10% 유입.
 *       11·12월에 놓으면 효과가 계산 기간(12개월) 밖으로 나가 전개가 온전하지 않다</li>
 *   <li>{@code COST_RATE} 지출 나비효과 — 배치한 달부터 3개월간 운영비의 5% 추가 유출</li>
 * </ul>
 *
 * <p>이 클래스는 <b>무엇이 깨지는지 드러내기 위한 것</b>이다. 단언을 약하게 쓰지 않는다.
 */
class OptimizationMaxLoadTest {

	private static final int CARDS = 20;
	private static final int MONTHS = 12;

	private static final LocalDate BASE = LocalDate.of(2026, 9, 1);
	private static final YearMonth BASE_MONTH = YearMonth.of(2026, 9);
	private static final Clock FIXED_CLOCK =
			Clock.fixed(Instant.parse("2026-09-14T00:00:00Z"), ZoneOffset.UTC);
	private static final Instant FAR_DEADLINE = Instant.parse("2026-09-14T01:00:00Z");

	/** 운영 기본값 — Spec 2026-09-18-optimization-search-capacity §3. */
	private static final long N_MAX = 1_000_000L;
	private static final long N_FLOOR = 20L;
	/** 회귀용 목표 — 축소 동작은 목표값과 무관하고, 전수 탐색을 짧게 끝내려 낮춰 쓴다. */
	private static final long SMALL_TARGET = 1_000L;

	/** "이번 달 번 것의 30% 이상은 남기고 싶다" — 사용자가 고르는 목표 비율(0.10~0.70). */
	private static final BigDecimal RESERVE_RATIO = new BigDecimal("0.30");
	/**
	 * 통장 개시 잔액 2,000만 — 월 매출(1,500만)과 비슷한 규모다.
	 *
	 * <p>여기를 2억으로 올려 보면 <b>목표선(매출의 30% = 450만)이 자동 달성</b>돼 78만 개
	 * 후보가 전부 "미달 0원" 동점이 된다 — 순위가 갈리지 않고 충돌표도 전부 0이 되어 축소기가
	 * 동점 깨기로만 자른다(2026-09-21 실측). 지키기형 목표가 <b>월말 누적 잔액</b> 기준이라
	 * 생기는 구조적 한계이고, 목표를 월 순현금 기준으로 옮기는 후속 작업에서 다룬다.
	 */
	private static final long OPENING_BALANCE = 20_000_000L;
	/**
	 * 월별 기준 매출. 목표선과 매출 나비효과의 분모를 겸한다. <b>평평하지 않고 달마다 다르다</b> —
	 * 평평하면(예: 매달 1,500만) 카드 창(3개월)이 어느 달에 걸리든 그 창이 덮는 기준 매출 합이
	 * 항상 같아서, 배치를 바꿔도 12개월 매출 합계가 절대 안 갈린다(질문·검증 과정에서 발견 —
	 * 최고매출형 TOP10이 전부 같은 숫자로 나온 원인). 평균은 옛 평평값(1,500만)과 같게 맞춰
	 * 다른 테스트의 규모 가정(개시 잔액 등)은 그대로 둔다.
	 */
	private static final long[] SEASONAL_REVENUE = {
			18_000_000L, 18_000_000L, 12_000_000L, 12_000_000L,
			10_000_000L, 10_000_000L, 16_000_000L, 16_000_000L,
			20_000_000L, 20_000_000L, 14_000_000L, 14_000_000L,
	};
	/** 매달 나가는 고정비(임대료·인건비 등). 지출 나비효과의 분모를 겸한다. */
	private static final long FIXED_COST_PER_MONTH = 10_000_000L;

	@Test
	@DisplayName("최대 부하의 조합 수는 long 으로 셀 수 없다 — 12^20 은 Long.MAX_VALUE 의 416배다")
	void maxLoadSearchSpaceOverflowsLong() {
		assertThatThrownBy(() -> AutoPlacementSearch.searchSpaceSize(space(CARDS)))
				.isInstanceOf(ArithmeticException.class);

		// 넘치기 시작하는 지점을 고정한다 — 카드 17장까지는 셀 수 있고 18장부터 못 센다.
		assertThat(AutoPlacementSearch.searchSpaceSize(space(17))).isEqualTo(2_218_611_106_740_436_992L);
		assertThatThrownBy(() -> AutoPlacementSearch.searchSpaceSize(space(18)))
				.isInstanceOf(ArithmeticException.class);
	}

	/**
	 * <b>셀 수 없는 입력도 "넘었는지"는 답할 수 있다.</b> 이게 최대 부하를 살리는 열쇠다 —
	 * 정확한 {@code N} 을 만들려다 터지는 대신, 곱하다 상한을 넘는 순간 멈춘다.
	 */
	@Test
	@DisplayName("exceeds 는 12^20 에서도 터지지 않고 참을 돌려준다")
	void exceedsAnswersWithoutOverflow() {
		assertThat(AutoPlacementSearch.exceeds(space(CARDS), N_MAX)).isTrue();

		// 경계 — 카드 5장(248,832)은 100만 이하, 6장(2,985,984)부터 넘는다.
		assertThat(AutoPlacementSearch.exceeds(space(5), N_MAX)).isFalse();
		assertThat(AutoPlacementSearch.exceeds(space(6), N_MAX)).isTrue();

		// 정확히 같은 값은 "넘은 것"이 아니다 — 12^5 = 248,832.
		assertThat(AutoPlacementSearch.exceeds(space(5), 248_832L)).isFalse();
		assertThat(AutoPlacementSearch.exceeds(space(5), 248_831L)).isTrue();

		// 상한이 Long.MAX_VALUE 여도 곱하다 넘치지 않는다 — 나눗셈으로 미리 걸러서다.
		assertThat(AutoPlacementSearch.exceeds(space(CARDS), Long.MAX_VALUE)).isTrue();
		assertThat(AutoPlacementSearch.exceeds(space(17), Long.MAX_VALUE)).isFalse();
	}

	/**
	 * <b>핵심 질문 — 최대 부하가 축소기까지 도달하는가.</b>
	 *
	 * <p>`FR-OPT-003` 은 "탐색공간이 상한을 넘으면 범위 축소를 적용하라"이고, 축소가 존재하는
	 * 이유가 바로 이런 입력이다. 접수 시점 상한을 없앤 것도 "축소가 필요한 바로 그 입력이
	 * 축소기에 도달하지 못한다"는 문제(OQ-058) 때문이었다.
	 *
	 * <p><b>목표를 {@code 1,000} 으로 낮춰 돌린다.</b> 축소가 제대로 도는지는 목표값과 무관하고,
	 * 출발점이 {@code 12²⁰}(셀 수 없는 수)이라는 사실만 중요하다. 실제 {@code n-max=1,000,000}
	 * 로 돌리면 전수 탐색에만 93초가 걸려 회귀가 느려진다 —
	 * {@link #realScaleThroughput()} 이 그 값을 따로 기록한다.
	 */
	@Test
	@DisplayName("셀 수 없는 최대 부하(12^20)가 축소기에 도달해 목표 이하로 내려간다")
	void maxLoadReachesTheTrimmer() {
		var result = OptimizationJobExecutor.runWithReduction(
				maxLoadCards(), baselineInput(), keepReserve(), flatRevenue(), operatingExpense(),
				FAR_DEADLINE, FIXED_CLOCK, SMALL_TARGET, N_FLOOR, null, null);

		assertThat(result.reductionRounds())
				.as("카드 20장이 12개월씩 들고 있었으니 슬롯을 많이 뺐어야 한다")
				.isGreaterThan(100);
		assertThat(result.result().generatedCandidates())
				.as("축소된 공간만 열거한다 — 목표 이하여야 한다")
				.isLessThanOrEqualTo((int) SMALL_TARGET);
		assertThat(result.result().searchComplete())
				.as("축소 뒤에는 예산 안에 끝까지 본다")
				.isTrue();
	}

	@Test
	@DisplayName("최대 부하에서도 같은 입력 두 번이 완전히 같은 결과를 낸다 (NFR-002)")
	void maxLoadIsDeterministic() {
		var first = OptimizationJobExecutor.runWithReduction(
				maxLoadCards(), baselineInput(), keepReserve(), flatRevenue(), operatingExpense(),
				FAR_DEADLINE, FIXED_CLOCK, SMALL_TARGET, N_FLOOR, null, null);
		var second = OptimizationJobExecutor.runWithReduction(
				maxLoadCards(), baselineInput(), keepReserve(), flatRevenue(), operatingExpense(),
				FAR_DEADLINE, FIXED_CLOCK, SMALL_TARGET, N_FLOOR, null, null);

		assertThat(second.reductionRounds()).isEqualTo(first.reductionRounds());
		assertThat(second.result()).isEqualTo(first.result());
	}

	/**
	 * <b>운영 기본값({@code n-max=1,000,000})에서의 실측.</b> 2026-09-21 이 구성으로 <b>93초</b>가
	 * 걸렸다 — 축소는 1초 미만이고 나머지 전부가 전수 탐색이다.
	 *
	 * <p>Spec §위험 ③ 이 예상한 그대로다. {@code n-max=1,000,000} 의 근거였던 실측은 <b>카드
	 * 15장 · 카드당 효과 2개</b> 기준(40초 1,021,670개)이었는데, 여기는 20장 · 효과 3개
	 * ({@code ONE_TIME} + {@code SALES_RATE} + {@code COST_RATE})라 후보 하나당 계산이 무겁다.
	 *
	 * <p><b>이것이 결함은 아니다.</b> 운영에서는 60초 예산이 걸려 있어 그 시점에 탐색을 끊고
	 * {@code BEST_SO_FAR} 로 답한다(FR-OPT-003) — 랭크합 순서로 돌기 때문에 끊겨도 "각 카드
	 * 최선안에서 k칸 이내로 양보한 조합은 전부 봤다"가 성립한다. 다만 <b>최대 부하에서는 완주가
	 * 보장되지 않는다</b>는 사실을 기록해 둔다. 효과 무게별 재측정 뒤 {@code n-max} 를 조정할지는
	 * 별도 결정이다.
	 */
	@org.junit.jupiter.api.Disabled("측정 도구 — 50~120초 걸린다. 필요할 때만 이 줄을 떼고 실행한다")
	@Test
	@DisplayName("[측정] n-max=1,000,000 최대 부하 전수 탐색 소요 시간")
	void realScaleThroughput() {
		long startedAt = System.nanoTime();
		var result = OptimizationJobExecutor.runWithReduction(
				maxLoadCards(), baselineInput(), keepReserve(), flatRevenue(), operatingExpense(),
				FAR_DEADLINE, FIXED_CLOCK, N_MAX, N_FLOOR, null, null);
		long elapsedMs = (System.nanoTime() - startedAt) / 1_000_000;

		var search = result.result();
		System.out.printf(
				"[MAXLOAD] nMax=%d elapsedMs=%d generated=%d evaluated=%d rejected=%d state=%s complete=%s removedSlots=%d%n",
				N_MAX, elapsedMs, search.generatedCandidates(), search.evaluatedCandidates(),
				search.rejectedByConstraint(), search.resultState(), search.searchComplete(),
				result.reductionRounds());
		printKeepReserveTopTen(search.rankedCandidates());
		printMaxRevenueTopTen(search.rankedMaxRevenueCandidates());
		crossCompareWinners(search.rankedCandidates(), search.rankedMaxRevenueCandidates());
		assertThat(search.generatedCandidates()).isLessThanOrEqualTo((int) N_MAX);
	}

	/**
	 * <b>한 번의 탐색이 두 관점을 동시에 낸다</b>({@code AutoPlacementSearch} 클래스 문서,
	 * BE-035). 정책은 KEEP_RESERVE 하나로 돌렸지만 {@code baselineRevenue}·
	 * {@code baselineOperatingExpense} 를 같이 줬으므로 MAX_REVENUE 축도 함께 채워진다 —
	 * 사용자가 안정형/최고매출형 두 화면을 같은 탐색 결과에서 본다.
	 */
	private static String shapeOf(List<LexicographicRanking.PlacementAssignment> assignments) {
		Map<YearMonth, Integer> perMonth = new java.util.TreeMap<>();
		for (var a : assignments) {
			perMonth.merge(a.month(), 1, Integer::sum);
		}
		StringBuilder shape = new StringBuilder();
		perMonth.forEach((m, n) -> shape.append(m).append(':').append(n).append(' '));
		return shape.toString();
	}

	private static String detailOf(List<LexicographicRanking.PlacementAssignment> assignments) {
		return assignments.stream()
				.sorted(java.util.Comparator.comparing(LexicographicRanking.PlacementAssignment::cardId))
				.map(a -> a.cardId() + "=" + a.month())
				.reduce((x, y) -> x + ", " + y).orElse("");
	}

	/**
	 * 안정형(KEEP_RESERVE) 순위 1~10등. 정렬 기준은 <b>사전식</b>이다 — 목표 미달 합계 →
	 * 최저 현금 여유 → 미달 월 수 순이고 가중합이 아니다(card.md CARD-06 §4, FR-SCN-031).
	 * 1단계 기준에만 허용오차 밴딩(5%)이 걸린다.
	 */
	private static void printKeepReserveTopTen(List<LexicographicRanking.KeepReserveCandidate> ranked) {
		System.out.printf("%n[안정형 TOP10] 유효 후보 %d개 중 상위 10%n", ranked.size());
		System.out.printf("%4s %14s %16s %8s  %s%n", "순위", "미달합계", "최저잔액", "미달월수", "배치(달: 카드수)");
		for (int i = 0; i < Math.min(10, ranked.size()); i++) {
			var c = ranked.get(i);
			System.out.printf("%4d %14s %16s %8d  %s%n",
					i + 1, won(c.shortfallTotal()), won(c.minimumCashBuffer()), c.shortfallMonthCount(),
					shapeOf(c.assignments()));
		}
		if (!ranked.isEmpty()) {
			System.out.printf("%n[안정형 1등 상세] %s%n", detailOf(ranked.get(0).assignments()));
		}
	}

	/**
	 * 최고매출형(MAX_REVENUE) 순위 1~10등. 정렬 기준은 12개월 계획 매출 합계 → 운영손익 →
	 * 최저 현금 여유 순이다(card.md CARD-06 §4). 지키기형과 완전히 다른 기준이라 1등 배치가
	 * 갈릴 수 있다 — 두 관점의 1등이 같은 배치면 저장 단계에서 하나로 합친다(FR-OPT-008).
	 */
	private static void printMaxRevenueTopTen(List<LexicographicRanking.MaxRevenueCandidate> ranked) {
		System.out.printf("%n[최고매출형 TOP10] 유효 후보 %d개 중 상위 10%n", ranked.size());
		System.out.printf("%4s %16s %14s %16s  %s%n", "순위", "계획매출합계", "운영손익", "최저잔액", "배치(달: 카드수)");
		for (int i = 0; i < Math.min(10, ranked.size()); i++) {
			var c = ranked.get(i);
			System.out.printf("%4d %16s %14s %16s  %s%n",
					i + 1, won(c.plannedRevenueTotal()), won(c.operatingResult()), won(c.minimumCashBuffer()),
					shapeOf(c.assignments()));
		}
		if (!ranked.isEmpty()) {
			System.out.printf("%n[최고매출형 1등 상세] %s%n", detailOf(ranked.get(0).assignments()));
		}
	}

	private static String won(Money money) {
		return money == null ? "-" : String.format("%,d원", money.won());
	}

	/**
	 * <b>두 관점의 1등이 서로를 어떻게 보는지</b> — 안정형 1등의 매출·운영손익은 얼마고,
	 * 최고매출형 1등의 미달·잔액은 얼마인지. {@code candidateId} 는 (카드→월) 배정을 오름차순
	 * 정렬해 만든 문자열이라({@code AutoPlacementSearch#assignmentKey}) 같은 배치면 두 리스트에서
	 * 같은 값을 갖는다 — 그 값으로 서로의 리스트에서 상대 지표를 찾는다.
	 */
	/**
	 * 순위 버퍼(1만 개)는 상위만 남기고 잘라내서, 두 관점의 1등이 서로의 버퍼 안에 있으리라는
	 * 보장이 없다 — 그래서 버퍼를 뒤지지 않고 {@link CandidateEvaluator#evaluate}를 그 배치 그대로
	 * 다시 불러 두 지표를 함께 뽑는다({@code revenueResolved} 는 정책과 무관하게 항상 채워진다,
	 * BE-035 class 문서).
	 */
	private static void crossCompareWinners(
			List<LexicographicRanking.KeepReserveCandidate> keepReserve,
			List<LexicographicRanking.MaxRevenueCandidate> maxRevenue) {
		if (keepReserve.isEmpty() || maxRevenue.isEmpty()) {
			return;
		}
		var keepReserveWinner = keepReserve.get(0);
		var maxRevenueWinner = maxRevenue.get(0);
		var keepReserveWinnerFull = evaluateAssignment(keepReserveWinner.assignments());
		var maxRevenueWinnerFull = evaluateAssignment(maxRevenueWinner.assignments());

		System.out.println("\n[교차 비교] 두 관점의 1등을 서로의 지표로도 계산");
		System.out.printf("안정형 1등 — 계획매출합계=%s 운영손익=%s 최저잔액=%s (미달합계=%s 미달월수=%d)%n",
				won(keepReserveWinnerFull.plannedRevenueTotal()), won(keepReserveWinnerFull.plannedOperatingResult()),
				won(keepReserveWinnerFull.minimumCashBuffer()), won(keepReserveWinner.shortfallTotal()),
				keepReserveWinner.shortfallMonthCount());
		System.out.printf("최고매출형 1등 — 미달합계=%s 최저잔액=%s (계획매출합계=%s 운영손익=%s)%n",
				won(maxRevenueWinnerFull.shortfallTotal()), won(maxRevenueWinnerFull.minimumCashBuffer()),
				won(maxRevenueWinner.plannedRevenueTotal()), won(maxRevenueWinner.operatingResult()));
		System.out.printf("두 1등이 같은 배치인가 = %s%n",
				keepReserveWinner.candidateId().equals(maxRevenueWinner.candidateId()));
	}

	private static CandidateEvaluator.CandidateResult evaluateAssignment(
			List<LexicographicRanking.PlacementAssignment> assignments) {
		Map<String, YearMonth> monthByCard = new java.util.HashMap<>();
		for (var a : assignments) {
			monthByCard.put(a.cardId(), a.month());
		}
		List<CandidateEvaluator.ResolvedCard> cards = new ArrayList<>();
		for (CardSnapshot card : maxLoadCards()) {
			cards.add(new CandidateEvaluator.ResolvedCard(
					card.cardId(), card.title(), card.effects(), List.of(monthByCard.get(card.cardId()))));
		}
		YearMonth latestCoveredMonth = BASE_MONTH.plusMonths(11);
		MonthlyProjectionInput baselineInput = baselineInput();
		return CandidateEvaluator.evaluate(cards, baselineInput, latestCoveredMonth, keepReserve(), flatRevenue(),
				OptimizationJobExecutor.computeBaselineNetCashflow(baselineInput), operatingExpense(),
				baselineInput.minimumReserve());
	}

	// ── fixture ────────────────────────────────────────────────────────────

	private static String card(int index) {
		return "card_%02d".formatted(index);
	}

	/** 카드 {@code count} 장이 각각 12개월을 후보로 갖는 탐색공간. */
	private static Map<String, List<YearMonth>> space(int count) {
		Map<String, List<YearMonth>> byCard = new LinkedHashMap<>();
		for (int i = 0; i < count; i++) {
			byCard.put(card(i), allMonths());
		}
		return byCard;
	}

	private static List<YearMonth> allMonths() {
		List<YearMonth> months = new ArrayList<>(MONTHS);
		for (int i = 0; i < MONTHS; i++) {
			months.add(BASE_MONTH.plusMonths(i));
		}
		return months;
	}

	/**
	 * 카드 20장. 지출액을 400만~590만으로 흩어 놓아 <b>혼자 놓으면 감당되지만 둘이 겹치면
	 * 목표에 미달하도록</b> 만든다 — 그래야 쌍별 충돌표가 의미 있는 값을 낸다(개시 잔액
	 * 1,000만, 월별 목표 100만).
	 */
	private static List<CardSnapshot> maxLoadCards() {
		List<CardSnapshot> cards = new ArrayList<>(CARDS);
		for (int i = 0; i < CARDS; i++) {
			cards.add(CardSnapshot.builder()
					.cardId(card(i))
					.kind("DECISION")
					.actionType("EQUIPMENT")
					.title("최대 부하 카드 " + i)
					.source("USER_INPUT")
					.locked(false)
					.enabled(true)
					.userConfirmed(true)
					.scheduleMode("AUTO_PLACED")
					.creationMethod("DIRECT")
					.runDurationMonths(1)
					.effects(List.of(oneTimeExpense(i), salesButterfly(i), costButterfly(i)))
					.executionMonths(List.of())
					.allowedMonths(allMonths().stream()
							.map(m -> new CardSnapshot.AllowedMonth(m, null))
							.toList())
					.build());
		}
		return cards;
	}

	/** 배치한 달에 한 번 나가는 지출. */
	private static CardEffectSnapshot oneTimeExpense(int index) {
		return CardEffectSnapshot.builder()
				.effectId("eff_%02d_expense".formatted(index))
				.name("일회성 지출")
				.inputMode("DIRECT").valueType("AMOUNT").recurrence("NONE").displayOrder(0)
				.effectSource("USER").userConfirmed(true).effectRole("DIRECT").enabled(true)
				.valueDirection("INCREASE").valueOperation("DELTA").scopeType("STORE")
				.changeCause("COST_CHANGE")
				.effectType("ONE_TIME").unit("AMOUNT").direction("OUT")
				.amount(1_500_000L + index * 100_000L)
				.periodAnchor("EACH_EXECUTION").startOffsetMonth(0).durationMonths(1)
				.build();
	}

	/**
	 * 매출 나비효과 — <b>배치 2개월 뒤부터 3개월간</b> 기준 매출의 10% 유입.
	 * 11·12월에 놓으면 효과가 계산 기간 밖으로 나가 전개가 온전하지 않다(등급 B).
	 */
	private static CardEffectSnapshot salesButterfly(int index) {
		return CardEffectSnapshot.builder()
				.effectId("eff_%02d_sales".formatted(index))
				.name("매출 나비효과")
				.inputMode("DIRECT").valueType("RATE").recurrence("NONE").displayOrder(1)
				.effectSource("USER").userConfirmed(true).effectRole("BUTTERFLY").enabled(true)
				.valueDirection("INCREASE").valueOperation("DELTA").scopeType("STORE")
				.changeCause("SALES_VOLUME")
				.effectType("SALES_RATE").unit("RATE").direction("IN")
				.rate(new BigDecimal("0.05")).rateBasis("BASELINE_REVENUE")
				.periodAnchor("FIRST_EXECUTION").startOffsetMonth(2).durationMonths(3)
				.build();
	}

	/** 지출 나비효과 — 배치한 달부터 3개월간 기준 운영비의 5% 추가 유출. */
	private static CardEffectSnapshot costButterfly(int index) {
		return CardEffectSnapshot.builder()
				.effectId("eff_%02d_cost".formatted(index))
				.name("지출 나비효과")
				.inputMode("DIRECT").valueType("RATE").recurrence("NONE").displayOrder(2)
				.effectSource("USER").userConfirmed(true).effectRole("BUTTERFLY").enabled(true)
				.valueDirection("INCREASE").valueOperation("DELTA").scopeType("STORE")
				.changeCause("USER_ESTIMATE")
				.effectType("COST_RATE").unit("RATE").direction("OUT")
				.rate(new BigDecimal("0.02")).rateBasis("BASELINE_OPERATING_EXPENSE")
				.periodAnchor("FIRST_EXECUTION").startOffsetMonth(0).durationMonths(3)
				.build();
	}

	/**
	 * <b>장사가 돌아가는 가게</b>다. 개시 잔액만 있고 입금이 없으면 카드 20장(합계 9,900만)을
	 * 어디에 놓든 통장이 마이너스라 후보가 전멸한다 — 그러면 순위·밴드 구간을 아예 타지 않아
	 * 측정이 반쪽이 된다. 그래서 매달 매출 1,200만이 들어오고 고정비 400만이 나가는
	 * 기준 현금흐름을 깔아 준다(순 +800만/월, 12개월 +9,600만).
	 *
	 * <p>이래도 <b>초반 몇 달은 여유가 없다</b> — 개시 1,000만으로 시작하니 카드가 앞쪽에 몰리면
	 * 그 배치는 여전히 Cash Gap 이다. 유효·무효가 섞여야 Hard Constraint 와 순위가 둘 다 일한다.
	 */
	private static MonthlyProjectionInput baselineInput() {
		List<CashflowEntry> entries = new ArrayList<>(MONTHS * 2);
		for (int i = 0; i < MONTHS; i++) {
			YearMonth month = BASE_MONTH.plusMonths(i);
			entries.add(new CashflowEntry(month.atDay(10), Money.of(-FIXED_COST_PER_MONTH),
					CashflowEntry.Origin.EXPECTED));
			entries.add(new CashflowEntry(month.atDay(25), Money.of(SEASONAL_REVENUE[i]),
					CashflowEntry.Origin.EXPECTED));
		}
		return new MonthlyProjectionInput(
				1L, 1L, BASE, BASE, Money.of(OPENING_BALANCE), Money.of(OPENING_BALANCE), Money.ZERO, Money.ZERO,
				Money.of(1_000_000L), null, BASE_MONTH.plusMonths(11).atEndOfMonth(), "HIGH",
				List.of(), entries);
	}

	/**
	 * V7(BE-047, 2026-09-21) — 목표가 월말 누적 잔액이 아니라 그 달 순현금흐름 기준이다.
	 * V6 이었을 때는 개시 잔액(2,000만)이 목표선(매출 1,500만의 30%=450만)을 늘 넘어 미달이
	 * 거의 안 나고 순위가 밴드 안에서만 갈렸다 — V7 은 "그 달 순현금이 기준의 30%를 넘는가"를
	 * 보므로 통장 잔액 크기와 무관하게 매달 실제로 갈린다.
	 */
	private static OperatingPolicy keepReserve() {
		return new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE, RESERVE_RATIO,
				"BASELINE_NET_CASHFLOW", "MONTH_NET_CASHFLOW", "V7_20260921");
	}

	/** 목표선·{@code SALES_RATE} 의 분모. 기준 현금흐름의 매출({@link #SEASONAL_REVENUE})과 같은 값이어야 앞뒤가 맞는다. */
	private static List<Money> flatRevenue() {
		List<Money> revenue = new ArrayList<>(MONTHS);
		for (long won : SEASONAL_REVENUE) {
			revenue.add(Money.of(won));
		}
		return revenue;
	}

	/** {@code COST_RATE} 의 분모. 기준 현금흐름의 고정비와 같은 값으로 맞춘다. */
	private static Map<YearMonth, Money> operatingExpense() {
		Map<YearMonth, Money> byMonth = new LinkedHashMap<>();
		for (int i = 0; i < MONTHS; i++) {
			byMonth.put(BASE_MONTH.plusMonths(i), Money.of(FIXED_COST_PER_MONTH));
		}
		return byMonth;
	}
}
