package com.ssafy.apseogage.auth.auth.infrastructure;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 로그인 실패 횟수 제한 (AUTH-03 · 무차별 대입 완화).
 *
 * <p>계정(정규화 이메일) 단위로 실패를 세고, 임계치에 닿으면 남은 창 동안 로그인을 거절한다.
 * 성공하면 지운다. <b>IP 단위 제한은 여기 없다</b> — Auth 는 클라이언트 IP 를 받지 않으며,
 * 그것은 Nginx {@code limit_req} 몫이다.
 *
 * <p><b>키에 이메일 원문을 넣지 않는다</b> (redis-cache Skill §4). SHA-256 앞 32자만 쓴다 —
 * 같은 이메일이 같은 키로 모이면 충분하고, Redis 가 새어도 이메일 목록이 되지 않는다.
 *
 * <p><b>존재하지 않는 이메일도 같은 규칙으로 센다.</b> 429 가 나는 조건이 가입 여부와 무관해야
 * 이 제한 자체가 계정 열거 수단이 되지 않는다 (AUTH-03 §3 "사유 구분하지 않음"과 같은 원칙).
 *
 * <p><b>Redis 장애 시 fail-open.</b> 로그인 자체를 막는 것이 무차별 대입보다 큰 피해다.
 * {@code warn} 을 남기고 제한 없이 진행한다. 운영에서 Redis 가 자주 죽으면 재검토한다.
 */
@Component
public class LoginAttemptLimiter {

	private static final Logger log = LoggerFactory.getLogger(LoginAttemptLimiter.class);

	static final String KEY_PREFIX = "auth:login:fail:";
	/** 이 횟수에 닿으면 거절한다. 5회 — 오타 몇 번은 걸리지 않고 사전 공격은 걸리는 선. */
	static final int MAX_FAILURES = 5;
	/** 실패 카운터와 잠금이 함께 사는 시간. */
	static final Duration WINDOW = Duration.ofMinutes(15);

	private final StringRedisTemplate redis;

	public LoginAttemptLimiter(StringRedisTemplate redis) {
		this.redis = redis;
	}

	/** 지금 이 계정의 로그인을 거절해야 하는가. 비밀번호 검사 <b>전에</b> 부른다. */
	public boolean isBlocked(String normalizedEmail) {
		try {
			String count = redis.opsForValue().get(key(normalizedEmail));
			return count != null && Integer.parseInt(count) >= MAX_FAILURES;
		} catch (DataAccessException | NumberFormatException e) {
			log.warn("login attempt limiter unavailable — proceeding without limit: {}", e.toString());
			return false;
		}
	}

	/**
	 * 실패를 하나 더한다. 실패마다 TTL 을 다시 건다.
	 *
	 * <p>첫 실패에만 걸면 INCR 과 EXPIRE 사이에서 Redis 가 끊길 때 TTL 없는 키가 남고,
	 * 이후 count 가 1 로 돌아오지 않아 그 계정은 <b>영구 잠금</b>이 된다 — 성공 로그인도 429 에
	 * 막혀 지울 수 없다. 잠긴 뒤의 시도는 {@link #isBlocked} 에서 거절돼 여기 오지 않으므로
	 * 잠금 시간이 늘어나지는 않는다.
	 */
	public void recordFailure(String normalizedEmail) {
		try {
			String key = key(normalizedEmail);
			redis.opsForValue().increment(key);
			redis.expire(key, WINDOW);
		} catch (DataAccessException e) {
			log.warn("login attempt limiter unavailable — failure not recorded: {}", e.toString());
		}
	}

	/** 성공했다. 지금까지의 실패는 잊는다. */
	public void reset(String normalizedEmail) {
		try {
			redis.delete(key(normalizedEmail));
		} catch (DataAccessException e) {
			log.warn("login attempt limiter unavailable — counter not reset: {}", e.toString());
		}
	}

	static String key(String normalizedEmail) {
		return KEY_PREFIX + digest(normalizedEmail == null ? "" : normalizedEmail);
	}

	private static String digest(String value) {
		try {
			byte[] hash = MessageDigest.getInstance("SHA-256")
					.digest(value.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(hash).substring(0, 32);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 not available", e);
		}
	}
}
