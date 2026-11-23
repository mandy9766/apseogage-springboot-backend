package com.ssafy.apseogage.auth.auth.infrastructure;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

import com.ssafy.apseogage.auth.auth.application.PendingVerificationStore;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

/**
 * Redis 장애 시의 동작 (Spec 2026-09-11-portone-identity-verification §핵심 설계).
 *
 * <p>실제 저장·TTL 은 {@code IdentityVerificationPersistenceTest} 가 진짜 Redis 로 본다.
 * 여기서 보는 것은 <b>Redis 가 죽었을 때 어느 쪽으로 넘어지는가</b>다 — 권한 캐시와 반대로
 * fail-closed 여야 하고, 멱등성 키 하나만 예외다.
 */
@ExtendWith(MockitoExtension.class)
class RedisPendingVerificationStoreTest {

	private static final Instant NOW = Instant.parse("2026-09-11T03:00:00Z");
	private static final PendingVerificationStore.Pending PENDING =
			PendingVerificationStore.Pending.ready(
					"iv_01JT3K9M7XKPZ9WY2RTBCDEF", 42L, "ACCOUNT_LINK", NOW.plusSeconds(600));

	@Mock
	private StringRedisTemplate redis;
	@Mock
	private ValueOperations<String, String> values;

	private RedisPendingVerificationStore store;

	@BeforeEach
	void setUp() {
		when(redis.opsForValue()).thenReturn(values);
		store = new RedisPendingVerificationStore(redis, Clock.fixed(NOW, ZoneOffset.UTC));
	}

	@Test
	@DisplayName("발급 기록을 쓰지 못하면 503 — 식별자를 돌려주고 나서 '없는 인증'이 되면 안 된다")
	void saveFailsClosed() {
		doThrow(new RedisConnectionFailureException("down"))
				.when(values).set(anyString(), anyString(), any(Duration.class));

		assertThatFailsClosed(() -> store.save(PENDING));
	}

	@Test
	@DisplayName("발급 기록을 읽지 못하면 503 — 확인하지 못한 인증으로 CI 를 저장하지 않는다")
	void findFailsClosed() {
		when(values.get(anyString())).thenThrow(new RedisConnectionFailureException("down"));

		assertThatFailsClosed(() -> store.find(PENDING.identityVerificationId()));
	}

	@Test
	@DisplayName("멱등성 키를 읽지 못하면 503")
	void findByIdempotencyKeyFailsClosed() {
		when(values.get(anyString())).thenThrow(new RedisConnectionFailureException("down"));

		assertThatFailsClosed(() -> store.findByIdempotencyKey(42L, "key"));
	}

	/** 자원은 이미 만들어졌다. 포인터를 잃으면 재요청이 자원을 하나 더 만들 뿐이다. */
	@Test
	@DisplayName("멱등성 키 저장 실패는 요청을 깨뜨리지 않는다")
	void rememberIdempotencyKeySwallowsFailure() {
		doThrow(new RedisConnectionFailureException("down"))
				.when(values).set(anyString(), anyString(), any(Duration.class));

		assertThatCode(() -> store.rememberIdempotencyKey(
				42L, "key", PENDING.identityVerificationId(), PENDING.expiresAt()))
				.doesNotThrowAnyException();
	}

	private static void assertThatFailsClosed(Runnable action) {
		assertThatThrownBy(action::run)
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.SERVICE_UNAVAILABLE);
	}
}
