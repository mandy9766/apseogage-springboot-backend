package com.ssafy.apseogage.auth.auth.application;

/**
 * 소셜 로그인 결과 (AUTH-04).
 *
 * @param session 발급된 세션. 자체 로그인과 같은 형식이다 (FR-AUTH-001)
 * @param isNewUser 이번 요청으로 사용자가 새로 만들어졌는지. 클라이언트는 이 값으로
 *     온보딩 화면으로 보낼지 정한다
 */
public record SocialLoginResult(AuthenticatedSession session, boolean isNewUser) {
}
