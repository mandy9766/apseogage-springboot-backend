package com.ssafy.apseogage.simulation.ai.cardrecommendation.application;

import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.CardRecommendationSafeContext;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.RecommendationSuggestion;
import java.util.List;

/**
 * 정성 추천 초안을 만드는 경계 (`AI-I05`).
 *
 * <p><b>인터페이스로 두는 이유는 장애 격리다.</b> 구현체가 없으면 추천은
 * {@code UNAVAILABLE} 이 되고 직접 입력·카드 저장·Simulation 경로는 그대로 열려 있다
 * ({@code FR-AI-013}). AI 를 필수 경로에 넣지 않는다.
 *
 * <p>구현체가 없을 때 가짜 추천을 만드는 기본 빈을 두지 않는다 — 운영에 배포되면 지어낸
 * 후보가 사용자에게 나간다.
 *
 * <p>돌려주는 것은 <b>초안</b>이다. 검증되지 않았다 — 정량 표현·지원 유형·출처 키·안전정책은
 * 서비스가 판정한다. AI 가 자기 응답을 스스로 통과시킬 수 없어야 한다.
 */
public interface RecommendationNarrator {

	/**
	 * 정성 추천 초안을 만든다.
	 *
	 * @param safe 외부로 나갈 수 있는 유일한 입력
	 * @return 검증되지 않은 초안. 만들지 못했으면 예외를 던지거나 빈 목록을 돌려준다
	 */
	List<RecommendationSuggestion> narrate(CardRecommendationSafeContext safe);
}
