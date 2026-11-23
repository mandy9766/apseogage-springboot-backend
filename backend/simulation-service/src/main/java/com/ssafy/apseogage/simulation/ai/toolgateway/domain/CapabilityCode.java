package com.ssafy.apseogage.simulation.ai.toolgateway.domain;

/**
 * 화면에 노출하는 <b>공개</b> 질의 기능 코드 (AI-10 {@code capabilities[].code}).
 *
 * <p>계약이 못박은 조건 — "공개 기능 코드. <b>내부 Tool 이름을 노출하지 않음</b>."
 * 그래서 내부 {@link ToolCode} 와 1:1 이 아니다. 내부 Tool 2개가 같은 공개 코드
 * 하나에 매핑될 수 있고, 내부 구조를 바꿔도 프런트 계약이 흔들리지 않는다.
 */
public enum CapabilityCode {

	/** 저장 계획과 그 계산 결과 조회. */
	PLAN_RESULT_READ(SourceType.PLAN),

	/** 현재 사업장의 매출·비용·순현금흐름·정산 조회. */
	STORE_FINANCIAL_READ(SourceType.STORE),

	/** 현재 사업장의 최근 알림 조회 (Notification 소유, Spec 2026-09-26 C2). */
	ALERT_READ(SourceType.STORE),

	/** 허용된 외부 상권 지표 조회. */
	COMMERCIAL_AREA_READ(SourceType.EXTERNAL),

	/** 계획 하나를 지금 가게 흐름에 더해 보는 가정 계산. 저장하지 않는다 (Spec 2026-09-26 §E). */
	WHAT_IF_SIMULATION(SourceType.STORE);

	private final SourceType sourceType;

	CapabilityCode(SourceType sourceType) {
		this.sourceType = sourceType;
	}

	public SourceType sourceType() {
		return sourceType;
	}

	/** 외부 자료 동의 여부를 따져야 하는 기능인가 (FR-AI-017). */
	public boolean requiresExternalConsent() {
		return sourceType == SourceType.EXTERNAL;
	}
}
