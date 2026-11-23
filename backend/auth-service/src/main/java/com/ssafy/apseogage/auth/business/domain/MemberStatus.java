package com.ssafy.apseogage.auth.business.domain;

/**
 * 사업장 멤버십 상태 (V1 {@code core.business_member.status} 주석).
 *
 * <p>권한을 해제해도 행을 지우지 않는다. 누가 언제 접근할 수 있었는지가 감사 대상이다.
 */
public enum MemberStatus {
	ACTIVE,
	REVOKED
}
