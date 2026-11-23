package com.ssafy.apseogage.notification;

import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.test.context.TestConfiguration;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * 통합 테스트용 PostgreSQL.
 *
 * <p>JPA 가 classpath 에 올라오면서 @SpringBootTest 에 실제 DataSource 가 필요해졌다.
 * H2 로 대체하지 않는다 — PostgreSQL 과 동작이 달라 검증이 무의미해진다.
 *
 * <p>운영과 같은 이미지·인코딩·타임존을 쓴다.
 */
@TestConfiguration(proxyBeanMethods = false)
public class PostgresTestSupport {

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
