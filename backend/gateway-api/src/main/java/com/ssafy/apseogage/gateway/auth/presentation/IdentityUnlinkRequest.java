package com.ssafy.apseogage.gateway.auth.presentation;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * AUTH-12 로그인 수단 해제 요청 — <b>명세 전용 스키마</b>. Gateway 는 본문을 파싱하지 않고 Auth 로 넘긴다.
 */
@Schema(name = "IdentityUnlinkRequest", description = "로그인 수단 해제 요청 (AUTH-12)")
public record IdentityUnlinkRequest(

		@Schema(description = "재인증. 없으면 401 REAUTH_REQUIRED", requiredMode = Schema.RequiredMode.REQUIRED)
		Reauth reauth) {

	@Schema(name = "Reauth", description = "재인증 방식과 값")
	public record Reauth(

			@Schema(description = "재인증 방식", example = "PASSWORD",
					allowableValues = {"PASSWORD", "IDENTITY_VERIFICATION"},
					requiredMode = Schema.RequiredMode.REQUIRED)
			String type,

			@Schema(description = "현재 비밀번호. PASSWORD 일 때 필수", example = "Example!2026",
					requiredMode = Schema.RequiredMode.NOT_REQUIRED)
			String password,

			@Schema(description = "AUTH-09 에서 VERIFIED 된 본인인증 식별자. IDENTITY_VERIFICATION 일 때 필수. "
					+ "연결 후보가 없는(내 CI 인) 인증만 인정한다",
					example = "iv_01JT3K9M7XKPZ9WY2RTBCDEFGH", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
			String identityVerificationId) {
	}
}
