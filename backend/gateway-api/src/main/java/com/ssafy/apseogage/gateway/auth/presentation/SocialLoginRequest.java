package com.ssafy.apseogage.gateway.auth.presentation;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * AUTH-04 소셜 로그인 요청 — <b>명세 전용 스키마</b>.
 *
 * <p>{@link SignupRequest} 와 같은 이유로 둔다. Gateway 는 본문을 역직렬화하지 않고
 * 그대로 Auth 로 넘긴다. 검증 규칙은 Auth 가 소유한다.
 */
@Schema(name = "SocialLoginRequest", description = "토스·카카오 로그인 요청 (AUTH-04)")
public record SocialLoginRequest(

		@Schema(description = "소셜 제공자", example = "KAKAO",
				allowableValues = {"TOSS", "KAKAO"},
				requiredMode = Schema.RequiredMode.REQUIRED)
		String provider,

		@Schema(description = "제공자 인가 코드", example = "AC_7c9d2f1a8b",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String authorizationCode,

		@Schema(description = "인가 코드를 받은 리다이렉트 URI. 제공자에 등록된 값과 같아야 한다",
				example = "https://app.example.com/oauth/callback",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String redirectUri,

		@Schema(description = "세션 구분용 기기 ID. 지금은 보관하지 않는다 (BE-040 범위)",
				example = "web-chrome-01",
				requiredMode = Schema.RequiredMode.NOT_REQUIRED)
		String deviceId) {
}
