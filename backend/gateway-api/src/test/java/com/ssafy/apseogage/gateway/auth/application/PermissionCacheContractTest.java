package com.ssafy.apseogage.gateway.auth.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * 권한 캐시 JSON 계약 (AUTH-I01).
 *
 * <p><b>이 테스트가 없으면 두 서비스가 조용히 어긋난다.</b> Auth 가 쓰고 Gateway 가 읽는
 * Redis 값은 같은 키를 공유하지만 코드 의존이 없다 (의도한 것 — 서비스 간 컴파일 의존을
 * 만들지 않는다). 한쪽이 필드 이름이나 타입을 바꿔도 각자의 테스트는 계속 통과하고,
 * 깨지는 것은 배포 뒤 역직렬화 시점이다.
 *
 * <p>그래서 <b>계약 파일 하나</b>를 두고 양쪽이 그것을 읽는다. Auth 쪽 짝은
 * {@code PermissionCacheTest.writtenValueMatchesTheSharedContract} 다 — 한쪽을 바꾸면
 * 반대쪽이 실패한다.
 */
class PermissionCacheContractTest {

	/** 두 모듈이 같은 파일을 본다. 모듈 경로 기준 상대 위치다. */
	static final Path CONTRACT =
			Path.of("..", "..", "docs", "api-spec", "internal", "fixtures",
					"auth-i01-permission-cache.json");

	@Test
	@DisplayName("계약 JSON 이 Gateway 의 UserPermissions 로 그대로 읽힌다")
	void contractJsonDeserializesIntoGatewayRecord() throws Exception {
		String json = Files.readString(CONTRACT, StandardCharsets.UTF_8);

		UserPermissions permissions =
				JsonMapper.builder().build().readValue(json, UserPermissions.class);

		assertThat(permissions.userId()).isEqualTo("usr_01JAV7K3M2Q8XZPWY4RTBCDEFG");
		// X-User-Id 에 쓰는 값이다. null 이면 모든 사업장 요청이 401 이 된다.
		assertThat(permissions.internalUserId()).isEqualTo(42L);
		assertThat(permissions.access("biz_01JAV8Q3M7XKPZ9WY2RTBCDEF"))
				.isPresent()
				.hasValueSatisfying(access -> {
					assertThat(access.role()).isEqualTo("OWNER");
					// 금액은 원 단위 정수다 (FR-NORM-003).
					assertThat(access.minimumReserveAmount()).isEqualTo(3_000_000L);
					assertThat(access.primaryStoreId()).isEqualTo("str_01JAV9K3M2Q8XZPWY4RTBCDEF");
					assertThat(access.storeIds()).containsExactly("str_01JAV9K3M2Q8XZPWY4RTBCDEF");
				});
	}

	@Test
	@DisplayName("모르는 사업장은 비어 있다 — Ownership 판정이 이 값으로 막는다")
	void unknownBusinessIsAbsent() throws Exception {
		UserPermissions permissions = JsonMapper.builder().build()
				.readValue(Files.readString(CONTRACT, StandardCharsets.UTF_8),
						UserPermissions.class);

		assertThat(permissions.access("biz_SOMEONE_ELSE")).isEmpty();
	}
}
