package com.ssafy.apseogage.financial;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * <b>Redis 없이도 앱이 뜬다</b>를 고정한다.
 *
 * <h2>왜 이 테스트가 필요한가</h2>
 * DS-02·DS-04 의 {@code Idempotency-Key} 를 Redis 에 두기로 했다 ({@code D-5}).
 * 그 구현이 기동 시점에 연결을 확인하도록 짜이면 — 예를 들어 생성자에서 {@code ping()}
 * 을 부르거나 {@code @PostConstruct} 로 검사하면 — <b>팀원이 인프라를 전부 띄워야
 * 앱이 뜬다.</b> 프런트 작업만 하려는 사람도 Redis 를 켜야 하고, 켜지지 않으면 원인을
 * 찾느라 시간을 쓴다.
 *
 * <p>Spring 의 Redis 자동설정은 연결을 <b>지연</b>해서 만든다. 그 성질에 기대는 것은
 * 맞지만, 기대고 있다는 사실을 테스트로 남기지 않으면 나중에 누가 기동 검사 한 줄을
 * 넣었을 때 아무도 막지 못한다.
 *
 * <p>이 테스트에는 <b>Redis 컨테이너를 붙이지 않는다.</b> 그것이 요점이다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class RedisOptionalBootTest {

	@Autowired
	private ApplicationContext context;

	@Autowired
	private StringRedisTemplate redisTemplate;

	@Test
	@DisplayName("Redis 가 없어도 컨텍스트가 뜬다")
	void contextStartsWithoutRedis() {
		// 이 메서드가 실행됐다는 것 자체가 기동 성공이다.
		assertThat(context.getBeanNamesForType(StringRedisTemplate.class)).isNotEmpty();
	}

	@Test
	@DisplayName("Redis 실패는 기동이 아니라 사용 시점에 난다")
	void redisFailsOnUseNotOnBoot() {
		// 연결을 실제로 쓰는 순간 처음 실패한다. 그래서 Idempotency 를 쓰지 않는
		// 경로(DS-01·DS-03·DS-05·DS-06)는 Redis 가 죽어도 영향을 받지 않는다.
		assertThatThrownBy(() -> redisTemplate.opsForValue().get("probe"))
				.isInstanceOf(org.springframework.dao.DataAccessException.class);
	}
}
