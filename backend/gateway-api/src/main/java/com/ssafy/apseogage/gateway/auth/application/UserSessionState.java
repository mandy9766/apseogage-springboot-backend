package com.ssafy.apseogage.gateway.auth.application;

/** Validated AUTH-I17 response. A null version denotes an unknown inactive user only. */
public record UserSessionState(String userId, Boolean active, Long sessionVersion) { }
