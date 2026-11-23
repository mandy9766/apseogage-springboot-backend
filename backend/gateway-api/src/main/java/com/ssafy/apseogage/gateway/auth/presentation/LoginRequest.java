package com.ssafy.apseogage.gateway.auth.presentation;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * AUTH-03 이메일 로그인 요청 — <b>명세 전용 스키마</b>. Gateway 는 본문을 파싱하지 않고 Auth 로 넘긴다
 * ({@link SignupRequest} 와 같은 이유).
 */
@Schema(name = "LoginRequest", description = "이메일 로그인 요청 (AUTH-03)")
public record LoginRequest(

		@Schema(description = "로그인 이메일", format = "email", example = "owner@example.com",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String email,

		@Schema(description = "비밀번호", example = "Example!2026",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String password) {
}
