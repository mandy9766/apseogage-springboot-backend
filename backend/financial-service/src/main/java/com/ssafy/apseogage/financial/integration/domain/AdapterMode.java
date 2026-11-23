package com.ssafy.apseogage.financial.integration.domain;

/**
 * 외부 연동 Adapter 선택 (.env 의 {@code ADAPTER_FINANCIAL} / {@code ADAPTER_POS}
 * / {@code ADAPTER_SETTLEMENT}).
 *
 * <p>새 스위치 체계를 만들지 않는다. 값은 소문자 {@code real} / {@code mock} 이며
 * Spring 이 대소문자 무시로 바인딩한다.
 */
public enum AdapterMode {
	/** 외부 제공자를 실제로 호출한다. Credential 이 필요하다. */
	REAL,
	/** 12개월 Seed 픽스처를 돌려준다. 외부 호출이 없다 (FR-DATA-015, FR-DATA-021). */
	MOCK
}
