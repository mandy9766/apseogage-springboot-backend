package com.ssafy.apseogage.auth.auth.application;

import com.ssafy.apseogage.auth.auth.domain.AuthProvider;

/**
 * 제공자 인가 코드를 계정 정보로 바꾼다 (AUTH-04).
 *
 * <p>구현은 {@code infrastructure} 에 있다. Service 가 HTTP 를 직접 알지 않게 하려는 것이고,
 * 테스트에서 제공자 장애·거절을 이 경계에서 만들어 넣을 수 있다.
 */
public interface SocialProviderClient {

	/**
	 * @throws com.ssafy.apseogage.auth.common.error.BusinessException
	 *     제공자가 거절하면 {@code SOCIAL_AUTH_FAILED},
	 *     장애·타임아웃·설정 누락이면 {@code SOCIAL_PROVIDER_UNAVAILABLE}
	 */
	SocialProfile fetchProfile(AuthProvider provider, String authorizationCode, String redirectUri);
}
