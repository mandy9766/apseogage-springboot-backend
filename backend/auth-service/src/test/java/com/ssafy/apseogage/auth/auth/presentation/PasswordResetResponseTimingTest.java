package com.ssafy.apseogage.auth.auth.presentation;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.api.Test;

class PasswordResetResponseTimingTest {

	@Test
	void preservesMinimumAndInterruptFlagWhenAlreadyInterrupted() {
		var timing = new PasswordResetResponseTiming(Duration.ofMillis(20));
		Thread.currentThread().interrupt();
		try {
			long startedAt = timing.start();
			timing.pad(startedAt);
			assertThat(System.nanoTime() - startedAt).isGreaterThanOrEqualTo(Duration.ofMillis(20).toNanos());
			assertThat(Thread.currentThread().isInterrupted()).isTrue();
		} finally {
			Thread.interrupted();
		}
	}

	@Test
	void preservesMinimumWhenParkReturnsEarlyFromAnExistingPermit() {
		var timing = new PasswordResetResponseTiming(Duration.ofMillis(20));
		long startedAt = timing.start();
		LockSupport.unpark(Thread.currentThread());
		timing.pad(startedAt);
		assertThat(System.nanoTime() - startedAt).isGreaterThanOrEqualTo(Duration.ofMillis(20).toNanos());
	}

	@Test
	void padsFastResponseToConfiguredMinimum() {
		PasswordResetResponseTiming timing =
				new PasswordResetResponseTiming(Duration.ofMillis(20));

		long startedAt = timing.start();
		timing.pad(startedAt);

		assertThat(System.nanoTime() - startedAt)
				.isGreaterThanOrEqualTo(Duration.ofMillis(18).toNanos());
	}
}
