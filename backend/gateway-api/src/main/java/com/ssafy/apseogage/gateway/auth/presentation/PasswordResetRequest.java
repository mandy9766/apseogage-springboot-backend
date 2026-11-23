package com.ssafy.apseogage.gateway.auth.presentation;

import io.swagger.v3.oas.annotations.media.Schema;

/** AUTH-13 재설정 메일 요청 — <b>명세 전용 스키마</b>. */
@Schema(name = "PasswordResetRequest", description = "비밀번호 재설정 메일 요청 (AUTH-13)")
public record PasswordResetRequest(

		@Schema(description = "LOCAL 계정 이메일", format = "email", example = "owner@example.com",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String email) {
}
