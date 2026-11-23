package com.ssafy.apseogage.gateway.auth.presentation;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * AUTH-10 계정 연결 요청 — <b>명세 전용 스키마</b>. Gateway 는 본문을 파싱하지 않고 Auth 로 넘긴다.
 */
@Schema(name = "IdentityLinkRequest", description = "계정 연결 요청 (AUTH-10)")
public record IdentityLinkRequest(

		@Schema(description = "AUTH-09 에서 VERIFIED 된 본인인증 식별자",
				example = "iv_01JT3K9M7XKPZ9WY2RTBCDEFGH", requiredMode = Schema.RequiredMode.REQUIRED)
		String identityVerificationId,

		@Schema(description = "연결할 기존 계정. AUTH-09 응답의 linkCandidate.userId",
				example = "usr_01JAV0K3M2Q8XZPWY4RTBCDEFG", requiredMode = Schema.RequiredMode.REQUIRED)
		String targetUserId,

		@Schema(description = "계정 연결 동의. true 여야 진행한다 (BR-025)", example = "true",
				requiredMode = Schema.RequiredMode.REQUIRED)
		boolean consent) {
}
