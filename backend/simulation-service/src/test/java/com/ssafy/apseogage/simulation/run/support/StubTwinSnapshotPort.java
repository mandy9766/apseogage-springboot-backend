package com.ssafy.apseogage.simulation.run.support;

import com.ssafy.apseogage.simulation.engine.application.TwinSnapshotPort;
import com.ssafy.apseogage.simulation.engine.domain.CashflowEntry;
import com.ssafy.apseogage.simulation.engine.domain.DailyLedgerInput;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyProjectionInput;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * FIN-I01 스텁. Financial 이 아직 FIN-I01 을 구현하지 않았고, 구현돼도 Worker 검증이 다른 서비스
 * 기동에 묶이면 안 된다. 결정론 검증을 위해 Snapshot 은 고정값이다.
 *
 * <p>{@code mode} 로 장애를 흉내낸다. {@code onFetch} 는 "Twin 을 읽는 동안 사용자가 취소를 눌렀다"
 * 같은 경합을 확인 지점 사이에 끼워 넣는 용도다.
 */
public class StubTwinSnapshotPort implements TwinSnapshotPort {

	public enum Mode { OK, UNAVAILABLE, NOT_FOUND }

	public static final LocalDate BASE_DATE = LocalDate.of(2026, 3, 2);
	public static final long TWIN_VERSION_ID = 4417L;
	public static final long OPENING_BALANCE = 1_000_000L;

	private volatile Mode mode = Mode.OK;
	private volatile Consumer<Long> onFetch = jobTwinVersion -> { };
	private final AtomicInteger fetchCount = new AtomicInteger();
	/**
	 * 정상 fixed entries 대신 쓸 목록 (BE-027, Spec 2026-09-11-simulation-input-integrity §테스트
	 * 기준 16). {@code null}이면 기존 fixed 목록을 그대로 쓴다. PII·중복 eventId 같은 거부 경로
	 * 시나리오를 테스트가 직접 구성하기 위한 훅이다 — 도메인 계약을 바꾸지 않는다.
	 */
	private volatile List<CashflowEntry> customEntries;
	private volatile boolean completeBaseline;

	/** Opt-in complete frozen denominators; legacy fixtures retain unavailable values. */
	public void completeBaseline() {
		completeBaseline = true;
	}

	public void mode(Mode mode) {
		this.mode = mode;
	}

	public void onFetch(Consumer<Long> hook) {
		this.onFetch = hook;
	}

	/** 두 축 모두에 같은 목록을 쓴다 — Worker 는 어차피 한 Twin Snapshot 에서 두 축을 함께 받는다. */
	public void entries(List<CashflowEntry> entries) {
		this.customEntries = entries;
	}

	public int fetchCount() {
		return fetchCount.get();
	}

	private Long requestedByUserId;

	public Long requestedByUserId() {
		return requestedByUserId;
	}

	public void reset() {
		mode = Mode.OK;
		onFetch = v -> { };
		fetchCount.set(0);
		requestedByUserId = null;
		customEntries = null;
		completeBaseline = false;
	}

	@Override
	public ProjectionInputs fetchSystemProjectionInputs(long businessId, long storeId, long twinVersion,
			Money minimumReserve, String requestId) {
		return fetchProjectionInputs(businessId, storeId, twinVersion, minimumReserve, requestId, null);
	}

	@Override
	public ProjectionInputs fetchProjectionInputs(
			long businessId, long storeId, long twinVersion, Money minimumReserve, String requestId,
			Long requestedByUserId) {
		this.requestedByUserId = requestedByUserId;
		fetchCount.incrementAndGet();
		onFetch.accept(twinVersion);
		switch (mode) {
			case UNAVAILABLE -> throw new TwinUnavailableException("stub: financial down", null);
			case NOT_FOUND -> throw new TwinNotFoundException("stub: no such version");
			default -> { }
		}
		List<CashflowEntry> entries;
		if (customEntries != null) {
			entries = customEntries;
		} else {
			entries = new java.util.ArrayList<>();
			for (int m = 0; m < 13; m++) {
				entries.add(new CashflowEntry(BASE_DATE.plusMonths(m).withDayOfMonth(25),
						Money.of(-300_000L), CashflowEntry.Origin.PLANNED));
			}
			entries.add(new CashflowEntry(LocalDate.of(2026, 3, 10), Money.of(200_000L),
					CashflowEntry.Origin.EXPECTED));
			// runDaily 는 baseDate 로부터 30일만 본다 — 4월 이후의 임대료 반복은 그 창에 들어오지 않는다.
			// 30일 축 자체에서도 Cash Gap 이 나오도록 그 창 안에 별도의 1회성 지출을 둔다.
			entries.add(new CashflowEntry(LocalDate.of(2026, 3, 20), Money.of(-1_000_000L),
					CashflowEntry.Origin.PLANNED));
		}

		// balanceAsOf(=BASE_DATE)가 기준월 안이라 당월 실제 누적 0 · monthStartBalance = openingBalance
		// 로 결합 항등식을 만족한다 — 실제 FIN-I01 정규화 대신 도메인 타입을 직접 구성한 결정론 고정값이다.
		DailyLedgerInput daily = new DailyLedgerInput(storeId, twinVersion, BASE_DATE, BASE_DATE,
				Money.of(OPENING_BALANCE), minimumReserve, "HIGH", List.of(), entries);

		YearMonth baseMonth = YearMonth.from(BASE_DATE);
		LocalDate coverageThrough = baseMonth.plusMonths(11).atEndOfMonth();
		MonthlyProjectionInput monthly = new MonthlyProjectionInput(storeId, twinVersion, BASE_DATE, BASE_DATE,
				Money.of(OPENING_BALANCE), Money.of(OPENING_BALANCE), Money.ZERO, Money.ZERO,
				minimumReserve, null, coverageThrough, "HIGH", List.of(), entries);

		if (!completeBaseline) return new ProjectionInputs(daily, monthly, TWIN_VERSION_ID);
		var revenue = java.util.Collections.nCopies(12, Money.of(2_000_000));
		var expenses = new java.util.LinkedHashMap<YearMonth, Money>();
		for (int i = 0; i < 12; i++) expenses.put(baseMonth.plusMonths(i), Money.of(400_000));
		return new ProjectionInputs(daily, monthly, TWIN_VERSION_ID, revenue, expenses,
				new BaselineProvenance(java.time.Instant.parse("2026-03-02T00:00:00Z"),
						"fixture-model-v1", "fixture-assumption-v1", "STORE_AND_SHARED_OBSERVED_POS"));
	}

	@TestConfiguration
	public static class Config {

		@Bean
		@Primary
		public StubTwinSnapshotPort stubTwinSnapshotPort() {
			return new StubTwinSnapshotPort();
		}
	}
}
