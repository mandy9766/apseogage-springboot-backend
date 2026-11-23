package com.ssafy.apseogage.auth.auth.application;

import com.ssafy.apseogage.auth.auth.domain.AuthProvider;
import com.ssafy.apseogage.auth.common.api.PublicId;
import java.time.Duration;
import java.util.List;

/**
 * 인증에 성공해 열린 세션 — Access Token 과 Refresh Token 한 쌍이다.
 *
 * <p>LOCAL 로그인뿐 아니라 소셜 로그인(AUTH-04)과 재발급(AUTH-05)도 같은 것을 돌려주므로
 * Provider 이름을 붙이지 않는다.
 *
 * <p>AUTH-03 응답의 {@code onboardingStep} 과 {@code user.businessId} 는 여기 없다.
 * 온보딩 단계는 Financial Service 의 데이터 연결 상태까지 봐야 하고, 대표 사업장은
 * 사업장 조회·선택(S15P21A308-333)이 채운다.
 */
public record AuthenticatedSession(
		String accessToken,
		String refreshToken,
		Duration accessTokenTtl,
		PublicId userId,
		String email,
		String nickname,
		List<AuthProvider> linkedProviders) {

	/** AUTH-03·05 응답의 {@code expiresIn} 이다. */
	public long expiresInSeconds() {
		return accessTokenTtl.toSeconds();
	}

	/** 로그에 Token 이 섞여 나가지 않게 막는다 (NFR-008). */
	@Override
	public String toString() {
		return "AuthenticatedSession[userId=" + userId
				+ ", accessToken=***, refreshToken=***]";
	}
}
