package com.ssafy.apseogage.simulation.ai.toolgateway.domain;

/**
 * Tool 하나의 실행 결과 종류.
 *
 * <p><b>{@link #UNAVAILABLE} 과 {@link #FAILED} 를 합치지 않는다.</b>
 * 앞은 "원래 못 하는 것"이고 뒤는 "하려다 실패한 것"이다. 사용자에게 할 말이 다르고
 * 재시도 가능 여부도 다르다 (AI-12 {@code warnings[].retryable}).
 *
 * <p>어느 쪽이든 <b>전체 실패로 만들지 않는다.</b> AI-11 계약 — "외부 상권 Tool 만
 * 실패하고 내 가게·계획 근거로 답할 수 있으면 Job 을 실패시키지 않는다."
 */
public enum ToolOutcome {

	/** 조회에 성공했다. */
	SUCCEEDED,

	/** 미연동·미동의·연결 해제 등으로 호출하지 않았다. */
	UNAVAILABLE,

	/** 호출했지만 오류·Timeout 으로 결과를 얻지 못했다. */
	FAILED
}
