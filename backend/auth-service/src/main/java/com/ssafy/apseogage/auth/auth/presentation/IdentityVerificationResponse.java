package com.ssafy.apseogage.auth.auth.presentation;

import com.ssafy.apseogage.auth.auth.application.VerificationStart;
import java.time.Instant;

/**
 * 본인인증 발급 응답 (AUTH-08 §2).
 *
 * <p>{@code status} 는 항상 {@code READY} 다. 이 시점에는 사용자가 아직 인증 창을 열지도
 * 않았다 — PortOne 을 부르지 않으므로 다른 값이 나올 수 없다.
 */
public record IdentityVerificationResponse(
		String identityVerificationId,
		String storeId,
		String channelKey,
		String status,
		Instant expiresAt) {

	private static final String READY = "READY";

	public static IdentityVerificationResponse of(VerificationStart start) {
		return new IdentityVerificationResponse(
				start.identityVerificationId(),
				start.storeId(),
				start.channelKey(),
				READY,
				start.expiresAt());
	}
}
