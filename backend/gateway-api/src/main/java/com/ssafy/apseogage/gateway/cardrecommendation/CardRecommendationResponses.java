package com.ssafy.apseogage.gateway.cardrecommendation;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * {@code CARD-10} 공개 계약의 요청·응답 모양.
 *
 * <p>Simulation 내부 계약({@code SIM-I05})과 같은 필드를 다시 선언한다. 두 서비스가
 * 공유하는 모듈이 없어 이 저장소의 관례가 그렇다 — {@code CardImpactResponses} 도 같다.
 * 모양이 갈라지면 {@code CardRecommendationContractParityTest} 가 잡는다.
 *
 * <p><b>{@code value}·{@code durationMonths} 를 선언하지 않는 것은 Simulation 도 받지
 * 않기 때문이다.</b> 이 API 는 입력 <b>전</b> 후보 안내이고 추천에 숫자가 있으면 안 된다.
 * 여기서 받으면 상류로 흘러갈 경로가 생긴다.
 */
public final class CardRecommendationResponses {

	private CardRecommendationResponses() {
	}

	/**
	 * 확인된 직접 효과 하나. 효과 공통 계약의 <b>뜻만</b> 추린 부분집합이다.
	 *
	 * <p>클라이언트가 공통 계약의 전체 모양을 보내도 나머지 필드는 무시된다.
	 */
	@Schema(name = "CardRecommendationEffect")
	public record Effect(
		String effectType,
		String direction,
		String rateBasis) {
	}

	/** 아직 값을 입력하지 않은 카드. */
	@Schema(name = "CardRecommendationRequest")
	public record Request(
		String presetId,
		String customTitle,
		List<Effect> directEffects,
		Integer twinVersion,
		Boolean useExternalContext) {
	}

	/**
	 * 응답 근거 시점.
	 *
	 * <p><b>확인된 근거가 있을 때만 있다.</b> 매장 Twin 을 조회하지 못했으면 응답에서
	 * 이 객체가 빠진다 — 요청에서 온 {@code twinVersion} 이나 현재 시각을 채우면 검증되지
	 * 않은 값이 근거 시점으로 표시된다.
	 */
	@Schema(name = "CardRecommendationContext")
	public record Context(
		Integer twinVersion,
		String dataAsOf) {
	}

	/**
	 * 출처.
	 *
	 * <p><b>서버가 조립한다</b> ({@code BR-042}). AI 는 허용된 키를 고르기만 하고
	 * {@code referenceId}·{@code label}·{@code asOf} 는 서버가 채운다.
	 */
	@Schema(name = "CardRecommendationSourceRef")
	public record SourceRef(
		String type,
		String referenceId,
		String label,
		String asOf) {
	}

	/**
	 * 추천 하나.
	 *
	 * <p>{@code suggestionId} 는 응답 안에서만 쓰는 값이다 — 카드 ID 가 아니고 저장 승인
	 * 토큰도 아니다. 고른다고 {@code confirmedByUser} 가 되지 않는다.
	 *
	 * <p><b>수치 필드가 없다.</b> 값·기간·분모는 사용자가 효과 폼에서 직접 입력한다.
	 */
	@Schema(name = "CardRecommendationSuggestion")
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

	/**
	 * 추천 결과.
	 *
	 * <p>{@code status} 는 {@code AVAILABLE} 또는 {@code UNAVAILABLE} 이다. AI 장애·
	 * 타임아웃·검증 실패는 모두 {@code 200} + {@code UNAVAILABLE} + 빈 {@code suggestions}
	 * 다 — 화면은 직접 입력 경로를 그대로 유지한다 ({@code FR-AI-013}).
	 *
	 * <p><b>{@code UNAVAILABLE} 두 경우를 {@code context} 가 가른다.</b> 있으면 매장
	 * 기준은 확인됐고 AI 만 실패한 것, 없으면 기준 자체를 확인하지 못한 것이다. 화면은
	 * 전자에 "잠시 후 다시", 후자에 "매장 연결을 확인하세요" 를 안내할 수 있다.
	 */
	@Schema(name = "CardRecommendationResponse")
	public record Recommendation(
		String status,
		Context context,
		List<Suggestion> suggestions,
		List<String> limitations) {
	}
}
