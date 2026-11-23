package com.ssafy.apseogage.auth.audit.domain;

/**
 * 감사 대상 행위 (BE-040-2).
 *
 * <p><b>이름을 자유 문자열로 두지 않는다.</b> 감사 로그는 사고 뒤에 조회하는 것이라
 * 그때 `LOGIN_SUCCESS` 와 `LOGIN_SUCCEEDED` 가 섞여 있으면 어느 쪽으로 세야 할지
 * 알 수 없다. 추가할 때는 여기에 상수를 늘린다.
 *
 * <p>{@code targetType} 을 행위마다 고정해 두는 이유도 같다 — 같은 행위가 호출부마다
 * 다른 대상 종류로 기록되면 집계가 어긋난다.
 */
public enum AuditAction {

	/** 로그인 성공. 대상은 그 사용자다. */
	LOGIN_SUCCEEDED(AuditTargetType.USER),

	/**
	 * 로그인 실패. <b>대상이 사용자가 아닐 수 있다</b> — 없는 이메일로 시도하면
	 * 특정할 사용자가 없다. 그럴 때도 시도 자체는 남겨야 무차별 대입을 본다.
	 */
	LOGIN_FAILED(AuditTargetType.USER),

	LOGOUT(AuditTargetType.USER),

	/** 비밀번호 재설정 확정 (AUTH-14). 자격증명이 바뀐 시점이라 반드시 남긴다. */
	PASSWORD_RESET_CONFIRMED(AuditTargetType.USER),

	/** 로그인 수단 연결 (AUTH-10). */
	IDENTITY_LINKED(AuditTargetType.AUTH_IDENTITY),

	/** 로그인 수단 해제 (AUTH-12). */
	IDENTITY_UNLINKED(AuditTargetType.AUTH_IDENTITY);

	private final AuditTargetType targetType;

	AuditAction(AuditTargetType targetType) {
		this.targetType = targetType;
	}

	public AuditTargetType targetType() {
		return targetType;
	}
}
