package com.ssafy.apseogage.simulation.ai.toolgateway.domain;

/**
 * 기능별 현재 가용 상태 (AI-10 {@code capabilities[].status}).
 *
 * <p>화면은 {@link #AVAILABLE} 인 기능만 추천 질문으로 노출한다.
 * 미연동 기능을 추천 질문에 띄우면 사용자가 물어본 뒤에 못 한다는 답을 듣는다.
 */
public enum CapabilityStatus {

	/** 지금 조회할 수 있다. */
	AVAILABLE,

	/** 조회는 되지만 자료가 오래됐거나 일부만 가능하다. 호출하되 경고를 남긴다. */
	DEGRADED,

	/** 미연동·자료 없음·연결 해제. 호출하지 않는다. */
	UNAVAILABLE,

	/** 사용자가 이 요청에서 외부 자료 사용을 허용하지 않았다. 호출하지 않는다. */
	DISABLED_BY_USER;

	/**
	 * 이 상태에서 Tool 을 실제로 호출해도 되는가.
	 *
	 * <p>{@link #DEGRADED} 는 호출한다 — 자료가 오래된 것과 없는 것은 다르다.
	 * 오래된 자료라도 기준 시점을 표시해 주는 편이 "답할 수 없다"보다 낫다 (FR-AI-018).
	 */
	public boolean callable() {
		return this == AVAILABLE || this == DEGRADED;
	}
}
