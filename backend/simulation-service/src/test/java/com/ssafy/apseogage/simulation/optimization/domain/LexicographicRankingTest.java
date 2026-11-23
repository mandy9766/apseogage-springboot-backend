package com.ssafy.apseogage.simulation.optimization.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.optimization.domain.LexicographicRanking.KeepReserveCandidate;
import com.ssafy.apseogage.simulation.optimization.domain.LexicographicRanking.MaxRevenueCandidate;
import com.ssafy.apseogage.simulation.optimization.domain.LexicographicRanking.PlacementAssignment;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link LexicographicRanking} — 두 단계 사전식 순위 (FR-OPT-007, FR-SCN-031,
 * Spec 2026-09-24-search-v2-reduction-and-top10-ranking §5).
 *
 * <p>2026-09-24 요구사항 변경으로 허용오차 밴딩을 폐기했다. 밴드 안 재정렬을 기대하던 예전 테스트
 * ({@code toleranceBand*}, {@code outOfBand*}, {@code rejectsNegativeTolerance})는 FR-OPT-007 개정을 근거로
 * "1순위는 1원 차이도 엄격히 가른다"로 바꿨다.
 */
class LexicographicRankingTest {

	private static List<PlacementAssignment> assignments(String cardId, int month) {
		return List.of(new PlacementAssignment(cardId, YearMonth.of(2026, month)));
	}

	@Test
	@DisplayName("미달 합계가 가장 적은 후보가 1등이다 (가중합 아님)")
	void keepReserveWinnerByShortfallAlone() {
		var candidates = List.of(
				new KeepReserveCandidate("A", Money.of(500_000L), 5, Money.of(-100_000L), assignments("c1", 9)),
				new KeepReserveCandidate("B", Money.of(200_000L), 1, Money.of(-900_000L), assignments("c1", 3)));

		var ranked = LexicographicRanking.rankKeepReserve(candidates);

		assertThat(ranked.get(0).candidateId()).isEqualTo("B");
	}

	@Test
	@DisplayName("미달 합계는 1원 차이도 엄격히 가른다 — 현금 여유가 훨씬 커도 뒤집히지 않는다 (밴딩 폐기)")
	void keepReserveShortfallIsStrict() {
		var less = new KeepReserveCandidate("less-shortfall", Money.of(500_000L), 3, Money.of(-1_000_000L),
				assignments("c1", 9));
		var oneWonMore = new KeepReserveCandidate("one-won-more", Money.of(500_001L), 0, Money.of(90_000_000L),
				assignments("c1", 3));

		var ranked = LexicographicRanking.rankKeepReserve(List.of(oneWonMore, less));

		assertThat(ranked).extracting(KeepReserveCandidate::candidateId)
				.containsExactly("less-shortfall", "one-won-more");
	}

	@Test
	@DisplayName("미달 합계가 같으면 최저 월말 잔액이 큰 후보가 이긴다 (FR-SCN-031)")
	void keepReserveTieBrokenByCashBuffer() {
		var candidates = List.of(
				new KeepReserveCandidate("lower-buffer", Money.of(0L), 0, Money.of(1_000_000L), assignments("c1", 3)),
				new KeepReserveCandidate("higher-buffer", Money.of(0L), 0, Money.of(9_000_000L), assignments("c1", 9)));

		var ranked = LexicographicRanking.rankKeepReserve(candidates);

		assertThat(ranked.get(0).candidateId()).isEqualTo("higher-buffer");
	}

	@Test
	@DisplayName("미달 월 수는 순위 기준이 아니다 — 두 기준이 같으면 배치 순서로만 가른다")
	void keepReserveIgnoresShortfallMonthCount() {
		var manyMonthsEarlier = new KeepReserveCandidate("many-months-earlier", Money.of(500_000L), 5,
				Money.of(-10_000L), assignments("c1", 3));
		var fewMonthsLater = new KeepReserveCandidate("few-months-later", Money.of(500_000L), 1,
				Money.of(-10_000L), assignments("c1", 9));

		var ranked = LexicographicRanking.rankKeepReserve(List.of(fewMonthsLater, manyMonthsEarlier));

		assertThat(ranked.get(0).candidateId())
				.as("미달 월 수(5 vs 1)와 무관하게 이른 배치가 앞선다")
				.isEqualTo("many-months-earlier");
	}

