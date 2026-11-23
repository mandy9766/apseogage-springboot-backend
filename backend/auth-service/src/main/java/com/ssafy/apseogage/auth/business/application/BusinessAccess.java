package com.ssafy.apseogage.auth.business.application;

import com.ssafy.apseogage.auth.business.domain.MemberRole;
import java.util.List;
import java.util.Map;

/**
 * 사용자가 접근할 수 있는 사업장 하나 (AUTH-I01).
 *
 * <p>{@code minimumReserveAmount} 가 여기 있는 이유는 Simulation 접수 때문이다.
 * Gateway 는 어차피 이 사업장의 권한을 확인하므로 같은 응답에 실으면 왕복이 늘지 않는다.
 * <b>서버가 가진 값</b>이며 외부 Client 가 보낸 값이나 0원 기본값을 쓰지 않는다.
 *
 * <p>금액은 원 단위 정수다 (FR-NORM-003).
 */
public record BusinessAccess(
		String businessId,
		String name,
		MemberRole role,
		String primaryStoreId,
		List<String> storeIds,
		long minimumReserveAmount,
		Long internalBusinessId,
		Map<String, Long> internalStoreIds) {
	public BusinessAccess(String businessId, String name, MemberRole role, String primaryStoreId,
			List<String> storeIds, long minimumReserveAmount) {
		this(businessId, name, role, primaryStoreId, storeIds, minimumReserveAmount, null, Map.of());
	}
}
