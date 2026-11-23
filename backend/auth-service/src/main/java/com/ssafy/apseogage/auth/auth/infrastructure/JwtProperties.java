package com.ssafy.apseogage.auth.auth.infrastructure;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** 환경별 JWT 키와 Access Token 수명을 바인딩한다. 키 원문은 로그에 남기지 않는다. */
@ConfigurationProperties(prefix = "apseogage.auth.jwt")
public record JwtProperties(
		String privateKeyBase64,
		String publicKeyBase64,
		Duration accessTtl) {
}
