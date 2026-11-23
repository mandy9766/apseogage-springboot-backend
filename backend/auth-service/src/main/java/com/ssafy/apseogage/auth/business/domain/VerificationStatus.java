package com.ssafy.apseogage.auth.business.domain;

/**
 * 사업자등록번호 검증 상태 (V1 {@code core.business.verification_status} 주석).
 *
 * <p>토스 테스트 가맹점 단계에서는 실제 사업자번호가 없어도 가맹점을 만들 수 있으므로,
 * 제공자가 준 테스트 번호를 검증된 값으로 취급하지 않는다.
 */
public enum VerificationStatus {
	UNVERIFIED,
	VERIFIED
}
