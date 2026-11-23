package com.ssafy.apseogage.simulation.optimization.domain;

import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * (카드 × 허용월) 점수를 AI-003 Track B로 보낼 0~100 정수로 정규화한다(AI-003,
 * Spec 2026-09-14-ai003-track-b-search-reduction §구현범위 7).
 *
 * <p><b>원 단위 금액을 이 경계 밖으로 내보내지 않는다</b>(NFR-034). {@link CardMonthScore}는
 * 잔액·목표 미달액을 원 단위로 담고 있고, 이 클래스가 그것을 사전식 순위로 줄 세운 뒤
 * 정수 하나로 뭉갠다 — 되돌릴 수 없는 변환이다.
 *
 * <p>사전식이며 가중합이 아니다(BR-040, {@code docs/open-questions.md} OQ-045 §"카드×허용월
 * 점수 기준"). {@code KEEP_RESERVE}: 미달 금액 asc(좋음) -&gt; 미달 월 수 asc -&gt; 최저 잔액
 * desc. {@code MAX_REVENUE}: OQ-036(엔진이 매출·운영손익을 만들지 않음)으로 실질 기준은 최저
 * 잔액 desc 하나뿐이다 — {@link LexicographicRanking#rankMaxRevenue}가 3순위로 쓰는 값과 같다.
 *
 * <p>평가 불가({@link CardMonthScore#evaluable()}{@code =false})는 항상 최하위로 보낸다 — 정보가
 * 없다는 뜻이지 0점이 아니다(BR-007). 동점은 카드ID -&gt; 월 오름차순으로 확정해 같은 입력이면
 * 항상 같은 점수가 나온다(NFR-002).
 */
public final class CardMonthScoreNormalizer {

	private CardMonthScoreNormalizer() {
	}

	private record Key(String cardId, YearMonth month) {
	}

	/**
	 * @param scoresByCard {@code OptimizationJobExecutor}가 산정한 (카드, 월) 단독 배치 점수.
	 *     잠긴 카드는 포함하지 않는다 — AI가 건드릴 수 없는 카드는 애초에 보내지 않는다
	 * @return 같은 키 집합으로 0~100 정수 점수를 담은 맵. 입력이 비어 있으면 빈 맵
	 */
	public static Map<String, Map<YearMonth, Integer>> normalize(
			Map<String, Map<YearMonth, CardMonthScore>> scoresByCard,
			OperatingPolicy.ProfileType profileType) {

		record Entry(Key key, CardMonthScore score) {
		}

		List<Entry> entries = new ArrayList<>();
		for (Map.Entry<String, Map<YearMonth, CardMonthScore>> card : scoresByCard.entrySet()) {
			for (Map.Entry<YearMonth, CardMonthScore> month : card.getValue().entrySet()) {
				entries.add(new Entry(new Key(card.getKey(), month.getKey()), month.getValue()));
			}
		}
		if (entries.isEmpty()) {
			return Map.of();
		}

		Comparator<Entry> byRank = profileType == OperatingPolicy.ProfileType.KEEP_RESERVE
				? Comparator
						.<Entry>comparingInt(e -> e.score().evaluable() ? 0 : 1) // 평가 가능 먼저
						.thenComparing(e -> e.score().evaluable() ? e.score().shortfallTotal() : Money.ZERO)
						.thenComparingInt(e -> e.score().shortfallMonthCount())
						.thenComparing(e -> e.score().minimumCashBuffer(), Comparator.reverseOrder())
				: Comparator
						.<Entry>comparingInt(e -> e.score().evaluable() ? 0 : 1)
						.thenComparing(e -> e.score().minimumCashBuffer(), Comparator.reverseOrder());

		entries.sort(byRank
				.thenComparing(e -> e.key().cardId())
				.thenComparing(e -> e.key().month()));

		int n = entries.size();
		Map<String, Map<YearMonth, Integer>> result = new LinkedHashMap<>();
		for (int rank = 0; rank < n; rank++) {
			Key key = entries.get(rank).key();
			int normalized = n == 1 ? 100 : (int) Math.round(100.0 * (n - 1 - rank) / (n - 1));
			result.computeIfAbsent(key.cardId(), k -> new LinkedHashMap<>()).put(key.month(), normalized);
		}
		return result;
	}
}
