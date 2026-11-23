package com.ssafy.apseogage.simulation.optimization.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** {@link RankSumEnumerator} — 랭크합 계층 순회 (BE-033 Spec §3). */
class RankSumEnumeratorTest {

	@Test
	@DisplayName("카드 1장 · 월 1개면 조합이 정확히 1개다")
	void singleCardSingleMonth() {
		var ranked = Map.of("card_a", List.of(YearMonth.of(2026, 9)));

		var combos = collect(ranked);

		assertThat(combos).hasSize(1);
		assertThat(combos.get(0)).containsEntry("card_a", YearMonth.of(2026, 9));
	}

	@Test
	@DisplayName("전체 조합 수는 카드별 선택지 수의 곱과 같다 (N = product)")
	void totalCombinationCountEqualsProduct() {
		var ranked = Map.of(
				"card_a", List.of(YearMonth.of(2026, 1), YearMonth.of(2026, 2), YearMonth.of(2026, 3)),
				"card_b", List.of(YearMonth.of(2026, 6), YearMonth.of(2026, 7)));

		var combos = collect(ranked);

		assertThat(combos).hasSize(3 * 2);
	}

	@Test
	@DisplayName("잠긴 카드(선택지 1개)는 랭크합에 기여하지 않고 항상 같은 월로 고정된다")
	void lockedCardDoesNotContributeToRankSum() {
		var ranked = Map.of(
				"locked", List.of(YearMonth.of(2026, 5)),
				"free", List.of(YearMonth.of(2026, 1), YearMonth.of(2026, 2), YearMonth.of(2026, 3)));

		var combos = collect(ranked);

		assertThat(combos).hasSize(3);
		assertThat(combos).allMatch(c -> c.get("locked").equals(YearMonth.of(2026, 5)));
	}

	@Test
	@DisplayName("층 순서는 랭크합 오름차순, 층 내부는 랭크 사전식이다")
	void enumeratesInExactRankSumThenCardIdThenMonthOrder() {
		var ranked = Map.of(
				"card_a", List.of(YearMonth.of(2026, 11), YearMonth.of(2026, 9)),
				"card_b", List.of(YearMonth.of(2026, 10), YearMonth.of(2026, 2)));

		var combos = collect(ranked);

		// layer0(rankSum=0): (0,0) = {a=11,b=10}
		// layer1(rankSum=1): (0,1) = {a=11,b=2}  ->  (1,0) = {a=9,b=10}
		// layer2(rankSum=2): (1,1) = {a=9,b=2}
		assertThat(combos).hasSize(4);
		assertThat(combos.get(0)).isEqualTo(Map.of("card_a", YearMonth.of(2026, 11), "card_b", YearMonth.of(2026, 10)));
		// 층 안에서는 랭크 번호가 작은 쪽이 앞이다 — 실제 월 값이 아니라 랭크로 비교한다.
		// card_a 가 1등(랭크0)을 유지한 조합이, card_a 가 2등(랭크1)으로 양보한 조합보다 앞선다.
		assertThat(combos.get(1)).isEqualTo(Map.of("card_a", YearMonth.of(2026, 11), "card_b", YearMonth.of(2026, 2)));
		assertThat(combos.get(2)).isEqualTo(Map.of("card_a", YearMonth.of(2026, 9), "card_b", YearMonth.of(2026, 10)));
		assertThat(combos.get(3)).isEqualTo(Map.of("card_a", YearMonth.of(2026, 9), "card_b", YearMonth.of(2026, 2)));
	}

	@Test
	@DisplayName("같은 입력을 두 번 열거해도 완전히 같은 순서가 나온다 (결정론, NFR-002)")
	void isDeterministicAcrossRuns() {
		var ranked = Map.of(
				"card_a", List.of(YearMonth.of(2026, 1), YearMonth.of(2026, 2), YearMonth.of(2026, 3)),
				"card_b", List.of(YearMonth.of(2026, 6), YearMonth.of(2026, 7), YearMonth.of(2026, 8)),
				"card_c", List.of(YearMonth.of(2026, 4)));

		var first = collect(ranked);
		var second = collect(ranked);

		assertThat(first).isEqualTo(second);
		assertThat(first).hasSize(9);
	}

	@Test
	@DisplayName("카드의 허용월 목록이 비어 있으면 거부한다")
	void rejectsEmptyMonthList() {
		var ranked = Map.of("card_a", List.<YearMonth>of());

		assertThatThrownBy(() -> collect(ranked))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("입력이 비어 있으면 빈 스트림을 반환한다")
	void emptyInputYieldsEmptyStream() {
		assertThat(collect(Map.of())).isEmpty();
	}

	/** 테스트 편의 — 콜백으로 밀려오는 조합을 순서대로 모은다. 프로덕션은 모으지 않는다. */
	private static java.util.List<Map<String, YearMonth>> collect(Map<String, List<YearMonth>> ranked) {
		var out = new java.util.ArrayList<Map<String, YearMonth>>();
		RankSumEnumerator.forEach(ranked, combo -> {
			out.add(combo);
			return true;
		});
		return out;
	}
}
