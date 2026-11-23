package com.ssafy.apseogage.auth.auth.infrastructure;

import tools.jackson.databind.JsonNode;
import com.ssafy.apseogage.auth.auth.application.SocialProfile;
import com.ssafy.apseogage.auth.auth.application.SocialProviderClient;
import com.ssafy.apseogage.auth.auth.domain.AuthProvider;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * 토스·카카오 인가 코드를 계정 정보로 바꾼다 (AUTH-04).
 *
 * <p>제공자별 클래스를 두지 않는다. 둘 다 OAuth2 authorization code 교환이고 다른 것은
 * 엔드포인트와 응답 필드 이름뿐이라 {@link SocialProviderProperties} 로 뺐다
 * (Spec 2026-09-11-social-login-auth04 §핵심 설계).
 *
 * <p><b>실패를 두 가지로만 나눈다.</b> 제공자가 거절하면(4xx) 사용자가 다시 시도해 풀 수 있으니
 * {@code 401 SOCIAL_AUTH_FAILED}, 장애·타임아웃·미설정이면 사용자가 할 수 있는 게 없으니
 * {@code 502 SOCIAL_PROVIDER_UNAVAILABLE} 이다. 어느 쪽이든 호출자는 세션을 만들지 않는다.
 *
 * <p>제공자 응답 본문을 로그에 남기지 않는다. 이메일·이름이 들어 있다 (NFR-008).
 */
@Component
// 이 기능만 쓰는 설정이라 AuthApplication 을 건드리지 않고 여기서 등록한다.
@EnableConfigurationProperties(SocialProviderProperties.class)
public class RestSocialProviderClient implements SocialProviderClient {

	private static final Logger log = LoggerFactory.getLogger(RestSocialProviderClient.class);
	private static final Duration TIMEOUT = Duration.ofSeconds(5);

	private final SocialProviderProperties properties;
	private final RestClient restClient;

	public RestSocialProviderClient(SocialProviderProperties properties) {
		this.properties = properties;
		SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(TIMEOUT);
		factory.setReadTimeout(TIMEOUT);
		this.restClient = RestClient.builder().requestFactory(factory).build();
	}

	@Override
	public SocialProfile fetchProfile(
			AuthProvider provider, String authorizationCode, String redirectUri) {
		SocialProviderProperties.Provider config = properties.get(provider);
		if (config == null || !config.isUsable()) {
			// 설정이 없는 제공자다. 사용자 잘못이 아니므로 401 이 아니다.
			log.warn("소셜 제공자 설정이 없다 provider={}", provider);
			throw new BusinessException(ErrorCode.SOCIAL_PROVIDER_UNAVAILABLE);
		}

		String accessToken = exchangeCode(provider, config, authorizationCode, redirectUri);
		JsonNode userInfo = fetchUserInfo(provider, config, accessToken);

		String providerUserId = text(userInfo, config.userIdPath());
		if (providerUserId == null) {
			// 빈 providerUserId 로 Identity 를 만들면 UNIQUE(provider, provider_user_id) 가
			// 엉켜 서로 다른 사람이 같은 계정으로 묶인다.
			log.warn("소셜 제공자 응답에 사용자 ID 가 없다 provider={} path={}",
					provider, config.userIdPath());
			throw new BusinessException(ErrorCode.SOCIAL_PROVIDER_UNAVAILABLE);
		}
		return new SocialProfile(
				providerUserId, text(userInfo, config.emailPath()),
				text(userInfo, config.nicknamePath()));
	}

	private String exchangeCode(
			AuthProvider provider,
			SocialProviderProperties.Provider config,
			String authorizationCode,
			String redirectUri) {
		MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
		form.add("grant_type", "authorization_code");
		form.add("client_id", config.clientId());
		form.add("redirect_uri", redirectUri);
		form.add("code", authorizationCode);
		if (config.clientSecret() != null && !config.clientSecret().isBlank()) {
			form.add("client_secret", config.clientSecret());
		}

		JsonNode body = call(provider, () -> restClient.post()
				.uri(config.tokenUri())
				.contentType(MediaType.APPLICATION_FORM_URLENCODED)
				.accept(MediaType.APPLICATION_JSON)
				.body(form)
				.exchange((request, response) -> read(provider, response)));

		String accessToken = text(body, "access_token");
		if (accessToken == null) {
			log.warn("소셜 제공자가 access_token 을 주지 않았다 provider={}", provider);
			throw new BusinessException(ErrorCode.SOCIAL_PROVIDER_UNAVAILABLE);
		}
		return accessToken;
	}

	private JsonNode fetchUserInfo(
			AuthProvider provider,
			SocialProviderProperties.Provider config,
			String accessToken) {
		return call(provider, () -> restClient.get()
				.uri(config.userInfoUri())
				.header("Authorization", "Bearer " + accessToken)
				.accept(MediaType.APPLICATION_JSON)
				.exchange((request, response) -> read(provider, response)));
	}

	/** 연결 실패·타임아웃은 제공자 장애와 같다. 응답을 못 받은 것이지 거절당한 게 아니다. */
	private JsonNode call(AuthProvider provider, java.util.function.Supplier<JsonNode> request) {
		try {
			return request.get();
		} catch (RestClientException e) {
			log.warn("소셜 제공자 호출 실패 provider={}", provider, e);
			throw new BusinessException(ErrorCode.SOCIAL_PROVIDER_UNAVAILABLE);
		}
	}

	/**
	 * 본문 변환은 {@link RestClient} 의 메시지 컨버터가 한다. {@code ObjectMapper} 를
	 * 주입받지 않는다 — 이 Bean 은 Jackson autoconfiguration 이 없는 컨텍스트에서도 떠야 한다.
	 */
	private JsonNode read(
			AuthProvider provider, RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse response)
			throws java.io.IOException {
		HttpStatusCode status = response.getStatusCode();
		if (status.is4xxClientError()) {
			// 인가 코드 만료·위조·redirectUri 불일치. 본문은 남기지 않는다.
			log.info("소셜 제공자가 요청을 거절했다 provider={} status={}", provider, status.value());
			throw new BusinessException(ErrorCode.SOCIAL_AUTH_FAILED);
		}
		if (!status.is2xxSuccessful()) {
			log.warn("소셜 제공자 오류 provider={} status={}", provider, status.value());
			throw new BusinessException(ErrorCode.SOCIAL_PROVIDER_UNAVAILABLE);
		}
		JsonNode body;
		try {
			body = response.bodyTo(JsonNode.class);
		} catch (RestClientException malformed) {
			log.warn("소셜 제공자 응답을 읽을 수 없다 provider={}", provider, malformed);
			throw new BusinessException(ErrorCode.SOCIAL_PROVIDER_UNAVAILABLE);
		}
		if (body == null) {
			log.warn("소셜 제공자 응답이 비어 있다 provider={}", provider);
			throw new BusinessException(ErrorCode.SOCIAL_PROVIDER_UNAVAILABLE);
		}
		return body;
	}

	/**
	 * 설정의 {@code a/b} 경로로 값을 읽는다. 없거나 비어 있으면 {@code null} 이다.
	 *
	 * <p>숫자 ID 도 문자열로 받는다 — 카카오의 {@code id} 는 JSON number 다.
	 */
	private static String text(JsonNode node, String path) {
		if (path == null || path.isBlank()) {
			return null;
		}
		JsonNode found = node.at(path.startsWith("/") ? path : "/" + path);
		if (found.isMissingNode() || found.isNull()) {
			return null;
		}
		String value = found.asText();
		return value.isBlank() ? null : value;
	}
}
