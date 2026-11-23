package com.ssafy.apseogage.gateway.auth.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Auth가 발급한 RS256 Access Token 검증용 공개키 설정. */
@ConfigurationProperties(prefix = "apseogage.gateway.jwt")
public record GatewayJwtProperties(String publicKeyBase64) {
}
