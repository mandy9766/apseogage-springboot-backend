package com.ssafy.apseogage.financial;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * {@code IdempotencyGuard} 가 기댈 Redis 동작을 먼저 고정한다.
 *
 * <p>{@code D-5} 는 {@code Idempotency-Key} 를 Redis 에 두기로 했다. 그 판정이
 * <b>{@code SET NX} 의 원자성</b>과 <b>TTL 만료</b> 두 가지에 걸려 있으므로, 우리 코드를
 * 쓰기 전에 그 두 성질이 실제 Redis 에서 우리가 생각한 대로 도는지 확인한다.
 * 인메모리 대체품을 썼다면 여기서 통과해도 운영에서 다르게 돌 수 있다.
 *
 * <p>PostgreSQL 컨테이너를 붙이지 않는다 — 이 테스트는 DB 를 쓰지 않는다.
 * 다만 {@code @SpringBootTest} 가 JPA 를 초기화하려 하므로 {@link PostgresTestSupport}
 * 는 필요하다. 둘 다 띄우는 비용은 {@code out.md} 에 측정해 두었다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class RedisSemanticsTest {

	@Autowired
	private StringRedisTemplate redis;

	@Test
	@DisplayName("SET NX 는 동시 요청에서 하나만 통과시킨다")
	void setNxLetsExactlyOneWin() throws Exception {
		String key = "idem:test:" + System.nanoTime();
		CyclicBarrier startLine = new CyclicBarrier(4);
		ExecutorService pool = Executors.newFixedThreadPool(4);

		try {
			Callable<Boolean> attempt = () -> {
				startLine.await(5, TimeUnit.SECONDS);
				return redis.opsForValue().setIfAbsent(key, "ds_01", Duration.ofMinutes(10));
			};

			List<Future<Boolean>> results =
					pool.invokeAll(List.of(attempt, attempt, attempt, attempt));

			long winners = 0;
			for (Future<Boolean> result : results) {
				if (Boolean.TRUE.equals(result.get(10, TimeUnit.SECONDS))) {
					winners++;
				}
			}
			assertThat(winners).as("4개 동시 요청 중 하나만 키를 잡아야 한다").isEqualTo(1);
		}
		finally {
			pool.shutdownNow();
		}
	}

	@Test
	@DisplayName("TTL 이 실제로 붙는다 — 만료되지 않으면 키가 영원히 남는다")
	void ttlIsApplied() {
		String key = "idem:ttl:" + System.nanoTime();

		redis.opsForValue().setIfAbsent(key, "ds_01", Duration.ofMinutes(10));

		assertThat(redis.getExpire(key, TimeUnit.SECONDS))
				.as("TTL 없이 저장하면 멱등 키가 쌓이기만 하고 지워지지 않는다")
				.isBetween(1L, 600L);
	}

	@Test
	@DisplayName("먼저 잡은 값을 읽을 수 있다 — 중복 요청에 기존 결과를 돌려주기 위해")
	void winnerValueIsReadable() {
		String key = "idem:read:" + System.nanoTime();

		redis.opsForValue().setIfAbsent(key, "ds_01JB1", Duration.ofMinutes(10));

		// 같은 Idempotency-Key 로 다시 오면 이 값으로 기존 자원을 찾아 200 으로 돌려준다.
		assertThat(redis.opsForValue().get(key)).isEqualTo("ds_01JB1");
	}
}
