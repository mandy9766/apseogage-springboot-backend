package com.ssafy.apseogage.gateway.auth.application;

import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;

public final class SessionStateValidator {
	private SessionStateValidator() { }

	public static void requireCurrent(UserSessionState state, String userId, long tokenVersion) {
		if (state == null || !userId.equals(state.userId()) || state.active() == null
				|| (Boolean.TRUE.equals(state.active()) && state.sessionVersion() == null)
				|| (state.sessionVersion() != null && state.sessionVersion() < 0)) {
			throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
		}
		if (!state.active() || state.sessionVersion() != tokenVersion) {
			throw new BusinessException(ErrorCode.ACCESS_TOKEN_EXPIRED);
		}
	}
}
