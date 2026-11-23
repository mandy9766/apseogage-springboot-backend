package com.ssafy.apseogage.gateway.auth.presentation;

import io.swagger.v3.oas.annotations.media.Schema;

/** AUTH-14 재설정 확정 요청 — <b>명세 전용 스키마</b>. */
@Schema(name = "PasswordResetConfirmRequest", description = "비밀번호 재설정 확정 (AUTH-14)")
public record PasswordResetConfirmRequest(

		@Schema(description = "메일 링크의 일회용 Token", example = "prt_01JT3K9M7XKPZ9WY2RTBCDEFGH.Qn7vXaYu...",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String token,

		@Schema(description = "새 비밀번호. 8~64자, 영문·숫자·특수문자 중 2종 이상", example = "NewExample!2026",
				minLength = 8, maxLength = 64, requiredMode = Schema.RequiredMode.REQUIRED)
		String newPassword) {
}
