package com.ssafy.apseogage.simulation.run.domain;

/**
 * 진행 건수의 단위 (FR-JOB-004, 계약 §JOB-01 진행 정보).
 *
 * <p>{@code processedCount=40} 만으로는 프론트가 40일인지 40개 후보인지 모른다.
 * 단계가 바뀌면 단위도 바뀐다 — CALCULATING 은 PERIOD/CANDIDATE, SAVING 은 RESULT 0/1.
 *
 * <p><b>여기에 값을 더하면 Migration 도 함께 필요하다.</b> {@code simulation_job.unit} 에는
 * {@code simulation_job_unit_ck} CHECK 제약이 걸려 있어 목록에 없는 값은 저장이 거부된다.
 * 진행 갱신 실패는 호출자가 삼키므로 <b>Job 은 성공하는데 단계만 안 나타나는</b> 형태로
 * 조용히 죽는다 — AI-012 의 {@code ROUND} 가 실제로 그렇게 새어 나갔다(V19 에서 바로잡음).
 */
public enum ProgressUnit {
	/** Simulation·재평가 — 계산한 기간 구간 수 (일 30 + 월 12). */
	PERIOD,
	/** Optimization — 평가한 후보 수. */
	CANDIDATE,
	/** 저장 단계 — 0/1 → 1/1. */
	RESULT,
	/** {@code REDUCING} 단계 — 끝난 축소 라운드 수 (AI-012, 최대 3). */
	ROUND
}
