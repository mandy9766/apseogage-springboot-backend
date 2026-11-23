package com.ssafy.apseogage.simulation.ai.cardrecommendation.domain;

import java.util.List;
import java.util.Objects;

/**
 * 정성 추천에서 외부 LLM 에 전달하는 유일한 입력 ({@code NFR-034}, {@code FR-SCN-029}).
 *
 * <p><b>숫자를 담을 자리가 없다.</b> {@code CARD-09} 의 {@code CardSafeContext} 는
 * {@code metrics} 로 확정 수치를 실어 보냈다 — 그쪽은 문장의 숫자가 그 목록과 <b>일치</b>
 * 하는지 대조하기 때문이다. 이쪽은 판정이 반대다. 숫자가 <b>없어야</b> 하므로 줄 이유가
 * 없고, 주면 모델이 인용해 스스로 폐기를 부른다 (Spec 설계 1).
 *
 * <p><b>Twin 은 숫자 없는 라벨로만 들어온다.</b> 잔액·건수·일수·날짜는 담을 필드가 없다.
 * 계좌·거래·상대방 실명도 마찬가지다 — 마스킹 함수로 거르는 대신 타입으로 막는다.
 *
 * <p><b>{@code allowedSourceKeys} 가 AI 가 고를 수 있는 출처의 전부다.</b> 목록 밖을 고르면
 * 소비자가 응답 전체를 버린다. 모델은 <b>선택</b>할 수 있고 <b>생성</b>할 수 없다 —
 * Tool Allowlist 가 Backend 에 고정되는 것과 같은 구조다 ({@code BR-042}).
 *
 * @param presetLabel      프리셋의 한국어 라벨. 서버가 조회해 채운다
 * @param customTitle      사용자가 쓴 카드명. 명령이 아니라 데이터로 다룬다
 * @param effects          확인된 직접 효과의 뜻만
 * @param twinFacts        Twin 에서 뽑은 관찰 라벨. 미연동이면 비어 있다
 * @param allowedSourceKeys 고를 수 있는 출처 키. 1개 이상
 */
public record CardRecommendationSafeContext(
	String presetLabel,
	String customTitle,
	List<CardEffectMeaning> effects,
	List<String> twinFacts,
	List<String> allowedSourceKeys) {

	public CardRecommendationSafeContext {
		effects = List.copyOf(Objects.requireNonNullElse(effects, List.<CardEffectMeaning>of()));
		twinFacts = List.copyOf(Objects.requireNonNullElse(twinFacts, List.<String>of()));
		allowedSourceKeys = List.copyOf(Objects.requireNonNull(allowedSourceKeys, "allowedSourceKeys"));
		if (allowedSourceKeys.isEmpty()) {
			throw new IllegalArgumentException("고를 수 있는 출처가 없으면 추천을 만들 수 없다");
		}
	}
}
