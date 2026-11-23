package com.ssafy.apseogage.financial.integration.domain;

import java.time.LocalDate;

/**
 * 현금성 계좌 1건. {@code financial.financial_account} 에 대응한다.
 *
 * <p>매핑 근거는 {@code docs/integration/field-mapping.md} §2 다.
 * 제공자가 주지 않는 값은 {@code null} 로 둔다 — 임의로 만들지 않는다 (FR-DATA-006).
 *
 * @param currentBalance 원 단위 정수 (FR-NORM-003). 부동소수를 거치지 않는다
 * @param openedAt 계좌개설일. 수집 가능 하한 계산에 쓴다 (FR-DATA-002)
 * @param lastTransactionAt 제공자가 알려준 최종거래일. {@code last_synced_at} 이 아니다
 * @param currency 통화코드. KRW 가 아니면 수집 대상에서 제외한다
 */
public record NormalizedAccount(
		Long businessId,
		ProviderCode provider,
		AccountRef account,
		String bankCode,
		String bankName,
		AccountType accountType,
		long currentBalance,
		LocalDate openedAt,
		LocalDate lastTransactionAt,
		String currency) {
}
