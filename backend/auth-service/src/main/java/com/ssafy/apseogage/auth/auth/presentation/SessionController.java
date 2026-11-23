package com.ssafy.apseogage.auth.auth.presentation;

import com.ssafy.apseogage.auth.auth.application.SessionService;
import com.ssafy.apseogage.auth.common.api.ApiPaths;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 토큰 재발급·로그아웃 (AUTH-05·07 을 Gateway 가 여기로 라우팅한다).
 *
 * <p>둘 다 {@code refreshToken} 을 본문으로 받는다. Refresh Token 자체가 세션의
 * 자격증명이므로 Gateway 의 사용자 문맥 헤더가 없어도 대상이 정해진다.
 */
@RestController
@RequestMapping(ApiPaths.INTERNAL + "/auth")
public class SessionController {

	private final SessionService sessionService;

	public SessionController(SessionService sessionService) {
		this.sessionService = sessionService;
	}

	/** AUTH-05. Rotation 이므로 응답의 {@code refreshToken} 도 새 값이다. */
	@PostMapping("/token/refresh")
	public RefreshTokenResponse refresh(@Valid @RequestBody AuthRequests.RefreshTokenBody request) {
		return RefreshTokenResponse.of(sessionService.rotate(request.refreshToken()));
	}

	/** AUTH-07. 모르는 Token 이어도 204 다 — 로그아웃은 멱등해야 한다. */
	@PostMapping("/logout")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void logout(@Valid @RequestBody AuthRequests.RefreshTokenBody request) {
		sessionService.close(request.refreshToken());
	}
}
