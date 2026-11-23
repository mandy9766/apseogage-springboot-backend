package com.ssafy.apseogage.simulation.ai.cardrecommendation.presentation;

import com.ssafy.apseogage.simulation.ai.cardrecommendation.application.RecommendationSourceKeys;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.RecommendationBasis;
import java.util.Map;

/**
 * AI 가 <b>고른</b> 출처 키를 서버가 메타데이터로 채운다 (`BR-042`).
 *
 * <p>모델이 출처를 자유 텍스트로 쓰게 두면 없는 자료를 지어내거나 <b>일반 가설을 매장
 * 데이터로 확인된 사실처럼</b> 표시한다. 그래서 모델은 키만 고르고 {@code referenceId}·
 * {@code label}·{@code asOf} 는 여기서 채운다.
 *
 * <p><b>{@code asOf} 는 매장 근거일 때만 있다.</b> 프리셋과 일반 가설은 Twin 시점과
 * 무관하다 — 거기 조회 시각을 붙이면 관찰된 사실처럼 보인다.
 */
final class SourceRefs {

	private SourceRefs() {
	}

	/** 관찰 사실 키의 한국어 라벨. 모르는 키는 여기 없으므로 검증에서 이미 걸린다. */
	private static final Map<String, String> FACT_LABEL = Map.of(
		"HAS_SETTLEMENT_FLOW", "이 가게의 카드·배달 정산 흐름",
		"HAS_RECURRING_OUTFLOW", "이 가게의 매달 고정 지출",
		"HAS_RECURRING_INFLOW", "이 가게의 매달 고정 수입");

	static CardRecommendationResponse.SourceRef of(String key, RecommendationBasis basis) {
		if (RecommendationSourceKeys.PRESET.equals(key)) {
			return new CardRecommendationResponse.SourceRef(
				"PRESET", null, "고른 카드의 일반적 가설", null);
		}
		if (RecommendationSourceKeys.isStoreTwin(key)) {
			String fact = key.substring("STORE_TWIN:".length());
			return new CardRecommendationResponse.SourceRef(
				"STORE",
				fact,
				FACT_LABEL.getOrDefault(fact, "이 가게에서 관찰된 흐름"),
				basis == null ? null : basis.dataAsOf().toString());
		}
		// 매장 데이터에 기대지 않는다. 시점을 붙이지 않는 이유가 그것이다.
		return new CardRecommendationResponse.SourceRef(
			"GENERAL", null, "일반적인 가설", null);
	}
}
