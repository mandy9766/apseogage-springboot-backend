package com.ssafy.apseogage.financial.pattern.domain;

/**
 * 반복 후보의 확인 상태 (FR-NORM-006, CLAUDE.md §14).
 *
 * <p>{@code recurring_pattern.pattern_status} 의 값이다.
 *
 * <p><b>자동 탐지 결과를 사용자 확인 없이 {@link #CONFIRMED} 로 올리지 않는다</b>
 * ({@code pattern/README.md}). 탐지가 만드는 것은 항상 {@link #DETECTED} 이며, 나머지
 * 셋은 {@code REC-02}·{@code REC-03} 에서 사용자가 만든다.
 */
public enum PatternStatus {

	/** 탐지했고 사용자가 아직 보지 않았다. 탐지가 만드는 유일한 값이다. */
	DETECTED,

	/** 사용자가 제시된 내용 그대로 확정했다. */
	CONFIRMED,

	/** 사용자가 분류·금액·주기 중 무언가를 고쳐 확정했다. */
	MODIFIED,

	/** 사용자가 반복이 아니라고 판단해 제외했다. 과거 거래는 지우지 않는다 (BR-029). */
	EXCLUDED
}
