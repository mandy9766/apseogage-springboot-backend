package com.ssafy.apseogage.simulation.engine.domain;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * 30일 일별 원장 계산 결과 (SIM-03).
 *
 * @param engineVersion 이 결과를 만든 엔진 버전. 재현에 필요하다 (FR-SIM-015). {@link MonthlyProjection}과
 *     같은 상수({@link SimulationEngine#ENGINE_VERSION})를 쓴다
 * @param storeId 어느 매장 기준 결과인지
 * @param twinVersion 입력으로 쓴 Twin 버전
 * @param baseDate 계산 기준일
 * @param days 30개 일별 행. {@code baseDate} ~ {@code baseDate + 29일}
 * @param risk 30일 위험 지표
 */
public record DailyLedger(
		String engineVersion, long storeId, long twinVersion, LocalDate baseDate, List<Day> days, DailyRisk risk) {

	public DailyLedger {
		Objects.requireNonNull(engineVersion, "engineVersion");
		Objects.requireNonNull(baseDate, "baseDate");
		Objects.requireNonNull(days, "days");
		Objects.requireNonNull(risk, "risk");
		days = List.copyOf(days);
	}

	/**
	 * 하루 원장.
	 *
	 * @param date 날짜
	 * @param startingBalance 시작 잔액
	 * @param cashIn 유입 합계 (양수)
	 * @param cashOut 유출 합계 (양수로 표현)
	 * @param endingBalance 종료 잔액
	 * @param confidence 이 결과의 신뢰 수준 (FR-TWIN-008)
	 * @param events 그날 이벤트. {@code effectiveOn}(=date) → status → direction → sourceType → eventId
	 *     고정 순서로 정렬되어 있다 (NFR-001)
	 */
	public record Day(
			LocalDate date,
			Money startingBalance,
			Money cashIn,
			Money cashOut,
			Money endingBalance,
			String confidence,
			List<CashflowEntry> events) {

		public Day {
			Objects.requireNonNull(date, "date");
			Objects.requireNonNull(startingBalance, "startingBalance");
			Objects.requireNonNull(cashIn, "cashIn");
			Objects.requireNonNull(cashOut, "cashOut");
			Objects.requireNonNull(endingBalance, "endingBalance");
			Objects.requireNonNull(confidence, "confidence");
			Objects.requireNonNull(events, "events");
			events = List.copyOf(events);
		}

		/** 종료 잔액이 0원 미만인가 (BR-005). */
		public boolean isCashGap() {
			return endingBalance.isNegative();
		}

		/**
		 * 종료 잔액이 minimumReserve 미만인가 (BR-006).
		 *
		 * <p>음수 잔액도 포함한다 — Cash Gap 과 배타적이지 않다. {@link DailyRisk} 클래스 주석 참조.
		 */
		public boolean isReserveBreach(Money minimumReserve) {
			return endingBalance.isLessThan(minimumReserve);
		}
	}

	/** 같은 날 이벤트 정렬 키 (NFR-001, FR-SIM-002). {@code eventId} 가 유일해 전순서를 이룬다. */
	static final Comparator<CashflowEntry> EVENT_ORDER = Comparator
			.comparing(CashflowEntry::date)
			.thenComparing(e -> e.origin().name())
			.thenComparing(e -> e.direction().name())
			.thenComparing(e -> e.sourceType() == null ? "" : e.sourceType())
			.thenComparing(e -> e.eventId() == null ? "" : e.eventId());
}
