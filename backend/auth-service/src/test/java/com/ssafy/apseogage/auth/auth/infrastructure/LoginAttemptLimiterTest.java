package com.ssafy.apseogage.auth.auth.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

/** AUTH-03 로그인 실패 제한 — 계정 단위 5회 / 15분, Redis 장애 시 fail-open. */
@ExtendWith(MockitoExtension.class)
class LoginAttemptLimiterTest {

	@Mock
	private StringRedisTemplate redis;
	@Mock
	private ValueOperations<String, String> values;

	private LoginAttemptLimiter limiter;

	@BeforeEach
	void setUp() {
		// 키 계산·삭제만 하는 테스트는 opsForValue 를 안 쓴다 — strict stubs 가 그것을 오류로 보지 않게 한다.
		org.mockito.Mockito.lenient().when(redis.opsForValue()).thenReturn(values);
		limiter = new LoginAttemptLimiter(redis);
	}

	@Test
	@DisplayName("키에 이메일 원문을 넣지 않는다 — SHA-256 앞 32자만 쓴다")
	void keyDoesNotContainEmail() {
		String key = LoginAttemptLimiter.key("owner@example.com");

		assertThat(key).startsWith("auth:login:fail:");
		assertThat(key).doesNotContain("owner").doesNotContain("@");
		assertThat(key.substring("auth:login:fail:".length())).hasSize(32).matches("[0-9a-f]+");
	}

	@Test
	@DisplayName("5회 미만이면 막지 않고, 5회에 닿으면 막는다")
	void blocksAtThreshold() {
		when(values.get(anyString())).thenReturn("4");
		assertThat(limiter.isBlocked("owner@example.com")).isFalse();

		when(values.get(anyString())).thenReturn("5");
		assertThat(limiter.isBlocked("owner@example.com")).isTrue();
	}

	@Test
	@DisplayName("기록이 없으면 막지 않는다")
	void notBlockedWithoutRecord() {
		when(values.get(anyString())).thenReturn(null);

		assertThat(limiter.isBlocked("owner@example.com")).isFalse();
	}

	@Test
	@DisplayName("실패마다 15분 TTL 을 다시 건다 — EXPIRE 가 빠진 키가 영구 잠금이 되지 않게")
	void everyFailureSetsWindow() {
		String key = LoginAttemptLimiter.key("owner@example.com");
		when(values.increment(key)).thenReturn(1L, 2L);

		limiter.recordFailure("owner@example.com");
		limiter.recordFailure("owner@example.com");

		verify(redis, times(2)).expire(key, Duration.ofMinutes(15));
	}

	@Test
	@DisplayName("성공하면 카운터를 지운다")
	void resetDeletesCounter() {
		limiter.reset("owner@example.com");

		verify(redis).delete(LoginAttemptLimiter.key("owner@example.com"));
	}

	@Test
	@DisplayName("Redis 장애면 막지 않는다 (fail-open) — 로그인 자체를 막는 것이 더 큰 피해다")
	void failsOpenWhenRedisUnavailable() {
		when(values.get(anyString())).thenThrow(new QueryTimeoutException("redis down"));
		when(values.increment(anyString())).thenThrow(new QueryTimeoutException("redis down"));

		assertThat(limiter.isBlocked("owner@example.com")).isFalse();
		limiter.recordFailure("owner@example.com"); // 예외가 새지 않는다
		verify(redis, never()).expire(anyString(), org.mockito.ArgumentMatchers.any(Duration.class));
	}

	@Test
	@DisplayName("없는 이메일과 null 도 같은 규칙으로 센다 — 429 가 가입 여부를 드러내지 않는다")
	void countsUnknownAndNullEmailAlike() {
		when(values.increment(anyString())).thenReturn(1L);

		limiter.recordFailure("nobody@example.com");
		limiter.recordFailure(null);

		verify(values).increment(LoginAttemptLimiter.key("nobody@example.com"));
		verify(values).increment(LoginAttemptLimiter.key(null));
	}
}
