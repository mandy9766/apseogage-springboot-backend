package com.ssafy.apseogage.simulation.ai.cardrecommendation.domain;

import java.util.List;
import java.util.Objects;

/**
 * 정성 추천 하나.
 *
 * <p><b>숫자 필드가 없다.</b> 담을 자리가 없으면 모델이 거기 숫자를 넣을 수 없다. 다만
 * 자유 텍스트({@code title}·{@code reason}·{@code limitations})에는 섞여 들어올 수 있고,
 * 그것은 {@code RecommendationTextGuard} 가 막는다 — <b>필드가 없다는 사실만으로 안전이
 * 보장되지 않는다.</b>
 *
 * @param title       무엇이 달라질 수 있는지
 * @param reason      왜 그럴 수 있는지
 * @param effectType  고르면 열릴 효과 입력 폼의 종류
 * @param direction   {@code INCREASE} / {@code DECREASE}
 * @param rateBasis   비율 분모 또는 {@code null}
 * @param sourceKey   AI 가 <b>고른</b> 출처 키. 허용 목록 안이어야 한다
 * @param limitations 이 추천의 한계
 */
public record RecommendationSuggestion(
	String title,
	String reason,
	String effectType,
	String direction,
	String rateBasis,
	String sourceKey,
	List<String> limitations) {

	public RecommendationSuggestion {
		limitations = List.copyOf(Objects.requireNonNullElse(limitations, List.<String>of()));
	}

	/** 검증 대상 문자열 전부. 한계 문구까지 포함한다 — 거기에도 숫자가 섞일 수 있다. */
	public List<String> allText() {
		return java.util.stream.Stream.concat(
						java.util.stream.Stream.of(title, reason),
						limitations.stream())
				.filter(s -> s != null && !s.isBlank())
				.toList();
	}
}
