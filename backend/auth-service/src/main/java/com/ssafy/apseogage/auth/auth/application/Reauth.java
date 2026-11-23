package com.ssafy.apseogage.auth.auth.application;

/**
 * 재인증 (AUTH-12 §1). {@code type} 은 {@code PASSWORD} 또는 {@code IDENTITY_VERIFICATION}.
 *
 * <p>Enum 으로 받지 않는 이유는 {@code SocialLogin.provider} 와 같다 — 미지원 값이
 * 역직렬화에서 걸리면 계약이 정한 오류 코드를 줄 수 없다.
 */
public record Reauth(String type, String password, String identityVerificationId) {

	/** 비밀번호가 로그에 섞여 나가지 않게 막는다 (NFR-008). */
	@Override
	public String toString() {
		return "Reauth[type=" + type + ", password=***, identityVerificationId="
				+ identityVerificationId + "]";
	}
}
