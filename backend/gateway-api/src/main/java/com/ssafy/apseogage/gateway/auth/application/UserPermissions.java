package com.ssafy.apseogage.gateway.auth.application;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Auth 가 준 사용자 권한 (AUTH-I01).
 *
 * <p><b>이 모양이 Auth 와의 계약이다.</b> Redis 캐시에 같은 JSON 이 들어 있고 Auth 가
 * 유일한 writer 다 (NFR-011) — 필드를 바꾸려면 양쪽을 같이 바꾼다
 * (docs/api-spec/internal/auth.md AUTH-I01).
 *
 * <p>Auth 와 코드를 공유하지 않는다. 서비스 간 컴파일 의존을 만들면 한쪽 배포가 다른 쪽을
 * 잡아둔다 — {@code ErrorResponse}·{@code ApiPaths} 와 같은 이유다.
 *
 * @param internalUserId 내부 헤더 {@code X-User-Id} 에 쓸 숫자 ID (공통규약 §13.2).
 *     모르는 사용자면 {@code null}
 * @param sessionsInvalidatedAt 과거 캐시 계약과의 호환·감사 정보이며 세션 폐기 판정에는 쓰지 않는다.
 *     로그아웃·비밀번호 재설정·연결 해제가 올린다. 한 번도 없었으면 {@code null}
 */
public record UserPermissions(
		String userId, Long internalUserId, Instant sessionsInvalidatedAt,
		List<BusinessAccess> businesses) {

	/** 세션 무효화 이력이 없는 사용자. Auth 가 이 필드를 보내기 전 형식과도 호환된다. */
	public UserPermissions(String userId, Long internalUserId, List<BusinessAccess> businesses) {
		this(userId, internalUserId, null, businesses);
	}

	public UserPermissions {
		businesses = businesses == null ? List.of() : List.copyOf(businesses);
	}

	/** 그 사업장에 접근할 수 있으면 권한을, 아니면 비어 있다. */
	public Optional<BusinessAccess> access(String businessId) {
		return businesses.stream()
				.filter(access -> access.businessId().equals(businessId))
				.findFirst();
	}

	public record BusinessAccess(
			String businessId,
			String name,
			String role,
			String primaryStoreId,
			List<String> storeIds,
			long minimumReserveAmount,
			Long internalBusinessId,
			Map<String, Long> internalStoreIds) {

		public BusinessAccess(String businessId, String name, String role, String primaryStoreId,
				List<String> storeIds, long minimumReserveAmount) {
			this(businessId, name, role, primaryStoreId, storeIds, minimumReserveAmount, null, Map.of());
		}

		public BusinessAccess {
			storeIds = storeIds == null ? List.of() : List.copyOf(storeIds);
			internalStoreIds = internalStoreIds == null ? Map.of() : Map.copyOf(internalStoreIds);
		}

		public boolean hasInternalMapping() {
			return internalBusinessId != null && internalBusinessId > 0
					&& storeIds.stream().allMatch(id -> internalStoreIds.get(id) != null && internalStoreIds.get(id) > 0);
		}
	}
}
