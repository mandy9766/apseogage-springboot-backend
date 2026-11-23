package com.ssafy.apseogage.gateway.auth.presentation;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * AUTH-01 이메일 중복 확인 응답 — <b>명세 전용 스키마</b>. 사용 불가도 200 이다.
 */
@Schema(name = "EmailAvailabilityResponse", description = "이메일 중복 확인 응답 (AUTH-01)")
public record EmailAvailabilityResponse(

		@Schema(description = "확인한 이메일 (정규화된 값)", format = "email", example = "owner@example.com",
				requiredMode = Schema.RequiredMode.REQUIRED)
		String email,

		@Schema(description = "가입에 쓸 수 있는가", example = "true",
				requiredMode = Schema.RequiredMode.REQUIRED)
		boolean available,

		@Schema(description = "사용 불가 사유. available 이 true 면 null",
				example = "ALREADY_REGISTERED", allowableValues = {"ALREADY_REGISTERED", "INVALID_FORMAT"},
				requiredMode = Schema.RequiredMode.NOT_REQUIRED)
		String reason) {
}
