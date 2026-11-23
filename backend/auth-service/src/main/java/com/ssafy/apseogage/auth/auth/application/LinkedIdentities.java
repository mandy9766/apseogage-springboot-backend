package com.ssafy.apseogage.auth.auth.application;

import java.time.Instant;
import java.util.List;

/**
 * 연결된 로그인 수단 목록 (AUTH-11 §2). 그대로 응답 본문이다.
 *
 * <p>내부 PK·비밀번호 Hash·CI 는 없다. {@code status} 는 항상 {@code ACTIVE} 다 — 해제는
 * 행 삭제라 {@code UNLINKED} 행이 남지 않는다 (Spec §요구사항과 차이).
 *
 * @param identityVerified {@code core.user_identity} 에 이 사용자의 CI 행이 있는가
 */
public record LinkedIdentities(List<Item> identities, boolean identityVerified) {

	/** @param removable 수단이 2개 이상일 때만 {@code true}. 마지막 하나는 지울 수 없다 */
	public record Item(
			String authIdentityId,
			String provider,
			String maskedIdentifier,
			String status,
			Instant linkedAt,
			Instant lastUsedAt,
			boolean removable) {
	}
}
