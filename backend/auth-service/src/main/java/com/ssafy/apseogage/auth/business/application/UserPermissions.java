package com.ssafy.apseogage.auth.business.application;

import java.time.Instant;
import java.util.List;

/**
 * 한 사용자의 전체 접근 권한 (AUTH-I01).
 *
 * <p><b>단건이 아니라 전체를 준다.</b> 이 응답의 용도가 Gateway 권한 캐시를 채우는 것이라
 * 단건이면 사업장 수만큼 호출이 늘고, 자영업자의 사업장 수는 한 자릿수다.
 *
 * <p>{@code internalUserId} 가 여기 있는 이유는 공통규약 §13.2 가 {@code X-User-Id} 를
 * <b>내부 숫자 ID</b> 로 정했기 때문이다. Gateway 는 DB 를 갖지 않아 {@code usr_} 공개
 * ID 를 숫자로 바꿀 수 없고, 그것 하나 때문에 매 요청 Auth 를 한 번 더 부를 수는 없다.
 * 권한을 받는 김에 같이 받는다.
 *
 * <p><b>이 값은 내부 헤더에만 쓴다.</b> 공개 응답에 넣지 않는다 (공통규약 §5).
 * 모르는 사용자면 {@code null} 이다.
 *
 * <p>권한이 없는 사용자도 빈 목록으로 답한다. "그런 사용자 없음"과 구분하지 않는다 —
 * Gateway 는 어느 쪽이든 통과시키지 않는다.
 */
public record UserPermissions(
		String userId, Long internalUserId, Instant sessionsInvalidatedAt,
		List<BusinessAccess> businesses) {

	public UserPermissions {
		businesses = List.copyOf(businesses);
	}
}
