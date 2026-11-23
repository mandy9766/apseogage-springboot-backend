package com.ssafy.apseogage.simulation.run.domain;

/**
 * 실행 단계 (FR-JOB-004). QUEUED 에서는 단계가 없다(null).
 *
 * <p>계약 문서의 {@code stage} 는 JOB-01 응답의 기존 {@code phase} 필드다 (OQ-018) —
 * 같은 개념의 필드를 두 개 만들지 않는다.
 */
public enum JobStage {
	/** Twin 조회·입력 검증. 건수 개념이 없다. */
	PREPARING,
	/**
	 * {@code OPTIMIZATION} Track B가 AI-I04로 탐색공간을 줄이는 동안(AI-012,
	 * Spec 2026-09-15-ai012-reduction-progress-streaming). 단위는 {@code ROUND}.
	 * AI Service 미연동·장애면 이 단계 없이 곧장 {@code CALCULATING}으로 간다.
	 */
	REDUCING,
	/** Engine 실행. 단위는 PERIOD 또는 CANDIDATE. */
	CALCULATING,
	/** 결과 저장. 단위는 RESULT 0/1. */
	SAVING
}
