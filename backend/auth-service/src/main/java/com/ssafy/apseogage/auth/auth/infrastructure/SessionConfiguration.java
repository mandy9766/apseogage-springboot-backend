package com.ssafy.apseogage.auth.auth.infrastructure;

import java.time.Duration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Refresh Token 수명을 검증해 등록한다. 0 이하이면 기동을 실패시킨다. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SessionProperties.class)
public class SessionConfiguration {

	@Bean
	public RefreshTokenTtl refreshTokenTtl(SessionProperties properties) {
		Duration ttl = properties.refreshTtl();
		if (ttl == null || ttl.isZero() || ttl.isNegative()) {
			throw new IllegalStateException("JWT_REFRESH_TTL_SECONDS must be positive");
		}
		return new RefreshTokenTtl(ttl);
	}

	/**
	 * Refresh Token 수명.
	 *
	 * <p>{@code Duration} 을 그대로 Bean 으로 등록하지 않는 이유: Access Token TTL 도
	 * {@code Duration} 이라 타입만으로는 어느 쪽인지 구분되지 않는다.
	 */
	public record RefreshTokenTtl(Duration value) {
	}
}
