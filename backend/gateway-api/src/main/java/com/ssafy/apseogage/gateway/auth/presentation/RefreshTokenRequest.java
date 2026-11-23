package com.ssafy.apseogage.gateway.auth.presentation;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * AUTH-05 토큰 재발급 · AUTH-07 로그아웃 요청 — <b>명세 전용 스키마</b>. 둘 다 Refresh Token 하나다.
 */
@Schema(name = "RefreshTokenRequest", description = "토큰 재발급·로그아웃 요청 (AUTH-05 · AUTH-07)")
public record RefreshTokenRequest(

		@Schema(description = "리프레시 토큰", example = "8xKq2mVnR4tZ7yBw1cLdE6sHgJfKpQnM3vXaYuTiObP",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String refreshToken) {
}
