package com.ssafy.apseogage.financial.pattern.domain;

/**
 * 분류를 누가 정했는가 (FR-NORM-008, BR-004).
 *
 * <p>{@code recurring_pattern.category_source} 이고 {@code REC-01} 응답의
 * {@code classificationSource} 다.
 *
 * <p>우선순위는 <b>사용자 확정 &gt; Rule &gt; AI</b> 다. 재동기화나 재탐지가
 * {@link #USER_INPUT} 을 덮으면 BR-004 위반이다.
 *
 * <p>이 값이 {@code NOT NULL} 로 성립하는 이유는 층 순서다. 행을 만드는 것은 결정론
 * 계층이고 Rule 은 <i>"일치 항목 없음"</i> 까지 포함해 <b>항상</b> 판정을 낸다. AI 는
 * 이미 있는 행을 갱신할 뿐이므로 출처가 빈 행이 생기는 창이 없다. "AI 판정을 아직 못
 * 받았다" 는 중간 상태는 {@link ReviewReason} 이 표현한다.
 */
public enum ClassificationSource {

	/** 사용자가 직접 확정했다. Rule·AI 판정으로 덮지 않는다. */
	USER_INPUT,

	/** 상대방·적요 규칙이 판정했다. 사용자가 만든 규칙도 여기에 든다. */
	MERCHANT_RULE,

	/** AI 가 의미를 해석했다 (AI-007). 이 작업 범위가 아니다. */
	AI_INTERPRETED
}
