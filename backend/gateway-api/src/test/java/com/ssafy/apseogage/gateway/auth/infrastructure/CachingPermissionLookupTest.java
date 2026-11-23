package com.ssafy.apseogage.gateway.auth.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ssafy.apseogage.gateway.auth.application.AuthServiceClient;
import com.ssafy.apseogage.gateway.auth.application.UserPermissions;
import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

/**
 * 권한 조회 경로 (CLAUDE.md §5).
 *
 * <p>보려는 것은 셋이다 — 캐시 hit 면 Auth 를 부르지 않는다, miss·Redis 장애면 Auth 로
 * 간다, <b>둘 다 실패하면 통과시키지 않는다.</b>
 */
class CachingPermissionLookupTest {

	private static final String USER_ID = "usr_01JAV7K3M2Q8XZPWY4RTBCDEFG";
	private static final String KEY = "edge:perm:" + USER_ID;
	private static final String REQUEST_ID = "request-123";
	private static final String CACHED = """
			{"userId":"%s","internalUserId":42,"businesses":[
			 {"businessId":"biz_01","name":"로컬카페","role":"OWNER",
			  "primaryStoreId":null,"storeIds":[],"minimumReserveAmount":3000000,"internalBusinessId":31,"internalStoreIds":{}}]}"""
			.formatted(USER_ID);

	private StringRedisTemplate redis;
	private ValueOperations<String, String> values;
	private AuthServiceClient authServiceClient;
	private CachingPermissionLookup lookup;

	@BeforeEach
	@SuppressWarnings("unchecked")
	void setUp() {
		redis = mock(StringRedisTemplate.class);
		values = mock(ValueOperations.class);
		when(redis.opsForValue()).thenReturn(values);
		authServiceClient = mock(AuthServiceClient.class);
		lookup = new CachingPermissionLookup(redis, authServiceClient);
	}

	@Test
	void olderCacheWithoutNumericMappingRefreshesFromAuthWithoutWriting() {
		when(values.get(KEY)).thenReturn(CACHED.replace(",\"internalBusinessId\":31,\"internalStoreIds\":{}", ""));
		UserPermissions fresh = permissions();
		when(authServiceClient.permissions(USER_ID, REQUEST_ID)).thenReturn(fresh);
		assertThat(lookup.of(USER_ID, REQUEST_ID)).isSameAs(fresh);
		verify(authServiceClient).permissions(USER_ID, REQUEST_ID);
		verify(values, never()).set(any(), any());
		verify(values, never()).set(any(), any(), any());
	}

	@Test
	@DisplayName("캐시가 있으면 Auth 를 부르지 않는다")
	void cacheHitSkipsAuth() {
		when(values.get(KEY)).thenReturn(CACHED);

		UserPermissions permissions = lookup.of(USER_ID, REQUEST_ID);

		assertThat(permissions.internalUserId()).isEqualTo(42L);
		assertThat(permissions.access("biz_01")).isPresent();
		verify(authServiceClient, never()).permissions(any(), any());
	}

	@Test
	@DisplayName("캐시가 없으면 Auth 로 채운다 — Gateway 는 쓰지 않는다")
	void cacheMissAsksAuthAndNeverWritesBack() {
		when(values.get(KEY)).thenReturn(null);
		when(authServiceClient.permissions(USER_ID, REQUEST_ID)).thenReturn(permissions());

		assertThat(lookup.of(USER_ID, REQUEST_ID).internalUserId()).isEqualTo(42L);

		// Auth 가 유일한 writer 다 (NFR-011). Gateway 가 채우면 writer 가 둘이 된다.
		verify(values, never()).set(any(), any());
		verify(values, never()).set(any(), any(), any());
	}

	@Test
	@DisplayName("Redis 가 죽어도 Auth 로 답한다 — 느려질 뿐이다")
	void redisOutageFallsBackToAuth() {
		when(values.get(KEY)).thenThrow(new RedisConnectionFailureException("down"));
		when(authServiceClient.permissions(USER_ID, REQUEST_ID)).thenReturn(permissions());

		assertThat(lookup.of(USER_ID, REQUEST_ID).internalUserId()).isEqualTo(42L);
	}

	@Test
	@DisplayName("읽을 수 없는 캐시 값은 miss 로 다룬다")
	void unreadableCacheIsTreatedAsMiss() {
		when(values.get(KEY)).thenReturn("not json");
		when(authServiceClient.permissions(USER_ID, REQUEST_ID)).thenReturn(permissions());

		assertThat(lookup.of(USER_ID, REQUEST_ID).internalUserId()).isEqualTo(42L);
	}

	/** 여기서 "일단 통과"시키면 남의 사업장 데이터가 나간다. */
	@Test
	@DisplayName("Redis 와 Auth 가 모두 실패하면 fail-closed 다")
	void bothDownFailsClosed() {
		when(values.get(KEY)).thenThrow(new RedisConnectionFailureException("down"));
		when(authServiceClient.permissions(USER_ID, REQUEST_ID))
				.thenThrow(new BusinessException(ErrorCode.SERVICE_UNAVAILABLE));

		assertThatThrownBy(() -> lookup.of(USER_ID, REQUEST_ID))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.SERVICE_UNAVAILABLE);
	}

	@Test
	@DisplayName("Auth 가 예상 못 한 예외를 던져도 통과시키지 않는다")
	void unexpectedAuthFailureAlsoFailsClosed() {
		when(values.get(KEY)).thenReturn(null);
		when(authServiceClient.permissions(USER_ID, REQUEST_ID))
				.thenThrow(new IllegalStateException("boom"));

		assertThatThrownBy(() -> lookup.of(USER_ID, REQUEST_ID))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.SERVICE_UNAVAILABLE);
	}

	private static UserPermissions permissions() {
		return new UserPermissions(USER_ID, 42L, List.of(new UserPermissions.BusinessAccess(
				"biz_01", "로컬카페", "OWNER", null, List.of(), 3_000_000L)));
	}
}
