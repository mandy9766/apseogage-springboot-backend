package com.ssafy.apseogage.auth;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.GenericContainer;

/**
 * 통합 테스트용 Redis.
 *
 * <p>Gateway 권한 캐시(AUTH-I01 · S15P21A308-230)를 쓰는 테스트만 가져간다.
 * {@code PostgresTestSupport} 가 예고한 "캐시 구현이 필요해지는 시점"이 이것이다.
 *
 * <p>운영과 같은 이미지를 쓴다. 인메모리 대체품은 TTL 동작이 달라
 * "모든 키에 TTL 이 걸려 있다"를 검증할 수 없다.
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
