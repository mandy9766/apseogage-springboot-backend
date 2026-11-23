package com.ssafy.apseogage.auth.auth.application;

import java.time.Instant;

/**
 * 본인인증 발급 결과 (AUTH-08).
 *
 * @param created 이번에 새로 발급했는가. 같은 {@code Idempotency-Key} 재요청이면
 *     {@code false} 이고 Controller 가 {@code 201} 대신 {@code 200} 을 준다
 */
public record VerificationStart(
		String identityVerificationId,
		String storeId,
		String channelKey,
		Instant expiresAt,
		boolean created) {
}
