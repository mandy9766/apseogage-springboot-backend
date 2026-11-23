package com.ssafy.apseogage.gateway.auth.presentation;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * AUTH-05 토큰 재발급 응답 — <b>명세 전용 스키마</b>. Rotation 이라 {@code refreshToken} 도 새 값이다.
 */
@Schema(name = "RefreshTokenResponse", description = "토큰 재발급 응답 (AUTH-05)")
public record RefreshTokenResponse(

		@Schema(description = "새 액세스 토큰 (30분)", example = "eyJhbGciOiJSUzI1NiJ9...",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String accessToken,

		@Schema(description = "새 리프레시 토큰 (14일). 이전 값은 폐기됐다",
				example = "Qn7vXaYuTiObP4tZ7yBw1cLdE6sHgJfKpQnM3vXa",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String refreshToken,

		@Schema(description = "토큰 타입. 항상 Bearer", example = "Bearer",
				allowableValues = "Bearer", requiredMode = Schema.RequiredMode.REQUIRED)
		String tokenType,

		@Schema(description = "액세스 토큰 만료까지 남은 초", example = "1800",
				minimum = "1", requiredMode = Schema.RequiredMode.REQUIRED)
		long expiresIn) {
}
