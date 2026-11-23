package com.ssafy.apseogage.auth.auth.presentation;

import com.ssafy.apseogage.auth.auth.application.AuthenticatedSession;

/** AUTH-05는 사용자 프로필이나 신규 가입 여부 없이 새 Token 쌍만 반환한다. */
public record RefreshTokenResponse(
		String accessToken,
		String refreshToken,
		String tokenType,
		long expiresIn) {

	private static final String BEARER = "Bearer";

	public static RefreshTokenResponse of(AuthenticatedSession session) {
		return new RefreshTokenResponse(
				session.accessToken(),
				session.refreshToken(),
				BEARER,
				session.expiresInSeconds());
	}
}
