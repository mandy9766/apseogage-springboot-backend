package com.ssafy.apseogage.simulation.ai.cardrecommendation.application;

import java.util.ArrayList;
import java.util.List;

/**
 * AI 가 고를 수 있는 출처 키를 서버가 조립한다 (`BR-042`).
 *
 * <p><b>키를 하나만 두면 일반 가설에 매장 근거가 붙는다.</b> "카드 정산 흐름이 있음" 은
 * 관찰된 사실이지만 "광고로 신규 고객이 늘 것" 의 증거가 아니다. 그런데 둘 다
 * {@code STORE_TWIN} 이면 검증이 구분하지 못한다.
 *
 * <p>그래서 <b>실제로 전달한 관찰 사실마다 키를 만든다.</b> 전달하지 않은 사실의 키는
 * 목록에 없고, 없는 키를 고르면 응답 전체가 폐기된다.
 */
public final class RecommendationSourceKeys {

	private RecommendationSourceKeys() {
	}

	public static final String PRESET = "PRESET";

	/** 매장 데이터에 기대지 않는 추천이 고를 키. */
	public static final String GENERAL_HYPOTHESIS = "GENERAL_HYPOTHESIS";

	private static final String STORE_TWIN_PREFIX = "STORE_TWIN:";

	public static String storeTwin(String fact) {
		return STORE_TWIN_PREFIX + fact;
	}

	public static boolean isStoreTwin(String key) {
		return key != null && key.startsWith(STORE_TWIN_PREFIX);
	}

	/**
	 * 이 요청에서 고를 수 있는 키 전부.
	 *
	 * @param hasPreset 프리셋을 고른 요청인가
	 * @param twinFacts 실제로 전달한 관찰 사실. 비어 있으면 매장 근거 키가 없다
	 */
	public static List<String> allowed(boolean hasPreset, List<String> twinFacts) {
		List<String> keys = new ArrayList<>();
		if (hasPreset) {
			keys.add(PRESET);
		}
		for (String fact : twinFacts) {
			keys.add(storeTwin(fact));
		}
		// 기댈 사실이 없어도 추천은 만들 수 있다 — 일반 가설로만 표시된다.
		keys.add(GENERAL_HYPOTHESIS);
		return List.copyOf(keys);
	}
}
