package com.ssafy.apseogage.simulation.ai.summary.domain;

/**
 * 지표 단위 (AI-15 응답의 {@code metrics[].unit}).
 *
 * <p>클라이언트가 이 값으로 렌더링 방식을 고른다. 본문 문장에서 숫자를 다시 파싱하지 않는다.
 */
public enum MetricUnit {

	/** 원 단위 정수 (FR-NORM-003). */
	KRW,

	/** 백분율. 소수점 첫째 자리까지 (금액이 아니므로 정수 규칙에 걸리지 않는다). */
	PERCENT,

	/** 건수. */
	COUNT,

	/** 일수. */
	DAYS
}
