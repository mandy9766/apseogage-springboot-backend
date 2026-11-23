package com.ssafy.apseogage.financial.datasource.domain;

/**
 * {@code financial.account_verification.verification_status} (공통규약 §10).
 *
 * <p>일회 소비는 이 값이 아니라 별도 {@code used_at} 이다 — 규약이 명시적으로 나눠 두었다.
 * {@code VERIFIED} 이면서 이미 쓴 검증과 아직 안 쓴 검증을 상태 하나로 뭉개면
 * {@code 409 ALREADY_USED} 를 낼 수 없다.
 */
public enum VerificationState {

	/** 1원 인증 진행 중. 아직 계좌를 활성화하지 않는다. */
	PENDING,

	/** 소유 확인 완료. 연결에 쓸 수 있다 (만료·소비 전이라면). */
	VERIFIED,

	/** 값 불일치·시도 초과로 실패. */
	FAILED,

	/** 만료. */
	EXPIRED
}
