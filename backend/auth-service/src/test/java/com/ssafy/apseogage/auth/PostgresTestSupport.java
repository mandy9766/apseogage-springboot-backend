package com.ssafy.apseogage.auth;

import com.ssafy.apseogage.auth.auth.infrastructure.JwtProvider;
import java.security.KeyPairGenerator;
import java.time.Clock;
import java.time.Duration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * 통합 테스트용 PostgreSQL.
 *
 * <p>이 서비스는 {@code core} 스키마를 소유하므로 JPA 와 Flyway 가 classpath 에 있고
 * {@code @SpringBootTest} 에 실제 DataSource 가 필요하다.
 * H2 로 대체하지 않는다 — PostgreSQL 과 동작이 달라 검증이 무의미해진다.
 *
 * <p>Redis 컨테이너는 여기 없다. 권한 캐시(AUTH-I01)를 실제로 보는 테스트만
 * {@link RedisTestSupport} 를 함께 가져간다 — 쓰지 않는 컨테이너를 모든 통합 테스트가
 * 띄우면 그만큼 느려진다.
 *
 * <p>운영과 같은 이미지·인코딩·타임존을 쓴다.
 */
@TestConfiguration(proxyBeanMethods = false)
public class PostgresTestSupport {

	@Bean
	JwtProvider testJwtProvider(Clock clock) throws Exception {
		KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
		generator.initialize(2048);
		var keyPair = generator.generateKeyPair();
		return new JwtProvider(
				keyPair.getPrivate(), keyPair.getPublic(), Duration.ofMinutes(30), clock);
	}

	@Bean
	@ServiceConnection
	@SuppressWarnings("resource")
	PostgreSQLContainer<?> postgresContainer() {
		return new PostgreSQLContainer<>("postgres:17.11")
				.withDatabaseName("apseogage_test")
				.withUsername("test")
				.withPassword("test")
				.withEnv("TZ", "Asia/Seoul")
				.withCommand("postgres", "-c", "timezone=Asia/Seoul")
				.withInitScript("db/init-test-schema.sql");
	}
}
