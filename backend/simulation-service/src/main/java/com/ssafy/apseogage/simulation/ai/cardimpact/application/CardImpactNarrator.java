package com.ssafy.apseogage.simulation.ai.cardimpact.application;

import com.ssafy.apseogage.simulation.ai.cardimpact.domain.CardSafeContext;
import com.ssafy.apseogage.simulation.ai.summary.domain.GeneratedSummary;

/**
 * 카드 입력을 문장으로 만드는 경계 (`AI-002`).
 *
 * <p><b>인터페이스로 두는 이유는 장애 격리다.</b> 구현체가 없으면 요약은
 * {@code UNAVAILABLE} 이 되고 카드 저장·Simulation 경로는 그대로 열려 있다
 * ({@code FR-AI-013}). AI 를 필수 경로에 넣지 않는다.
 *
 * <p>구현체가 없을 때 가짜 문장을 만드는 기본 빈을 두지 않는다 — 운영에 배포되면
 * 지어낸 설명이 사용자에게 나간다. {@code ExplanationNarrator} 와 같은 판단이다.
 *
 * <p>돌려주는 것은 <b>초안</b>이다. 검증되지 않았다 — 판정은
 * {@code SummaryVerifier} 와 {@code SafetyPolicyGuard} 가 한다. AI 가 자기 응답을
 * 스스로 통과시킬 수 없어야 한다.
 */
public interface CardImpactNarrator {

	/**
	 * 카드 입력을 설명하는 문장 초안을 만든다.
	 *
	 * @param safe 외부로 나갈 수 있는 유일한 입력
	 * @return 검증되지 않은 초안. 만들지 못했으면 예외를 던지거나 빈 초안을 돌려준다
	 */
	GeneratedSummary narrate(CardSafeContext safe);
}
