package com.ssafy.apseogage.simulation.ai.toolgateway.domain;

/**
 * 조회의 기준 버전 (FR-AI-014).
 *
 * <p>요청 하나가 처리되는 동안 고정하고 그 안에서 바꾸지 않는다. AI 경계 가이드 §3.3 —
 * "요청에 고정된 기준 버전과 다른 최신 데이터를 조용히 섞지 않는다."
 *
 * <p>섞으면 사용자가 보고 있는 화면의 숫자와 답변의 숫자가 달라지고,
 * 어느 쪽이 맞는지 사후에 판정할 방법이 없다.
 *
 * @param twinVersion     Financial Twin 버전
 * @param scenarioVersion 계획 버전. 계획을 지정하지 않은 요청이면 {@code null}
 */
public record ToolBasis(long twinVersion, Long scenarioVersion) {

	public ToolBasis {
		if (twinVersion <= 0) {
			throw new IllegalArgumentException("twinVersion 은 양수다");
		}
		if (scenarioVersion != null && scenarioVersion <= 0) {
			throw new IllegalArgumentException("scenarioVersion 은 양수이거나 null 이다");
		}
	}

	public static ToolBasis ofTwin(long twinVersion) {
		return new ToolBasis(twinVersion, null);
	}

	public boolean hasScenario() {
		return scenarioVersion != null;
	}
}
