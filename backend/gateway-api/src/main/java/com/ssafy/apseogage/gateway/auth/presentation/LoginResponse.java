package com.ssafy.apseogage.gateway.auth.presentation;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * AUTH-03 이메일 로그인 응답 — <b>명세 전용 스키마</b>.
 *
 * <p>{@link SignupResponse} 와 모양이 같지만 따로 둔다. {@code isNewUser} 가 여기서는 항상
 * {@code false} 다 — 하나로 합치면 프론트 타입의 설명이 한쪽에 틀린다
 * ({@link SocialLoginResponse} 를 따로 둔 것과 같은 이유).
 *
 * <p><b>Auth 가 지금 실제로 돌려주는 필드만 적는다.</b> 계약의 {@code user.businessId} 와
 * {@code onboardingStep} 은 아직 없다.
 */
@Schema(name = "LoginResponse", description = "이메일 로그인 응답 (AUTH-03)")
public record LoginResponse(

		@Schema(description = "액세스 토큰 (30분)", example = "eyJhbGciOiJSUzI1NiJ9...",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String accessToken,

		@Schema(description = "리프레시 토큰 (14일). 형식에 의존하지 않는 불투명 값",
				example = "8xKq2mVnR4tZ7yBw1cLdE6sHgJfKpQnM3vXaYuTiObP",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String refreshToken,

		@Schema(description = "토큰 타입. 항상 Bearer", example = "Bearer",
				allowableValues = "Bearer", requiredMode = Schema.RequiredMode.REQUIRED)
		String tokenType,

		@Schema(description = "액세스 토큰 만료까지 남은 초", example = "1800",
				minimum = "1", requiredMode = Schema.RequiredMode.REQUIRED)
		long expiresIn,

		@Schema(description = "로그인은 항상 false", example = "false",
				requiredMode = Schema.RequiredMode.REQUIRED)
		boolean isNewUser,

		@Schema(description = "로그인한 사용자", requiredMode = Schema.RequiredMode.REQUIRED)
		User user,

		@ArraySchema(
				arraySchema = @Schema(description = "연결된 로그인 수단", example = "[\"LOCAL\"]",
						requiredMode = Schema.RequiredMode.REQUIRED),
				schema = @Schema(allowableValues = {"LOCAL", "TOSS", "KAKAO"}))
		List<String> linkedProviders) {

	@Schema(name = "LoginResponseUser", description = "로그인한 사용자")
	public record User(

			@Schema(description = "사용자 공개 ID. 내부 PK 를 노출하지 않는다 (공통규약 §5)",
					example = "usr_01JAV7K3M2Q8XZPWY4RTBCDEFG",
					requiredMode = Schema.RequiredMode.REQUIRED)
			String userId,

			@Schema(description = "가입 이메일", format = "email", example = "owner@example.com",
					requiredMode = Schema.RequiredMode.REQUIRED)
			String email,

			@Schema(description = "표시명", example = "김사장",
					requiredMode = Schema.RequiredMode.REQUIRED)
			String nickname) {
	}
}
