package com.ssafy.apseogage.auth.auth.presentation;

import com.ssafy.apseogage.auth.auth.application.SocialAuthService;
import com.ssafy.apseogage.auth.common.api.ApiPaths;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 토스·카카오 로그인 (AUTH-04 를 Gateway 가 여기로 라우팅한다).
 *
 * <p>{@link LocalAuthController} 와 나눈 이유는 자체 계정이 아니기 때문이다. 저쪽은
 * 이메일·비밀번호가 자격증명이고 여기는 제공자 인가 코드다 — 오류도 검증 규칙도 다르다.
 *
 * <p>{@code /internal} 아래에 두는 이유는 {@link LocalAuthController} 와 같다.
 * 문맥 헤더를 받지 않는다. 로그인 전이라 사용자 문맥이 없다 (공통규약 §13.3).
 */
@RestController
@RequestMapping(ApiPaths.INTERNAL + "/auth")
public class SocialAuthController {

	private final SocialAuthService socialAuthService;

	public SocialAuthController(SocialAuthService socialAuthService) {
		this.socialAuthService = socialAuthService;
	}

	/**
	 * AUTH-04.
	 *
	 * <p>최초 로그인도 {@code 201} 이 아니라 {@code 200} 이다 — 계약이 그렇게 정했고
	 * (§2) 사용자 생성 여부는 {@code isNewUser} 로 구분한다.
	 */
	@PostMapping("/social/login")
	public SessionResponse socialLogin(@Valid @RequestBody AuthRequests.SocialLogin request) {
		var result = socialAuthService.login(
				request.provider(), request.authorizationCode(), request.redirectUri());
		return SessionResponse.of(result.session(), result.isNewUser());
	}
}
