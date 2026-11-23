package com.ssafy.apseogage.gateway.auth.infrastructure;

import com.ssafy.apseogage.gateway.auth.application.AuthServiceClient;
import com.ssafy.apseogage.gateway.auth.application.PermissionLookup;
import com.ssafy.apseogage.gateway.auth.application.UserPermissions;
import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * 권한 캐시 read-only 구현 (CLAUDE.md §5 · S15P21A308-230).
 *
 * <p><b>Gateway 는 이 캐시에 쓰지 않는다.</b> Auth 가 유일한 writer 다 (NFR-011).
 * 여기서 miss 를 직접 채우면 두 writer 가 생기고, 권한이 바뀔 때 누가 지워야 하는지가
 * 사라진다. miss 면 Auth 를 부르고, <b>채우는 것도 Auth 가 한다.</b>
 *
 * <p><b>DB 로 fallback 하지 않는다.</b> Gateway 는 DB 커넥션을 갖지 않는다.
 *
 * <p><b>둘 다 실패하면 fail-closed 다.</b> 권한을 확인하지 못한 요청을 통과시키지 않는다 —
 * 여기서 "일단 통과"시키면 남의 사업장 데이터가 나간다.
 */
@Component
public class CachingPermissionLookup implements PermissionLookup {

	private static final Logger log = LoggerFactory.getLogger(CachingPermissionLookup.class);
	/** Auth 의 {@code RedisPermissionCacheWriter} 와 같은 키여야 한다. */
	static final String KEY_PREFIX = "edge:perm:";

	private final StringRedisTemplate redis;
	private final AuthServiceClient authServiceClient;
	private final ObjectMapper objectMapper;

	public CachingPermissionLookup(
			StringRedisTemplate redis, AuthServiceClient authServiceClient) {
		this.redis = redis;
		this.authServiceClient = authServiceClient;
		this.objectMapper = JsonMapper.builder().build();
	}

	@Override
	public UserPermissions of(String userPublicId, String requestId) {
		UserPermissions cached = fromCache(userPublicId);
		if (cached != null && cached.userId().equals(userPublicId)
				&& cached.businesses().stream().allMatch(UserPermissions.BusinessAccess::hasInternalMapping)) {
			return cached;
		}
		try {
			return authServiceClient.permissions(userPublicId, requestId);
		} catch (BusinessException e) {
			throw e;
		} catch (RuntimeException e) {
			log.warn("권한 조회 실패 — 요청을 통과시키지 않는다 userId={}", userPublicId, e);
			throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
		}
	}

	/**
	 * 캐시에서 읽는다. 없거나 Redis 가 죽었으면 {@code null} 이다.
	 *
	 * <p>Redis 장애는 miss 와 같게 다룬다 — 느려질 뿐 Auth 가 답할 수 있다.
	 * 여기서 예외를 올리면 Redis 하나 때문에 전체가 멈춘다 (redis-cache §5).
	 *
	 * <p>읽을 수 없는 값이 들어 있어도 miss 다. 캐시 내용 때문에 인증 경로가 막히면
	 * 고치는 동안 서비스 전체가 죽는다.
	 */
	private UserPermissions fromCache(String userPublicId) {
		try {
			String cached = redis.opsForValue().get(KEY_PREFIX + userPublicId);
			return cached == null ? null : objectMapper.readValue(cached, UserPermissions.class);
		} catch (RuntimeException e) {
			log.warn("권한 캐시 읽기 실패 — Auth 로 조회한다 userId={}", userPublicId, e);
			return null;
		}
	}
}
