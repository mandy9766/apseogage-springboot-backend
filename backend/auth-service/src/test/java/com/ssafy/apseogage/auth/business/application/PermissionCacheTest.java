package com.ssafy.apseogage.auth.business.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.auth.PostgresTestSupport;
import com.ssafy.apseogage.auth.RedisTestSupport;
import com.ssafy.apseogage.auth.auth.application.AuthenticatedSession;
import com.ssafy.apseogage.auth.auth.application.LocalAuthService;
import com.ssafy.apseogage.auth.auth.application.SessionService;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.auth.infrastructure.AppUserRepository;
import com.ssafy.apseogage.auth.business.domain.MemberRole;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * 권한 조회와 Gateway 캐시 (AUTH-I01 · NFR-011 · S15P21A308-230).
 *
 * <p>실제 Redis 로 본다. 인메모리 대체품은 TTL 동작이 달라 "모든 키에 TTL 이 걸린다"를
 * 검증할 수 없다 (redis-cache §2).
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class PermissionCacheTest {

	private static final String KEY_PREFIX = "edge:perm:";
	/** Gateway 의 PermissionCacheContractTest 와 같은 파일이다. */
	private static final Path CONTRACT = Path.of(
			"..", "..", "docs", "api-spec", "internal", "fixtures",
			"auth-i01-permission-cache.json");

	@Autowired
	private PermissionService permissionService;
	@Autowired
	private BusinessService businessService;
	@Autowired
	private LocalAuthService localAuthService;
	@Autowired
	private SessionService sessionService;
	@Autowired
	private AppUserRepository userRepository;
	@Autowired
	private StringRedisTemplate redis;
	@Autowired
	private org.springframework.transaction.PlatformTransactionManager transactionManager;

	@Test
	@DisplayName("재사용 감지 캐시 삭제는 무효화 시각이 DB에 커밋된 뒤 실행한다")
	void refreshReuseEvictsOnlyAfterInvalidationCommit() {
		AuthenticatedSession first = localAuthService.signup(
				"reuse-commit-" + UUID.randomUUID() + "@example.com", "Example!2026", "김사장", true);
		sessionService.rotate(first.refreshToken());
		String key = KEY_PREFIX + first.userId().value();
		permissionService.permissionsOf(first.userId().value());

		new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(status -> {
			assertThatThrownBy(() -> sessionService.rotate(first.refreshToken())).isInstanceOf(BusinessException.class);
			// 커밋 전 삭제하면 concurrent cache miss가 아직 유효한 DB 값으로 캐시를 다시 채울 수 있다.
			assertThat(redis.hasKey(key)).as("커밋 전에는 삭제하지 않는다").isTrue();
		});
		assertThat(redis.hasKey(key)).as("커밋 후 기존 캐시는 남지 않는다").isFalse();
	}

	@Test
	@DisplayName("Refresh 재사용 오류 응답 후에도 Access 무효화 시각은 커밋되고 기존 Redis 권한은 제거된다")
	void refreshReuseCommitsInvalidationAndEvictsCachedPermissions() {
		String email = "reuse-" + UUID.randomUUID() + "@example.com";
		AuthenticatedSession first = localAuthService.signup(email, "Example!2026", "김사장", true);
		AuthenticatedSession rotated = sessionService.rotate(first.refreshToken());
		String userId = first.userId().value();
		assertThat(permissionService.permissionsOf(userId).sessionsInvalidatedAt()).isNull();
		assertThat(redis.hasKey(KEY_PREFIX + userId)).isTrue();

		assertThatThrownBy(() -> sessionService.rotate(first.refreshToken())).isInstanceOf(BusinessException.class);

		assertThat(userRepository.findByPublicId(userId).orElseThrow().sessionsInvalidatedAt()).isNotNull();
		assertThat(redis.hasKey(KEY_PREFIX + userId)).isFalse();
		assertThat(permissionService.permissionsOf(userId).sessionsInvalidatedAt()).isNotNull();
		assertThatThrownBy(() -> sessionService.rotate(rotated.refreshToken())).isInstanceOf(BusinessException.class);
	}

	@Test
	@DisplayName("권한 조회가 사업장·역할·최소 유지 잔액을 함께 준다")
	void permissionsCarryEverythingGatewayNeeds() {
		String userPublicId = newUser();
		long userId = internalId(userPublicId);
		String businessId = businessService
				.create(userId, UUID.randomUUID(), "로컬카페", "CAFE", 3_000_000L, null)
				.business().businessId();

		UserPermissions permissions = permissionService.permissionsOf(userPublicId);

		assertThat(permissions.userId()).isEqualTo(userPublicId);
		// Gateway 가 X-User-Id 에 쓸 숫자 ID (공통규약 §13.2).
		assertThat(permissions.internalUserId()).isEqualTo(userId);
		assertThat(permissions.businesses()).singleElement().satisfies(access -> {
			assertThat(access.businessId()).isEqualTo(businessId);
			assertThat(access.role()).isEqualTo(MemberRole.OWNER);
			// Simulation 접수가 쓰는 서버 소유 값이다. 원 단위 정수.
			assertThat(access.minimumReserveAmount()).isEqualTo(3_000_000L);
			// 매장은 아직 등록 경로가 없다.
			assertThat(access.primaryStoreId()).isNull();
			assertThat(access.storeIds()).isEmpty();
		});
	}

	@Test
	@DisplayName("조회하면 캐시가 채워지고 TTL 이 걸린다")
	void lookupFillsTheCacheWithTtl() {
		String userPublicId = newUser();

		permissionService.permissionsOf(userPublicId);

		String key = KEY_PREFIX + userPublicId;
		assertThat(redis.opsForValue().get(key)).isNotNull();
		Long ttl = redis.getExpire(key, TimeUnit.SECONDS);
		// TTL 없는 키를 만들지 않는다 (redis-cache §2). -1 은 "만료 없음"이다.
		assertThat(ttl).isNotNull().isPositive();
	}

	@Test
	@DisplayName("사업장을 만들면 그 사용자의 캐시가 지워진다")
	void creatingABusinessEvictsTheCache() {
		String userPublicId = newUser();
		long userId = internalId(userPublicId);
		permissionService.permissionsOf(userPublicId);
		assertThat(redis.opsForValue().get(KEY_PREFIX + userPublicId)).isNotNull();

		businessService.create(userId, UUID.randomUUID(), "로컬카페", "CAFE", 3_000_000L, null);

		// 지워져 있어야 새 사업장이 TTL 을 기다리지 않고 보인다.
		assertThat(redis.opsForValue().get(KEY_PREFIX + userPublicId)).isNull();
	}

	@Test
	@DisplayName("Auth 가 쓴 값이 공유 계약 파일과 같은 모양이다")
	void writtenValueMatchesTheSharedContract() throws Exception {
		String userPublicId = newUser();
		long userId = internalId(userPublicId);
		businessService.create(userId, UUID.randomUUID(), "로컬카페", "CAFE", 3_000_000L, null);

		permissionService.permissionsOf(userPublicId);

		// Gateway 가 읽는 계약 파일과 **키 집합이 같아야 한다.**
		// 한쪽이 필드를 바꾸면 여기와 PermissionCacheContractTest 가 함께 실패한다.
		JsonNode written = JsonMapper.builder().build()
				.readTree(redis.opsForValue().get(KEY_PREFIX + userPublicId));
		JsonNode contract = JsonMapper.builder().build()
				.readTree(Files.readString(CONTRACT, StandardCharsets.UTF_8));

		assertThat(fieldNames(written)).isEqualTo(fieldNames(contract));
		assertThat(fieldNames(written.get("businesses").get(0)))
				.isEqualTo(fieldNames(contract.get("businesses").get(0)));
	}

	private static List<String> fieldNames(JsonNode node) {
		List<String> names = new ArrayList<>();
		node.propertyNames().forEach(names::add);
		Collections.sort(names);
		return names;
	}

	@Test
	@DisplayName("캐시에 남는 JSON 이 Gateway 와의 계약대로다")
	void cachedValueMatchesTheContract() {
		String userPublicId = newUser();
		long userId = internalId(userPublicId);
		businessService.create(userId, UUID.randomUUID(), "로컬카페", "CAFE", 3_000_000L, null);

		permissionService.permissionsOf(userPublicId);

		String cached = redis.opsForValue().get(KEY_PREFIX + userPublicId);
		assertThat(cached)
				.contains("\"userId\":\"" + userPublicId + "\"")
				.contains("\"internalUserId\":" + userId)
				.contains("\"role\":\"OWNER\"")
				.contains("\"minimumReserveAmount\":3000000");
		// 키에도 값에도 개인정보가 없다 (redis-cache §4).
		assertThat(cached).doesNotContain("@example.com");
	}

	@Test
	@DisplayName("모르는 사용자는 빈 목록이다 — 존재 여부를 알려주지 않는다")
	void unknownUserGetsEmptyPermissions() {
		UserPermissions permissions = permissionService.permissionsOf("usr_UNKNOWN");

		assertThat(permissions.businesses()).isEmpty();
		assertThat(permissions.internalUserId()).isNull();
	}

	private String newUser() {
		AuthenticatedSession session = localAuthService.signup(
				"owner-" + UUID.randomUUID() + "@example.com", "Example!2026", "김사장", true);
		return session.userId().value();
	}

	private long internalId(String userPublicId) {
		return userRepository.findByPublicId(userPublicId).orElseThrow().internalId();
	}
}
