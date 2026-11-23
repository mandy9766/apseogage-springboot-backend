package com.ssafy.apseogage.gateway.auth.presentation;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * AUTH-12 로그인 수단 해제 응답 — <b>명세 전용 스키마</b>. 실제 본문은 Auth 가 만든다.
 */
@Schema(name = "IdentityUnlinkResponse", description = "로그인 수단 해제 결과 (AUTH-12)")
public record IdentityUnlinkResponse(

		@Schema(description = "해제된 로그인 수단 공개 ID", example = "aid_01JT5AM7XKPZ9WY2RTBCDEFGH",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String authIdentityId,

		@Schema(description = "해제된 제공자", example = "KAKAO", allowableValues = {"LOCAL", "TOSS", "KAKAO"},
				requiredMode = Schema.RequiredMode.REQUIRED)
		String provider,

		@Schema(description = "변경된 상태", example = "UNLINKED", allowableValues = {"UNLINKED"},
				requiredMode = Schema.RequiredMode.REQUIRED)
		String status,

		@Schema(description = "남은 로그인 수단 수 (1 이상)", example = "1",
				requiredMode = Schema.RequiredMode.REQUIRED)
		int remainingIdentities,

		@Schema(description = "해제 시각", example = "2026-09-05T12:30:00+09:00", format = "date-time",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String unlinkedAt) {
}
