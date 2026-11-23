package com.ssafy.apseogage.gateway.auth.presentation;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * AUTH-08 본인인증 시작 요청 — <b>명세 전용 스키마</b>.
 *
 * <p>{@link SignupRequest} 와 같은 이유로 둔다. Gateway 는 본문을 역직렬화하지 않고
 * 그대로 Auth 로 넘긴다. 검증 규칙은 Auth 가 소유한다.
 */
@Schema(name = "IdentityVerificationStartRequest", description = "본인인증 시작 요청 (AUTH-08)")
public record IdentityVerificationStartRequest(

		@Schema(description = "본인인증 목적", example = "ACCOUNT_LINK",
				allowableValues = {"ACCOUNT_LINK", "IDENTITY_CONFIRM"},
				requiredMode = Schema.RequiredMode.REQUIRED)
		String purpose,

		@Schema(description = "인증 완료 후 복귀 URL. 서버는 보관만 하고 관여하지 않는다",
				example = "https://app.example.com/mypage/link",
				requiredMode = Schema.RequiredMode.NOT_REQUIRED)
		String redirectUrl) {
}
