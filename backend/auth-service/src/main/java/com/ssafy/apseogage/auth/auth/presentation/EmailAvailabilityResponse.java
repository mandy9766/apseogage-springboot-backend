package com.ssafy.apseogage.auth.auth.presentation;

import com.ssafy.apseogage.auth.auth.application.EmailAvailability;

/** 이메일 중복 확인 응답 (AUTH-01). */
public record EmailAvailabilityResponse(String email, boolean available, String reason) {

	public static EmailAvailabilityResponse of(EmailAvailability availability) {
		return new EmailAvailabilityResponse(
				availability.email(),
				availability.available(),
				availability.reason() == null ? null : availability.reason().name());
	}
}
