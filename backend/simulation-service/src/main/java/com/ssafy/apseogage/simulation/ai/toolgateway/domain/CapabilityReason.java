package com.ssafy.apseogage.simulation.ai.toolgateway.domain;

/**
 * 기능을 쓸 수 없는 이유 (AI-10 {@code capabilities[].reasonCode}).
 *
 * <p>계약이 값을 6개로 못박았다. 임의로 늘리지 않는다 — 프런트가 이 값으로 안내 문구를
 * 분기하므로 모르는 값이 오면 표시할 수 없다.
 *
 * <p>{@code UNAVAILABLE} 하나로 뭉치지 않는 이유: 사용자가 할 수 있는 행동이 다르다.
 * 동의가 없으면 다시 허용하면 되고, 미연동이면 기다려야 하고, 연결이 끊겼으면
 * 연결 센터로 가야 한다.
 */
public enum CapabilityReason {

	/** 외부 자료 사용에 동의하지 않았다. 다음 질문에서 다시 선택할 수 있다. */
	EXTERNAL_SOURCE_CONSENT_REQUIRED,

	/** 해당 연동이 아직 구현되지 않았다. */
	CAPABILITY_NOT_INTEGRATED,

	/** 연동은 됐지만 조회 결과가 없다. */
	NO_DATA_AVAILABLE,

	/** 데이터 소스 연결이 해제됐다. */
	DATA_SOURCE_DISCONNECTED,

	/** 자료가 기준 시점보다 오래됐다. */
	DATA_STALE,

	/** 외부 제공 기관이 응답하지 않는다. */
	EXTERNAL_PROVIDER_UNAVAILABLE
}
