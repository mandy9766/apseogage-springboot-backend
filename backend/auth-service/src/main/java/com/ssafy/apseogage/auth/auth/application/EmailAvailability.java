package com.ssafy.apseogage.auth.auth.application;

public record EmailAvailability(String email, boolean available, UnavailableReason reason) {

	public enum UnavailableReason {
		ALREADY_REGISTERED,
		INVALID_FORMAT
	}
}
