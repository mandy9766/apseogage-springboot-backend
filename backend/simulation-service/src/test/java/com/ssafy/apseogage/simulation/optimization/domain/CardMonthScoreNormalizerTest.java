package com.ssafy.apseogage.simulation.optimization.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link CardMonthScoreNormalizer} — AI-003 Track B로 보낼 0~100 정규화 점수
 * (Spec 2026-09-14-ai003-track-b-search-reduction §구현범위 7).
 */
class CardMonthScoreNormalizerTest {

	private static CardMonthScore evaluable(long shortfall, int shortfallMonths, long buffer) {
		return new CardMonthScore(Money.of(shortfall), shortfallMonths, Money.of(buffer), buffer < 0, true);
	}

	private static CardMonthScore notEvaluable(long buffer) {
		return new CardMonthScore(null, 0, Money.of(buffer), buffer < 0, false);
	}

	@Test
	@DisplayName("KEEP_RESERVE: 미달 금액이 작을수록 높은 점수다")
	void keepReserveRanksByShortfallAscending() {
		Map<String, Map<YearMonth, CardMonthScore>> scores = new LinkedHashMap<>();
		scores.put("card_a", Map.of(
				YearMonth.of(2026, 10), evaluable(100_000L, 1, 500_000L), // 미달 큼 — 나쁨
				YearMonth.of(2026, 11), evaluable(0L, 0, 500_000L)));      // 미달 없음 — 좋음

		var result = CardMonthScoreNormalizer.normalize(scores, OperatingPolicy.ProfileType.KEEP_RESERVE);

		assertThat(result.get("card_a").get(YearMonth.of(2026, 11)))
				.isGreaterThan(result.get("card_a").get(YearMonth.of(2026, 10)));
	}

	@Test
	@DisplayName("평가 불가는 항상 최하위다 — 0점으로 가장하지 않고 순위만 맨 뒤로 보낸다(BR-007)")
	void notEvaluableAlwaysRanksLowest() {
		Map<String, Map<YearMonth, CardMonthScore>> scores = new LinkedHashMap<>();
		scores.put("card_a", Map.of(
				YearMonth.of(2026, 10), evaluable(0L, 0, 500_000L),
				YearMonth.of(2026, 11), notEvaluable(500_000L)));

		var result = CardMonthScoreNormalizer.normalize(scores, OperatingPolicy.ProfileType.KEEP_RESERVE);

		assertThat(result.get("card_a").get(YearMonth.of(2026, 11)))
				.isLessThan(result.get("card_a").get(YearMonth.of(2026, 10)));
	}

	@Test
	@DisplayName("MAX_REVENUE: 실질 기준은 최저 잔액 하나다(OQ-036) — 잔액이 클수록 높은 점수")
	void maxRevenueRanksByMinimumCashBufferOnly() {
		Map<String, Map<YearMonth, CardMonthScore>> scores = new LinkedHashMap<>();
		scores.put("card_a", Map.of(
				YearMonth.of(2026, 10), notEvaluable(100_000L),
				YearMonth.of(2026, 11), notEvaluable(900_000L)));

		var result = CardMonthScoreNormalizer.normalize(scores, OperatingPolicy.ProfileType.MAX_REVENUE);

		assertThat(result.get("card_a").get(YearMonth.of(2026, 11)))
				.isGreaterThan(result.get("card_a").get(YearMonth.of(2026, 10)));
	}

	@Test
	@DisplayName("동점은 카드ID -> 월 오름차순으로 확정된다 — 같은 입력이면 항상 같은 점수(NFR-002)")
	void tiesAreDeterministicByCardIdThenMonth() {
		Map<String, Map<YearMonth, CardMonthScore>> scores = new LinkedHashMap<>();
		scores.put("card_b", Map.of(YearMonth.of(2026, 10), evaluable(0L, 0, 500_000L)));
		scores.put("card_a", Map.of(YearMonth.of(2026, 10), evaluable(0L, 0, 500_000L)));

		var first = CardMonthScoreNormalizer.normalize(scores, OperatingPolicy.ProfileType.KEEP_RESERVE);
		var second = CardMonthScoreNormalizer.normalize(scores, OperatingPolicy.ProfileType.KEEP_RESERVE);

		assertThat(first).isEqualTo(second);
	}

	@Test
	@DisplayName("점수는 항상 0~100 범위다")
	void scoresAreWithinZeroToHundred() {
		Map<String, Map<YearMonth, CardMonthScore>> scores = new LinkedHashMap<>();
		scores.put("card_a", Map.of(
				YearMonth.of(2026, 10), evaluable(0L, 0, 900_000L),
				YearMonth.of(2026, 11), evaluable(50_000L, 1, 400_000L),
				YearMonth.of(2026, 12), evaluable(200_000L, 2, -100_000L)));
		scores.put("card_b", Map.of(YearMonth.of(2026, 10), evaluable(10_000L, 1, 300_000L)));

		var result = CardMonthScoreNormalizer.normalize(scores, OperatingPolicy.ProfileType.KEEP_RESERVE);

		for (Map<YearMonth, Integer> byMonth : result.values()) {
			for (int score : byMonth.values()) {
				assertThat(score).isBetween(0, 100);
			}
		}
	}

	@Test
	@DisplayName("입력이 비면 빈 맵이다")
	void emptyInputYieldsEmptyResult() {
		assertThat(CardMonthScoreNormalizer.normalize(Map.of(), OperatingPolicy.ProfileType.KEEP_RESERVE)).isEmpty();
	}
}
