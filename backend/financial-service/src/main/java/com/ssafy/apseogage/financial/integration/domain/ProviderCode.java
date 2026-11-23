package com.ssafy.apseogage.financial.integration.domain;

/**
 * {@code financial.data_source.provider} 에 저장하는 값.
 * DDL 주석이 허용하는 값만 둔다 — 새 값을 늘리려면 마이그레이션이 먼저다.
 */
public enum ProviderCode {
	SSAFY_FINANCE,
	TOSS_PLACE,
	CARD_SETTLEMENT_FILE,
	DELIVERY_SETTLEMENT_FILE,
	MOCK
}
