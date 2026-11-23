package com.ssafy.apseogage.auth.auth.presentation;

import com.ssafy.apseogage.auth.auth.application.AuthenticatedSession;
import java.util.List;

/**
 * 인증 성공 응답 (AUTH-02·03·05 의 Auth 담당 부분).
 *
 * <p>계약에 있는 {@code user.businessId} 와 {@code onboardingStep} 은 여기 없다.
 * 대표 사업장은 사업장 조회·선택(S15P21A308-333)이, 온보딩 단계는 Financial Service 의
 * 데이터 연결 상태를 봐야 하므로 그 연동이 채운다.
 */
public record SessionResponse(
		String accessToken,
		String refreshToken,
		String tokenType,
		long expiresIn,
		boolean isNewUser,
		User user,
		List<String> linkedProviders) {

	/** 계약 §2 의 {@code tokenType} 은 항상 이 값이다. */
	private static final String BEARER = "Bearer";

	public static SessionResponse of(AuthenticatedSession session, boolean isNewUser) {
		return new SessionResponse(
				session.accessToken(),
				session.refreshToken(),
				BEARER,
				session.expiresInSeconds(),
				isNewUser,
				new User(
						session.userId().value(),
						session.email(),
						session.nickname()),
				session.linkedProviders().stream().map(Enum::name).toList());
	}

	public record User(String userId, String email, String nickname) {
	}
}
