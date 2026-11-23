package com.ssafy.apseogage.auth.auth.presentation;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 재설정 메일 요청 접수 응답 (AUTH-13).
 *
 * <p><b>계정이 있든 없든 완전히 같은 값을 돌려준다.</b> 차이가 드러나면 가입된 이메일을
 * 찾는 수단이 된다. 그래서 {@code accepted} 는 상수 {@code true} 다 — 발송 성공 여부가
 * 아니라 "접수했다"는 뜻이다.
 *
 * <p>{@code resetToken} 은 그 규칙의 <b>의도된 예외</b>이며 테스트 모드에서만 채워진다
 * ({@link PasswordResetController} 참조). 운영에서는 항상 {@code null} 이라 직렬화에서
 * 빠지고, 응답은 위 문단 그대로다.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PasswordResetAcceptedResponse(
		boolean accepted, String message, String resetToken) {

	private static final String SAME_MESSAGE = "계정이 존재하면 재설정 안내를 발송했습니다.";

	public static PasswordResetAcceptedResponse alwaysSame() {
		return new PasswordResetAcceptedResponse(true, SAME_MESSAGE, null);
	}

	/** 테스트 모드 전용. 메일 대신 응답으로 Token 을 건넨다. */
	public static PasswordResetAcceptedResponse withToken(String rawToken) {
		return new PasswordResetAcceptedResponse(true, SAME_MESSAGE, rawToken);
	}
}
