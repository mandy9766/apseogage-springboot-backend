package com.ssafy.apseogage.gateway.auth.presentation;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * AUTH-13 재설정 메일 요청 응답 — <b>명세 전용 스키마</b>.
 *
 * <p>계정이 있어도 없어도 <b>같은 값</b>이다. 응답으로 가입 여부를 알 수 없어야 한다.
 */
@Schema(name = "PasswordResetAcceptedResponse", description = "재설정 메일 요청 접수 (AUTH-13). 계정 존재 여부와 무관하게 같다")
public record PasswordResetAcceptedResponse(

		@Schema(description = "항상 true", example = "true", requiredMode = Schema.RequiredMode.REQUIRED)
		boolean accepted,

		@Schema(description = "항상 같은 안내 문구", example = "계정이 존재하면 재설정 안내를 발송했습니다.",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String message) {
}
