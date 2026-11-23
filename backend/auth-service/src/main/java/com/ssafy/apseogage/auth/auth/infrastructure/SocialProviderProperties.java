package com.ssafy.apseogage.auth.auth.infrastructure;

import com.ssafy.apseogage.auth.auth.domain.AuthProvider;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 제공자별 OAuth2 설정 (AUTH-04).
 *
 * <p>토스와 카카오는 같은 authorization code 교환을 쓰고 다른 것은 엔드포인트와
 * 사용자 응답의 필드 이름뿐이다. 그래서 제공자마다 클래스를 만들지 않고 설정으로 둔다
 * (Spec 2026-09-11-social-login-auth04 §핵심 설계).
 *
 * <p><b>Client ID/Secret 값은 Git 에 없다.</b> 환경변수로만 들어온다 (CLAUDE.md §9).
 * 설정이 없는 제공자는 기동을 막지 않고 요청 시점에 {@code 502} 로 답한다 —
 * 한쪽만 발급받은 상태에서 서비스가 아예 못 뜨면 안 된다.
 *
 * @param providers 제공자 → 설정. 키는 {@link AuthProvider} 이름 ({@code KAKAO}·{@code TOSS})
 */
@ConfigurationProperties(prefix = "apseogage.social")
public record SocialProviderProperties(Map<AuthProvider, Provider> providers) {

	public SocialProviderProperties {
		providers = providers == null ? Map.of() : Map.copyOf(providers);
	}

	public Provider get(AuthProvider provider) {
		return providers.get(provider);
	}

	/**
	 * @param tokenUri 인가 코드를 Access Token 으로 바꾸는 엔드포인트
	 * @param userInfoUri Access Token 으로 계정을 조회하는 엔드포인트
	 * @param userIdPath 사용자 응답에서 계정 식별자를 찾을 경로. {@code /} 로 중첩
	 *     (예: 카카오 {@code id}, 중첩이면 {@code response/id})
	 * @param emailPath 이메일 경로 (예: {@code kakao_account/email}). 없으면 비운다
	 * @param nicknamePath 표시명 경로 (예: {@code properties/nickname}). 없으면 비운다
	 */
	public record Provider(
			String tokenUri,
			String userInfoUri,
			String userIdPath,
			String emailPath,
			String nicknamePath,
			String clientId,
			String clientSecret) {

		/** 값이 다 있어야 호출할 수 있다. 하나라도 비면 이 제공자는 아직 연동되지 않은 것이다. */
		public boolean isUsable() {
			return hasText(tokenUri) && hasText(userInfoUri) && hasText(userIdPath)
					&& hasText(clientId);
		}

		private static boolean hasText(String value) {
			return value != null && !value.isBlank();
		}

		/** Secret 이 로그·에러에 찍히지 않게 막는다 (NFR-008). */
		@Override
		public String toString() {
			return "Provider[tokenUri=" + tokenUri + ", userInfoUri=" + userInfoUri
					+ ", clientId=***, clientSecret=***]";
		}
	}
}
