package com.ssafy.apseogage.simulation.ai.summary.domain;

/**
 * 진단 요약의 기간 ({@code AI-15} 의 {@code period}, OQ-065).
 *
 * <p>{@code MONTH} 는 돈 흐름 탭의 선택한 달, {@code YEAR} 는 요약 리포트 탭의 최근 1년
 * (Twin 분석 기간 12개월)이다. 검증 규칙은 둘이 같다 (FR-AI-022).
 */
public enum SummaryPeriod {
	MONTH,
	YEAR
}
