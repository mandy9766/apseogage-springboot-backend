package com.ssafy.apseogage.simulation.run.domain;

/**
 * Job 상태 (CLAUDE.md §14).
 *
 * <p>전 계층에서 이 값만 쓴다. 화면·API·DB 가 다른 문자열을 쓰면 매핑 코드가 생기고
 * 그 매핑이 틀리면 사용자가 잘못된 상태를 본다.
 */
public enum JobStatus {
	QUEUED,
	RUNNING,
	SUCCEEDED,
	FAILED,
	CANCELLED
}
