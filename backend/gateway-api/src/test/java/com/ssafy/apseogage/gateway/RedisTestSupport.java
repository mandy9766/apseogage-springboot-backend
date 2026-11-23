package com.ssafy.apseogage.gateway;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.GenericContainer;

/**
 * 통합 테스트용 Redis.
 *
 * <p>PostgreSQL 컨테이너는 여기 없다. 이 서비스는 스키마를 소유하지 않으므로
 * JPA 가 classpath 에 없고 {@code @SpringBootTest} 에 DataSource 가 필요하지 않다
 * (Spec 2026-09-07-auth-service-split). {@code core} 를 검증하는 테스트는
 * auth-service 로 옮겨갔다.
 *
 * <p>Job 접수의 idempotency 매핑용 (OQ-004).
 *
 * <p>운영과 같은 이미지를 쓴다. 인메모리 대체품은 TTL·SET NX 동작이 달라
 * "동시 요청에서 하나만 통과" 를 검증할 수 없다.
 */
@TestConfiguration(proxyBeanMethods = false)
public class RedisTestSupport {

	@Bean
	@ServiceConnection(name = "redis")
	@SuppressWarnings("resource")
	GenericContainer<?> redisContainer() {
		return new GenericContainer<>("redis:7.4.11").withExposedPorts(6379);
	}
}
