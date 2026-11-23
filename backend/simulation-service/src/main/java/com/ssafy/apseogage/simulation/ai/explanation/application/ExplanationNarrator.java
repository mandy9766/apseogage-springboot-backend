package com.ssafy.apseogage.simulation.ai.explanation.application;

import com.ssafy.apseogage.simulation.ai.explanation.domain.ExplanationSafeContext;

/**
 * 확정 수치를 문장으로 바꾸는 지점 ({@code AI-I02}, {@code purpose=RESULT_EXPLANATION}).
 *
 * <p><b>포트로 두는 이유.</b> 구현체가 없으면 {@code UNAVAILABLE} 로 정직하게 응답하고
 * 수치는 그대로 내보낸다 ({@code FR-AI-013}). Fake 를 기본 빈으로 두면 운영에 배포됐을
 * 때 가짜 설명이 사용자에게 나간다 — 사용자는 그걸 실제 분석으로 읽는다.
 * 진단 요약의 {@code SummaryGenerator} 와 같은 원칙이다.
 *
 * <p>구현체는 <b>숫자를 만들지 않는다.</b> Safe Context 의 값만 인용하고, 어긴 문장은
 * 뒤의 교차검증에서 버려진다 ({@code FR-AI-010}).
 */
public interface ExplanationNarrator {

	/**
	 * @param safe 인용 가능한 확정 수치·시점. 이 밖의 값은 전달되지 않는다
	 * @return 검증 전 초안
	 * @throws com.ssafy.apseogage.simulation.ai.summary.application.SummaryGenerationException
	 *         생성 실패. 호출자가 {@code UNAVAILABLE} 로 처리한다
	 */
	GeneratedExplanation narrate(ExplanationSafeContext safe);
}
