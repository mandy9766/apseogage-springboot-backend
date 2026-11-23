package com.ssafy.apseogage.gateway.auth.infrastructure;

import tools.jackson.databind.ObjectMapper;
import com.ssafy.apseogage.gateway.auth.application.AuthServiceClient;
import com.ssafy.apseogage.gateway.auth.web.GatewayAuthenticationFilter;
import com.ssafy.apseogage.gateway.common.web.RequestIdFilter;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.time.Clock;
import java.util.Base64;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/**
 * 환경변수의 base64(PEM) RSA 공개키로 Gateway 검증기와 인증 필터를 등록한다.
 *
 * <p>검증기와 필터를 <b>같은 스위치</b> 아래 둔다. 둘이 따로 켜지면
 * "검증기는 있는데 아무도 안 부르는" 상태가 다시 생긴다.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(GatewayJwtProperties.class)
@ConditionalOnProperty(
		prefix = "apseogage.gateway.jwt",
		name = "enabled",
		havingValue = "true",
		matchIfMissing = true)
public class GatewayJwtConfiguration {

	@Bean
	public GatewayJwtVerifier gatewayJwtVerifier(
			GatewayJwtProperties properties, Clock clock) {
		try {
			KeyFactory keyFactory = KeyFactory.getInstance("RSA");
			PublicKey publicKey = keyFactory.generatePublic(new X509EncodedKeySpec(
					decodePem(properties.publicKeyBase64())));
			return new GatewayJwtVerifier(publicKey, clock);
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("JWT RSA public key configuration is invalid", e);
		}
	}

	/**
	 * 인증 필터를 실제 요청 경로에 건다.
	 *
	 * <p>{@link RequestIdFilter} 보다 <b>뒤</b>에 둔다. 401 응답 본문에도
	 * {@code requestId} 가 들어가야 하는데 그 값을 앞 필터가 만든다.
	 */
	@Bean
	public FilterRegistrationBean<GatewayAuthenticationFilter> gatewayAuthenticationFilter(
			GatewayJwtVerifier verifier, ObjectMapper objectMapper, Clock clock, AuthServiceClient authServiceClient) {

		var registration = new FilterRegistrationBean<>(
				new GatewayAuthenticationFilter(verifier, objectMapper, clock, authServiceClient));
		registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
		return registration;
	}

	private static byte[] decodePem(String base64Pem) {
		if (base64Pem == null || base64Pem.isBlank()) {
			throw new IllegalStateException("JWT_PUBLIC_KEY_BASE64 is required");
		}

		try {
			String pem = new String(
					Base64.getDecoder().decode(base64Pem.trim()), StandardCharsets.US_ASCII);
			String begin = "-----BEGIN PUBLIC KEY-----";
			String end = "-----END PUBLIC KEY-----";
			if (!pem.contains(begin) || !pem.contains(end)) {
				throw new IllegalStateException(
						"JWT_PUBLIC_KEY_BASE64 must be base64-encoded PEM");
			}
			String body = pem.replace(begin, "")
					.replace(end, "")
					.replaceAll("\\s", "");
			return Base64.getDecoder().decode(body);
		} catch (IllegalArgumentException e) {
			throw new IllegalStateException("JWT_PUBLIC_KEY_BASE64 is not valid Base64", e);
		}
	}
}
