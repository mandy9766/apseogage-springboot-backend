package com.ssafy.apseogage.simulation.optimization.domain;

import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * (카드 × 허용월) 단독 점수로 정렬된 월 목록을 받아, "얼마나 양보했는가"의 합(랭크 합)이
 * 작은 층부터 결정론적으로 열거한다(BE-033 Spec §구현범위 3).
 *
 * <p>각 카드의 허용월은 이미 점수 내림차순으로 정렬돼 들어온다 — index 0이 그 카드의
 * 최선안이고, index가 커질수록 그 카드 입장에서는 양보한 안이다. 이 클래스는 그 순서만
 * 신뢰하며 점수 자체를 다시 보지 않는다(재계산하지 않는다).
 *
 * <p>60초 예산에 잘려도 "각 카드 최선안에서 k칸 이내로 양보한 조합은 전부 봤다"가 성립하도록
 * 한다 — 무작위 순회(옛 프로토타입 {@code Math.random()} 400회 시행)를 쓰지 않는다(NFR-002).
 *
 * <p><b>조합을 모아두지 않고 하나씩 밀어낸다.</b> 예전에는 층 하나를 {@code List}로 만들어
 * 실제 월 순서로 정렬해 돌려줬는데, 층 하나가 통째로 메모리에 올라갔다 — 2026-09-18 실측에서
 * 카드 12장 × 허용월 4개(전체 1,677만 조합)의 가장 큰 층이 <b>170만 조합 ≈ 1GB</b>였고
 * {@code OutOfMemoryError} 로 죽었다. 지금은 재귀가 랭크 사전식으로 곧바로 뱉으므로 정렬이
 * 필요 없고, 살아 있는 객체는 {@code int[카드수]} 하나와 지금 넘겨주는 조합 하나뿐이다.
 *
 * <p><b>층 내부 순서가 그때 바뀌었다.</b> 예전에는 카드 ID 오름차순으로 실제 월을 비교해
 * 이른 월을 앞에 뒀고, 지금은 랭크 번호가 작은 쪽을 앞에 둔다. 층 순서(랭크합 오름차순)와
 * 조합 집합과 결정론은 그대로다. 예산이 모자라 중간에 끊겼을 때 어디까지 평가했는지는
 * 달라질 수 있다 — {@code BEST_SO_FAR} 결과가 예전과 다를 수 있다는 뜻이다.
 */
public final class RankSumEnumerator {

	private RankSumEnumerator() {
	}

	/** 조합 하나를 받는다. {@code false} 를 돌려주면 열거를 즉시 전부 멈춘다(예산 소진·취소). */
	@FunctionalInterface
	public interface Sink {
		boolean accept(Map<String, YearMonth> assignment);
	}

	/**
	 * 랭크합이 작은 층부터, 층 안에서는 랭크 사전식으로 조합을 하나씩 {@code sink} 에 넘긴다.
	 *
	 * @param rankedMonthsByCard 카드 ID -> 점수 내림차순 정렬된 허용월 목록. 잠긴 카드나
	 *     {@code USER_SELECTED} 카드는 크기 1(그 고정 월)로 넣는다 — 랭크합에 기여하지 않는다(BR-041)
	 * @param sink 조합 소비자. {@code false} 를 돌려주면 즉시 중단한다
	 */
	public static void forEach(Map<String, List<YearMonth>> rankedMonthsByCard, Sink sink) {
		Objects.requireNonNull(rankedMonthsByCard, "rankedMonthsByCard");
		Objects.requireNonNull(sink, "sink");
		if (rankedMonthsByCard.isEmpty()) {
			return;
		}
		List<String> cardIds = rankedMonthsByCard.keySet().stream().sorted().toList();
		int size = cardIds.size();
		List<List<YearMonth>> months = new java.util.ArrayList<>(size);
		for (String cardId : cardIds) {
			List<YearMonth> list = rankedMonthsByCard.get(cardId);
			if (list == null || list.isEmpty()) {
				throw new IllegalArgumentException("카드 " + cardId + " 의 허용월 목록이 비어 있다");
			}
			months.add(list);
		}

		// suffixMax[i] = i번째 이후 카드들이 흡수할 수 있는 랭크합의 최대치.
		// 남은 예산이 이보다 크면 그 가지는 층을 채울 수 없다 — 파고들 이유가 없다.
		int[] suffixMax = new int[size + 1];
		for (int i = size - 1; i >= 0; i--) {
			suffixMax[i] = suffixMax[i + 1] + months.get(i).size() - 1;
		}

		int[] ranks = new int[size];
		for (int layer = 0; layer <= suffixMax[0]; layer++) {
			if (!emit(cardIds, months, suffixMax, 0, layer, ranks, sink)) {
				return;
			}
		}
	}

	/** @return {@code false} 면 호출자가 즉시 중단해야 한다 */
	private static boolean emit(
			List<String> cardIds,
			List<List<YearMonth>> months,
			int[] suffixMax,
			int index,
			int remaining,
			int[] ranks,
			Sink sink) {
		if (index == cardIds.size()) {
			if (remaining != 0) {
				return true;
			}
			Map<String, YearMonth> combo = new LinkedHashMap<>();
			for (int i = 0; i < cardIds.size(); i++) {
				combo.put(cardIds.get(i), months.get(i).get(ranks[i]));
			}
			return sink.accept(combo);
		}
		if (remaining > suffixMax[index]) {
			return true; // 남은 카드로는 이 예산을 다 쓸 수 없다
		}
		int here = Math.min(remaining, months.get(index).size() - 1);
		for (int rank = 0; rank <= here; rank++) {
			ranks[index] = rank;
			if (!emit(cardIds, months, suffixMax, index + 1, remaining - rank, ranks, sink)) {
				return false;
			}
		}
		return true;
	}
}
