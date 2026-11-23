package com.ssafy.apseogage.simulation.ai.chat.application;

import java.time.Duration;
import java.util.function.LongSupplier;

/**
 * {@code AI-11} 응답 예산 (계약 §3).
 *
 * <p><b>서버가 Nginx 보다 먼저 끊는다.</b> {@code proxy_read_timeout} 이 60초이므로
 * 40초 예산 안에서 끝나야 한다 — 그래야 사용자가 {@code 504} 대신 원인과 재시도
 * 안내를 받는다.
 *
 * <p><b>단계 시작 전에 남은 시간을 먼저 본다.</b> 시작해 놓고 중간에 끊으면 이미
 * 소모한 시간을 되돌릴 수 없고, 결국 Nginx 에 먼저 걸린다 (Spec 설계 5).
 *
 * <p>{@code System.nanoTime} 을 쓴다. 벽시계는 NTP 보정으로 뒤로 갈 수 있고, 그러면
 * 남은 시간이 늘어나 예산이 무의미해진다. 테스트는 {@code LongSupplier} 를 주입한다.
 */
public final class ResponseBudget {

	/** 전체 예산. 초과하면 {@code 503} 이다. */
	public static final Duration TOTAL = Duration.ofSeconds(40);

	/** Tool 선택 (LLM 1차). */
	public static final Duration PLANNING = Duration.ofSeconds(8);

	/** Tool 조회 (병렬). */
	public static final Duration TOOLS = Duration.ofSeconds(5);

	/** 답변 생성 (LLM 2차, 재생성 포함). */
	public static final Duration NARRATION = Duration.ofSeconds(25);

	/** 교차검증. */
	public static final Duration VERIFICATION = Duration.ofSeconds(2);

	private final LongSupplier nanoClock;
	private final long startedAt;
	private final long deadline;

	private ResponseBudget(LongSupplier nanoClock) {
		this.nanoClock = nanoClock;
		this.startedAt = nanoClock.getAsLong();
		this.deadline = startedAt + TOTAL.toNanos();
	}

	/** 지금부터 40초를 센다. */
	public static ResponseBudget start() {
		return new ResponseBudget(System::nanoTime);
	}

	/** 테스트용. 나노초를 직접 공급한다. */
	public static ResponseBudget start(LongSupplier nanoClock) {
		return new ResponseBudget(nanoClock);
	}

	/** 예산을 다 썼는지. */
	public boolean exhausted() {
		return remainingNanos() <= 0;
	}

	/**
	 * 이 단계를 시작할 수 있는지.
	 *
	 * <p>단계 상한 전부가 남아 있어야 한다고 요구하지 않는다 — 그러면 마지막 단계가
	 * 거의 항상 건너뛰어진다. <b>단계가 의미 있게 동작할 최소 시간</b>이 남아 있는지
	 * 본다. 그 값은 호출자가 안다.
	 */
	public boolean canStart(Duration minimum) {
		return remainingNanos() >= minimum.toNanos();
	}

	/**
	 * 이 단계에 줄 수 있는 시간.
	 *
	 * <p>단계 상한과 남은 예산 중 <b>작은 쪽</b>이다. 앞 단계가 늦어졌으면 뒤 단계가
	 * 줄어든다 — 전체 예산이 우선이다.
	 */
	public Duration allow(Duration stageLimit) {
		long remaining = remainingNanos();
		if (remaining <= 0) {
			return Duration.ZERO;
		}
		return Duration.ofNanos(Math.min(stageLimit.toNanos(), remaining));
	}

	/** 지금까지 걸린 시간. 응답의 {@code elapsedMs} 다. */
	public long elapsedMillis() {
		return Duration.ofNanos(nanoClock.getAsLong() - startedAt).toMillis();
	}

	/** {@code Retry-After} 에 쓸 초. 예산 전체를 다 쓴 상황이므로 짧게 안내한다. */
	public long retryAfterSeconds() {
		return 5L;
	}

	private long remainingNanos() {
		return deadline - nanoClock.getAsLong();
	}
}
