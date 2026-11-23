package com.ssafy.apseogage.auth.auth.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * 소셜 제공자 설정이 비어 있어도 기동한다 (AUTH-04).
 *
 * <p><b>{@code RestSocialProviderClientTest} 가 대신하지 못하는 것을 본다.</b> 그쪽은
 * {@code new RestSocialProviderClient(...)} 로 만든 순수 객체를 부르므로 Spring 이
 * 관여하지 않는다 — "기동은 실패하지 않는다"는 거기서 검증 대상이 아니다.
 *
 * <p>이게 왜 중요한가: 카카오만 발급받고 토스는 아직인 상태가 정상 운영 구간이다
 * (Spec 2026-09-11-social-login-auth04 §핵심 설계). 설정 검증을 조이다가 기동을 막으면
 * 로그인 전체가 죽는다. 그 회귀를 여기서 잡는다.
 */
class SocialProviderConfigurationTest {

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
			.withUserConfiguration(RestSocialProviderClient.class);

	@Test
	@DisplayName("모든 제공자 설정이 비어도 Bean 이 만들어진다")
	void startsWithNoProviderConfigured() {
		runner.run(context -> {
			assertThat(context).hasNotFailed();
			assertThat(context).hasSingleBean(RestSocialProviderClient.class);
		});
	}

	@Test
	@DisplayName("한쪽만 발급받은 상태에서도 기동한다")
	void startsWithOnlyOneProviderConfigured() {
		runner.withPropertyValues(
						"apseogage.social.providers.KAKAO.token-uri=https://example.test/token",
						"apseogage.social.providers.KAKAO.user-info-uri=https://example.test/me",
						"apseogage.social.providers.KAKAO.user-id-path=id",
						"apseogage.social.providers.KAKAO.client-id=kakao-client",
						// TOSS 는 비어 있다 — 이것이 정상 운영 구간이다.
						"apseogage.social.providers.TOSS.token-uri=",
						"apseogage.social.providers.TOSS.client-id=")
				.run(context -> {
					assertThat(context).hasNotFailed();
					SocialProviderProperties properties =
							context.getBean(SocialProviderProperties.class);
					assertThat(properties.get(
							com.ssafy.apseogage.auth.auth.domain.AuthProvider.KAKAO).isUsable())
							.isTrue();
					assertThat(properties.get(
							com.ssafy.apseogage.auth.auth.domain.AuthProvider.TOSS).isUsable())
							.isFalse();
				});
	}
}
