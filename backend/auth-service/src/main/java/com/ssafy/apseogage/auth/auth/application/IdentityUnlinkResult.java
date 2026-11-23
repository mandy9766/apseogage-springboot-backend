package com.ssafy.apseogage.auth.auth.application;

import java.time.Instant;

/**
 * 로그인 수단 해제 결과 (AUTH-12 §2). 그대로 응답 본문이다.
 *
 * @param status 항상 {@code UNLINKED} — "이 요청으로 해제됐다"는 뜻이다. 행은 지워졌다
 * @param remainingIdentities 남은 수단 수. 1 이상이다 — 0 이 될 요청은 거절된다
 */
public record IdentityUnlinkResult(
		String authIdentityId,
		String provider,
		String status,
		int remainingIdentities,
		Instant unlinkedAt) {
}
