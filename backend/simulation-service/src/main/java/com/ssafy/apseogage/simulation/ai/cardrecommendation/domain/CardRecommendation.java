package com.ssafy.apseogage.simulation.ai.cardrecommendation.domain;

import java.util.List;
import java.util.Objects;

/**
 * 정성 추천 판정 결과 ({@code CARD-10}).
 *
 * <p>공개 계약의 {@code status} 는 {@code AVAILABLE}/{@code UNAVAILABLE} 둘이다.
 * {@code CARD-09} 처럼 내부 3상태를 따로 두지 않는다 — 이쪽은 폐기 사유가 여러 갈래라
 * 상태 하나로 줄이면 뜻이 흐려진다. 대신 <b>사유를 로그에 다른 메시지로</b> 남긴다
 * ({@code FR-AI-015}).
 *
 * <p><b>{@code basis} 가 {@code null} 인 {@code UNAVAILABLE} 과 채워진 {@code UNAVAILABLE}
 * 은 다른 상황이다.</b> 전자는 매장 기준 자체를 확인하지 못한 것이고, 후자는 기준은
 * 확인됐고 AI 만 실패한 것이다. 화면이 다르게 안내할 수 있다.
 *
 * @param available   추천을 보여줄 수 있는가
 * @param basis       확인된 근거 시점. 확인하지 못했으면 {@code null}
 * @param suggestions 추천 목록. {@code available} 이 아니면 비어 있다
 * @param limitations 전체 한계 문구. <b>서버가 만든다</b>
 */
public record CardRecommendation(
	boolean available,
	RecommendationBasis basis,
	List<RecommendationSuggestion> suggestions,
	List<String> limitations) {

	public CardRecommendation {
		suggestions = List.copyOf(Objects.requireNonNullElse(suggestions, List.<RecommendationSuggestion>of()));
		limitations = List.copyOf(Objects.requireNonNullElse(limitations, List.<String>of()));
	}

	/** 추천을 보여줄 수 없다. 근거 시점은 확인한 만큼만 싣는다. */
	public static CardRecommendation unavailable(RecommendationBasis basis, String reason) {
		return new CardRecommendation(false, basis, List.of(), List.of(reason));
	}

	public static CardRecommendation available(
			RecommendationBasis basis,
			List<RecommendationSuggestion> suggestions,
			List<String> limitations) {
		return new CardRecommendation(true, basis, suggestions, limitations);
	}
}
