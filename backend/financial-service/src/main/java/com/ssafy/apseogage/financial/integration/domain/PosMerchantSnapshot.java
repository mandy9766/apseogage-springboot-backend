package com.ssafy.apseogage.financial.integration.domain;

/**
 * 연결 확정 전에 사용자에게 보여줄 사업장 정보 (FR-DATA-023, POS-05).
 *
 * <p>제공되지 않는 항목은 null 이다. 화면은 "미제공" 으로 표시한다 — 추측해 채우지 않는다.
 * 사업자번호·연락처는 마스킹된 값만 담는다 (NFR-006).
 */
public record PosMerchantSnapshot(
		String externalMerchantId,
		String businessName,
		String businessRegistrationNumberMasked,
		String representativeName,
		String contactMasked,
		String address,
		String businessHours) {
}
