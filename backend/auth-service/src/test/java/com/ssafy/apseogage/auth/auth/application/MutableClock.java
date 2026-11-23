package com.ssafy.apseogage.auth.auth.application;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

final class MutableClock extends Clock {

	private final AtomicReference<Instant> instant;

	MutableClock(Instant initial) {
		this.instant = new AtomicReference<>(initial);
	}

	void set(Instant value) {
		instant.set(value);
	}

	@Override
	public ZoneId getZone() {
		return ZoneOffset.UTC;
	}

	@Override
	public Clock withZone(ZoneId zone) {
		return this;
	}

	@Override
	public Instant instant() {
		return instant.get();
	}
}