	@Test
	@DisplayName("완전 동점이면 실행 월 오름차순 -> 카드 ID 오름차순으로 결정론적으로 깬다")
	void tiesBrokenByExecutionMonthThenCardId() {
		var a = new KeepReserveCandidate("later-month", Money.of(0L), 0, Money.ZERO, assignments("card_z", 11));
		var b = new KeepReserveCandidate("earlier-month", Money.of(0L), 0, Money.ZERO, assignments("card_z", 3));
		var c = new KeepReserveCandidate("earlier-month-smaller-card", Money.of(0L), 0, Money.ZERO,
				assignments("card_a", 3));

		var ranked = LexicographicRanking.rankKeepReserve(List.of(a, b, c));

		assertThat(ranked).extracting(KeepReserveCandidate::candidateId)
				.containsExactly("earlier-month-smaller-card", "earlier-month", "later-month");
	}

	@Test
	@DisplayName("입력 순서를 뒤집어도 순위 전체가 같다")
	void orderOfCandidatesDoesNotAffectRanking() {
		var candidates = List.of(
				new KeepReserveCandidate("A", Money.of(100L), 2, Money.of(10L), assignments("c1", 5)),
				new KeepReserveCandidate("B", Money.of(104L), 1, Money.of(20L), assignments("c1", 4)),
				new KeepReserveCandidate("C", Money.of(100L), 0, Money.of(999L), assignments("c1", 3)));
		var reversed = List.of(candidates.get(2), candidates.get(1), candidates.get(0));

		var rankedForward = LexicographicRanking.rankKeepReserve(candidates);
		var rankedReversed = LexicographicRanking.rankKeepReserve(reversed);

		assertThat(rankedForward).extracting(KeepReserveCandidate::candidateId).containsExactly("C", "A", "B");
		assertThat(rankedReversed).extracting(KeepReserveCandidate::candidateId).containsExactly("C", "A", "B");
	}

	@Test
	@DisplayName("MAX_REVENUE 는 계획 매출 합계가 큰 쪽이 이긴다 (잔액 합계 아님)")
	void maxRevenueWinnerByPlannedRevenue() {
		var lowRevenueHighBuffer =
				new MaxRevenueCandidate("low-revenue", Money.of(100_000_000L), Money.of(0L), Money.of(99_999_999L),
						assignments("c1", 9));
		var highRevenue =
				new MaxRevenueCandidate("high-revenue", Money.of(180_000_000L), Money.of(0L), Money.of(-500_000L),
						assignments("c1", 3));

		var ranked = LexicographicRanking.rankMaxRevenue(List.of(lowRevenueHighBuffer, highRevenue));

		assertThat(ranked.get(0).candidateId()).isEqualTo("high-revenue");
	}

	@Test
	@DisplayName("MAX_REVENUE 는 계획 매출 1원 차이도 엄격히 가른다 — 운영손익이 훨씬 커도 뒤집히지 않는다")
	void maxRevenueIsStrictAndIgnoresOperatingResult() {
		var candidates = List.of(
				new MaxRevenueCandidate("best-revenue-worse-result", Money.of(180_000_001L), Money.of(1_000_000L),
						Money.of(0L), assignments("c1", 9)),
				new MaxRevenueCandidate("less-revenue-better-result", Money.of(180_000_000L),
						Money.of(20_000_000L), Money.of(0L), assignments("c1", 3)));

		var ranked = LexicographicRanking.rankMaxRevenue(candidates);

		assertThat(ranked.get(0).candidateId()).isEqualTo("best-revenue-worse-result");
	}

	@Test
	@DisplayName("MAX_REVENUE 는 매출이 같으면 최저 월말 잔액이 큰 쪽이 이긴다 (운영손익은 보지 않는다)")
	void maxRevenueTieBrokenByCashBuffer() {
		var candidates = List.of(
				new MaxRevenueCandidate("better-result-lower-buffer", Money.of(180_000_000L), Money.of(50_000_000L),
						Money.of(1_000_000L), assignments("c1", 3)),
				new MaxRevenueCandidate("worse-result-higher-buffer", Money.of(180_000_000L), Money.of(0L),
						Money.of(5_000_000L), assignments("c1", 9)));

		var ranked = LexicographicRanking.rankMaxRevenue(candidates);

		assertThat(ranked.get(0).candidateId()).isEqualTo("worse-result-higher-buffer");
	}

	@Test
	@DisplayName("빈 후보 목록은 빈 결과를 반환한다")
	void emptyCandidatesYieldEmptyResult() {
		assertThat(LexicographicRanking.rankKeepReserve(List.of())).isEmpty();
		assertThat(LexicographicRanking.rankMaxRevenue(List.of())).isEmpty();
	}
}
