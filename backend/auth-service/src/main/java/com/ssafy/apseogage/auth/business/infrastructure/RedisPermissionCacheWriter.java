package com.ssafy.apseogage.auth.business.infrastructure;

import com.ssafy.apseogage.auth.business.application.PermissionCacheWriter;
import com.ssafy.apseogage.auth.business.application.UserPermissions;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * 권한 캐시 Redis 구현 (S15P21A308-230 의 실사용처).
 *
 * <p><b>키:</b> {@code edge:perm:{userPublicId}} — 소비자가 Gateway(Edge)라 그쪽
 * 네임스페이스를 쓴다. 값은 {@link UserPermissions} 를 그대로 직렬화한 JSON 이고,
 * <b>이 JSON 모양이 Gateway 와의 계약</b>이다 (docs/api-spec/internal/auth.md AUTH-I01).
 *
 * <p><b>TTL 은 반드시 건다</b> (redis-cache §2). 무효화는 {@link #evict} 가 먼저 하고
 * TTL 은 그것이 실패했을 때의 상한이다.
 *
 * <p><b>Redis 장애를 요청 실패로 만들지 않는다</b> (redis-cache §5). 캐시는 왕복을 줄이는
 * 수단이지 정답의 출처가 아니다 — Auth 의 정답은 {@code core} 다. 다만 못 지운 경우는
 * 오래된 권한이 남는 것이라 {@code warn} 으로 남긴다.
 *
 * <p>키에 개인정보를 넣지 않는다. {@code usr_ULID} 는 공개 ID 다 (redis-cache §4).
 */
@Component
public class RedisPermissionCacheWriter implements PermissionCacheWriter {

	private static final Logger log = LoggerFactory.getLogger(RedisPermissionCacheWriter.class);
	static final String KEY_PREFIX = "edge:perm:";

	private final StringRedisTemplate redis;
	private final ObjectMapper objectMapper;
	private final Duration ttl;

	public RedisPermissionCacheWriter(
			StringRedisTemplate redis,
			@Value("${apseogage.auth.permission-cache.ttl}") Duration ttl) {
		this.redis = redis;
		this.objectMapper = JsonMapper.builder().build();
		if (ttl == null || ttl.isZero() || ttl.isNegative()) {
			// TTL 없는 키를 만들지 않는다. 설정이 비면 기동에서 막는다.
			throw new IllegalStateException("OWNERSHIP_CACHE_TTL_SECONDS must be positive");
		}
		this.ttl = ttl;
	}

	@Override
	public void put(UserPermissions permissions) {
		try {
			redis.opsForValue().set(
					key(permissions.userId()),
					objectMapper.writeValueAsString(permissions),
					ttl);
		} catch (RuntimeException e) {
			log.warn("권한 캐시 쓰기 실패 userId={}", permissions.userId(), e);
		}
	}

	@Override
	public void evict(String userPublicId) {
		try {
			redis.delete(key(userPublicId));
		} catch (RuntimeException e) {
			// 지우지 못했다. 최대 TTL 동안 Gateway 가 옛 권한을 본다.
			log.warn("권한 캐시 삭제 실패 — 최대 {}초 동안 이전 권한이 유지된다 userId={}",
					ttl.toSeconds(), userPublicId, e);
		}
	}

	private static String key(String userPublicId) {
		return KEY_PREFIX + userPublicId;
	}
}
