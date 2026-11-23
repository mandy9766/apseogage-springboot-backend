package com.ssafy.apseogage.auth.auth.application;

public record SignupResult(AuthenticatedSession session, boolean replayed) {
}
