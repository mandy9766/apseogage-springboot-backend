package com.ssafy.apseogage.auth.auth.infrastructure;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 세션 정책 (AUTH-03·05 의 "리프레시 토큰 (14일)").
 *
 * <p>JWT 키 설정과 <b>따로 두는 이유.</b> {@link JwtConfiguration} 은 키가 필요 없는
 * 통합 테스트에서 꺼진다({@code apseogage.auth.jwt.enabled=false}). Refresh Token 수명은
 * 키와 무관하게 항상 필요하므로 같은 스위치에 묶으면 그 테스트에서 값이 사라진다.
 */
@ConfigurationProperties(prefix = "apseogage.auth.session")
public record SessionProperties(Duration refreshTtl) {
}
