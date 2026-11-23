package com.ssafy.apseogage.auth.auth.infrastructure;

import com.ssafy.apseogage.auth.auth.application.PendingVerificationStore;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * 진행 중인 본인인증의 Redis 저장 (AUTH-08 → AUTH-09).
 *
 * <p><b>키:</b> {@code auth:iv:{identityVerificationId}} · 멱등성은
 * {@code auth:iv:idem:{userId}:{key}}. 소비자가 Auth 자신이라 {@code auth:} 네임스페이스다
 * (권한 캐시는 소비자가 Gateway 라 {@code edge:} 였다).
 *
 * <p><b>TTL 은 반드시 건다</b> (redis-cache §2). 계약이 정한 10분 만료를 TTL 이 그대로
 * 수행한다 — 만료 검사를 코드로 또 하지 않는다. 키가 사라지면 {@code 404} 다.
 *
 * <p><b>Redis 장애를 무시하지 않는다.</b> {@link RedisPermissionCacheWriter} 는 캐시라
 * 실패해도 DB 에 정답이 있지만, 여기는 <b>유일한 기록</b>이다. 쓰지 못한 채 식별자를
 * 돌려주면 사용자가 인증을 마친 뒤 검증 단계에서 "없는 인증"이 된다. fail-closed 로 끊는다.
 * 예외는 멱등성 키 하나다 — {@link PendingVerificationStore} 클래스 주석 참조.
 *
 * <p>키에 개인정보를 넣지 않는다. {@code iv_ULID} 와 내부 숫자 ID 뿐이다 (redis-cache §4).
 */
@Component
public class RedisPendingVerificationStore implements PendingVerificationStore {

	private static final Logger log =
			LoggerFactory.getLogger(RedisPendingVerificationStore.class);

	static final String KEY_PREFIX = "auth:iv:";
	static final String IDEMPOTENCY_PREFIX = "auth:iv:idem:";

	private final StringRedisTemplate redis;
	private final ObjectMapper objectMapper;
	private final Clock clock;

	public RedisPendingVerificationStore(StringRedisTemplate redis, Clock clock) {
		this.redis = redis;
		this.objectMapper = JsonMapper.builder().build();
		this.clock = clock;
	}

	@Override
	public void save(Pending pending) {
		Duration ttl = remaining(pending.expiresAt());
		try {
			redis.opsForValue().set(
					KEY_PREFIX + pending.identityVerificationId(),
					objectMapper.writeValueAsString(pending),
					ttl);
		} catch (RuntimeException e) {
			log.warn("본인인증 발급 기록을 저장하지 못했다 identityVerificationId={}",
					pending.identityVerificationId(), e);
			throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
		}
	}

	@Override
	public Optional<Pending> find(String identityVerificationId) {
		try {
			String raw = redis.opsForValue().get(KEY_PREFIX + identityVerificationId);
			return raw == null
					? Optional.empty()
					: Optional.of(objectMapper.readValue(raw, Pending.class));
		} catch (RuntimeException e) {
			// 확인하지 못한 인증으로 CI 를 저장하지 않는다 (fail-closed).
			log.warn("본인인증 발급 기록을 읽지 못했다 identityVerificationId={}",
					identityVerificationId, e);
			throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
		}
	}

	@Override
	public Optional<String> findByIdempotencyKey(long userId, String idempotencyKey) {
		try {
			return Optional.ofNullable(
					redis.opsForValue().get(idempotencyKey(userId, idempotencyKey)));
		} catch (RuntimeException e) {
			log.warn("본인인증 멱등성 키를 읽지 못했다 userId={}", userId, e);
			throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
		}
	}

	@Override
	public void delete(String identityVerificationId) {
		try {
			redis.delete(KEY_PREFIX + identityVerificationId);
		} catch (RuntimeException e) {
			log.warn("본인인증 기록을 지우지 못했다 identityVerificationId={}", identityVerificationId, e);
		}
	}

	@Override
	public void rememberIdempotencyKey(
			long userId, String idempotencyKey, String identityVerificationId, Instant expiresAt) {
		try {
			redis.opsForValue().set(
					idempotencyKey(userId, idempotencyKey),
					identityVerificationId,
					// 가리키는 발급 기록과 같은 수명이다. 더 오래 살 이유가 없다.
					remaining(expiresAt));
		} catch (RuntimeException e) {
			// 발급 자체는 끝났다. 여기서 실패하면 재요청이 자원을 하나 더 만들 뿐이라
			// 요청을 깨뜨리지 않는다 — 본인인증은 금융 기록이 아니다 (인터페이스 주석 참조).
			log.warn("본인인증 멱등성 키를 저장하지 못했다 userId={}", userId, e);
		}
	}

	/**
	 * 만료 시각까지를 TTL 로 쓴다.
	 *
	 * <p>이미 지났으면 1초다 — 곧 사라질 키다. 호출자가 {@code now + 10분} 으로 계산해
	 * 넘기므로 시계가 뒤로 가지 않는 한 오지 않는 분기다.
	 */
	private Duration remaining(Instant expiresAt) {
		Duration ttl = Duration.between(clock.instant(), expiresAt);
		return ttl.isPositive() ? ttl : Duration.ofSeconds(1);
	}

	private static String idempotencyKey(long userId, String idempotencyKey) {
		return IDEMPOTENCY_PREFIX + userId + ":" + idempotencyKey;
	}
}
