package com.ssafy.apseogage.gateway.auth.presentation;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * AUTH-08 본인인증 시작 응답 — <b>명세 전용 스키마</b>.
 *
 * <p>실제 본문은 Auth 가 만들고 Gateway 는 그대로 보존한다.
 */
@Schema(name = "IdentityVerificationStartResponse", description = "본인인증 시작 응답 (AUTH-08)")
public record IdentityVerificationStartResponse(

		@Schema(description = "PortOne 본인인증 식별자. 서버가 생성해 SDK 호출에 그대로 넘긴다",
				example = "iv_01JT3K9M7XKPZ9WY2RTBCDEFGH",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String identityVerificationId,

		@Schema(description = "PortOne 상점 ID", example = "store-4a2b1c8d",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String storeId,

		@Schema(description = "본인인증 채널 키", example = "channel-key-9f1c3a5e",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String channelKey,

		@Schema(description = "본인인증 상태. 발급 직후는 항상 READY", example = "READY",
				allowableValues = {"READY"},
				requiredMode = Schema.RequiredMode.REQUIRED)
		String status,

		@Schema(description = "인증 요청 만료 시각 (발급 후 10분)",
				example = "2026-09-05T12:20:00+09:00", format = "date-time",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String expiresAt) {
}
