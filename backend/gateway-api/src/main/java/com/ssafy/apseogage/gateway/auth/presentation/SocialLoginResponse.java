package com.ssafy.apseogage.gateway.auth.presentation;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * AUTH-04 소셜 로그인 응답 — <b>명세 전용 스키마</b>.
 *
 * <p>{@link SignupResponse} 와 모양이 같지만 따로 둔다. 두 가지가 다르다:
 * {@code isNewUser} 가 여기서는 {@code false} 일 수 있고, 제공자가 이메일 제공 동의를
 * 받지 않았으면 {@code user.email} 이 {@code null} 이다. 하나로 합치면 프론트 타입이
 * 이메일을 항상 있는 값으로 알려준다.
 *
 * <p><b>Auth 가 지금 실제로 돌려주는 필드만 적는다.</b> 계약의 {@code user.businessId} 와
 * {@code onboardingStep} 은 아직 없다 — 대표 사업장은 사업장 조회·선택(S15P21A308-333)이,
 * 온보딩 단계는 Financial 연동이 채운다.
 */
@Schema(name = "SocialLoginResponse", description = "토스·카카오 로그인 응답 (AUTH-04)")
public record SocialLoginResponse(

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

		@Schema(description = "이번 요청으로 사용자가 새로 만들어졌는지. "
				+ "true 면 온보딩으로 보낸다", example = "true",
				requiredMode = Schema.RequiredMode.REQUIRED)
		boolean isNewUser,

		@Schema(description = "로그인한 사용자", requiredMode = Schema.RequiredMode.REQUIRED)
		User user,

		@ArraySchema(
				arraySchema = @Schema(description = "연결된 로그인 수단", example = "[\"KAKAO\"]",
						requiredMode = Schema.RequiredMode.REQUIRED),
				schema = @Schema(allowableValues = {"LOCAL", "TOSS", "KAKAO"}))
		List<String> linkedProviders) {

	@Schema(name = "SocialLoginResponseUser", description = "로그인한 사용자")
	public record User(

			@Schema(description = "사용자 공개 ID. 어떤 수단으로 로그인해도 같다 (FR-AUTH-008)",
					example = "usr_01JAV7K3M2Q8XZPWY4RTBCDEFG",
					requiredMode = Schema.RequiredMode.REQUIRED)
			String userId,

			@Schema(description = "대표 이메일. 제공자가 주지 않으면 null",
					format = "email", example = "owner@example.com", nullable = true,
					requiredMode = Schema.RequiredMode.NOT_REQUIRED)
			String email,

			@Schema(description = "표시명. 제공자가 주지 않으면 기본값이 들어간다",
					example = "김사장", requiredMode = Schema.RequiredMode.REQUIRED)
			String nickname) {
	}
}
