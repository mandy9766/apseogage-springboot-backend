package com.ssafy.apseogage.financial;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.GenericContainer;

/**
 * 통합 테스트용 Redis.
 *
 * <h2>gateway-api 에도 같은 이름의 클래스가 있다 — 공유하지 않는다</h2>
 * 두 서비스가 Redis 를 쓰는 이유가 다르다. gateway 는 Job 접수의 idempotency 매핑
 * ({@code OQ-004})이고, 여기는 DS-02·DS-04 의 {@code Idempotency-Key} 다 ({@code D-5}).
 * 공용 test-fixtures 모듈로 빼면 두 서비스가 컴파일 의존으로 다시 묶이는데,
 * {@code ArchitectureRulesTest} 가 막고 있는 것이 바로 그 결합이다.
 *
 * <p>지금 겹치는 것은 "컨테이너를 띄운다" 한 줄뿐이고, 필요해지는 설정은 서로 갈라진다 —
 * 여기는 앞으로 TTL·{@code SET NX} 동작을 검증해야 하고 gateway 는 그렇지 않다.
 * 사본 하나가 잘못된 공유보다 싸다.
 *
 * <h2>인메모리 대체품을 쓰지 않는다</h2>
 * 우리가 확인해야 하는 것은 "동시 요청에서 하나만 통과" 다. 그 판정이
 * {@code SET NX} 의 원자성과 TTL 만료에 걸려 있는데, 대체 구현은 그 둘이 미묘하게 다르다.
 * 운영과 같은 이미지를 쓴다.
 *
 * <h2>이 빈이 없어도 앱은 뜬다</h2>
 * Spring 의 Redis 자동설정은 연결을 <b>지연</b>해서 만든다. 그래서 Redis 컨테이너 없이
 * {@code @SpringBootTest} 를 띄우는 기존 테스트들이 그대로 동작한다.
 * 그 성질을 {@code RedisOptionalBootTest} 가 명시적으로 고정한다 —
 * 팀원이 Redis 를 안 띄워도 앱이 떠야 하기 때문이다.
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
