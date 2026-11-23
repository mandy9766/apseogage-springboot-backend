package com.ssafy.apseogage.auth.auth.presentation;

import java.time.Duration;
import java.util.concurrent.locks.LockSupport;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 계정 존재 여부에 따른 빠른 조기 반환을 외부에서 구분하기 어렵게 응답시간 하한을 맞춘다. */
@Component
public class PasswordResetResponseTiming {

	private final long minimumNanos;

	public PasswordResetResponseTiming(
			@Value("${apseogage.auth.password-reset.minimum-response-time:250ms}") Duration minimum) {
		this.minimumNanos = minimum.toNanos();
	}

	long start() {
		return System.nanoTime();
	}

	void pad(long startedAt) {
		boolean interrupted = false;
		try {
			long remaining;
			while ((remaining = minimumNanos - (System.nanoTime() - startedAt)) > 0) {
				// park may return early (permit, interruption or spurious wakeup).
				LockSupport.parkNanos(remaining);
				// Clear while waiting to avoid spinning, then restore for the caller.
				interrupted |= Thread.interrupted();
			}
		} finally {
			if (interrupted) Thread.currentThread().interrupt();
		}
	}
}
