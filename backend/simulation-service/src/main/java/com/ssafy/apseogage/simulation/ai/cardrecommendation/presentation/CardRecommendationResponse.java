package com.ssafy.apseogage.simulation.ai.cardrecommendation.presentation;

import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.CardRecommendation;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.RecommendationBasis;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.RecommendationSuggestion;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * {@code CARD-10} 응답 본문.
 *
 * <p><b>{@code context} 는 확인된 근거가 있을 때만 채운다.</b> Twin 을 조회하지 못했으면
 * {@code null} 이다 — 현재 시각이나 요청에서 온 {@code twinVersion} 을 채우면 검증되지
 * 않은 값이 근거 시점으로 표시된다. 요청값은 우리가 확인한 것이 아니라 사용자가 보낸 것이다.
 *
 * <p>이 구분이 {@code UNAVAILABLE} 두 경우를 가른다 — {@code context} 가 있으면 매장
 * 기준은 확인됐고 AI 만 실패한 것, {@code null} 이면 기준 자체를 확인하지 못한 것이다.
 *
 * <p><b>{@code suggestionId} 는 서버가 채운다.</b> 모델이 식별자를 만들면 없는 자료를
 * 가리키는 값이 나온다. 응답 안에서만 쓰는 값이라 저장 승인 토큰이 아니다.
 */
public record CardRecommendationResponse(
	String status,
	Context context,
	List<Suggestion> suggestions,
	List<String> limitations) {

	/** 응답 근거 시점. 확인하지 못했으면 이 객체가 없다. */
	public record Context(int twinVersion, String dataAsOf) {
	}

	public record Suggestion(
		String suggestionId,
		String title,
		String reason,
		String effectType,
		String direction,
		String rateBasis,
		List<SourceRef> sourceRefs,
		List<String> limitations) {
	}

	/** 출처. <b>서버가 조립한다</b> — AI 는 키를 고르기만 한다 (`BR-042`). */
	public record SourceRef(String type, String referenceId, String label, String asOf) {
	}

	public static CardRecommendationResponse from(CardRecommendation result) {
		Context context = result.basis() == null ? null : context(result.basis());
		if (!result.available()) {
			return new CardRecommendationResponse(
				"UNAVAILABLE", context, List.of(), result.limitations());
		}

		AtomicInteger sequence = new AtomicInteger(1);
		List<Suggestion> suggestions = result.suggestions().stream()
			.map(s -> suggestion(s, sequence.getAndIncrement(), result.basis()))
			.toList();

		return new CardRecommendationResponse(
			"AVAILABLE", context, suggestions, result.limitations());
	}

	private static Context context(RecommendationBasis basis) {
		return new Context(basis.twinVersion(), basis.dataAsOf().toString());
	}

	private static Suggestion suggestion(
			RecommendationSuggestion source, int sequence, RecommendationBasis basis) {

		return new Suggestion(
			"suggestion_" + String.format("%02d", sequence),
			source.title(),
			source.reason(),
			source.effectType(),
			source.direction(),
			source.rateBasis(),
			List.of(SourceRefs.of(source.sourceKey(), basis)),
			source.limitations());
	}
}
