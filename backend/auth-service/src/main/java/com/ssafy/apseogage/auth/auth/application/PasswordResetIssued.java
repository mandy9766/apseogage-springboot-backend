package com.ssafy.apseogage.auth.auth.application;

import com.ssafy.apseogage.auth.common.api.PublicId;
import java.time.Instant;

/**
 * 접수된 비밀번호 재설정 요청 (AUTH-13).
 *
 * <p><b>HTTP 응답으로 직렬화하지 않는다.</b> {@code rawToken} 이 들어 있고, AUTH-13 의 응답은
 * 계정 존재 여부를 숨기기 위해 {@code accepted}·{@code message} 뿐이다.
 * 이 값은 메일 발송자에게 넘기는 내부 전달물이다.
 */
public record PasswordResetIssued(
		PublicId userId,
		String email,
		String rawToken,
		Instant expiresAt) {

	/** 로그에 Token 원문이 섞여 나가지 않게 막는다 (NFR-008). */
	@Override
	public String toString() {
		return "PasswordResetIssued[userId=" + userId + ", rawToken=***, expiresAt=" + expiresAt + "]";
	}
}
