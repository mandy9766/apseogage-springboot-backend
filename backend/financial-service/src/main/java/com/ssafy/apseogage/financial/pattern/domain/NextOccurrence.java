package com.ssafy.apseogage.financial.pattern.domain;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;

/**
 * 다음 예상 발생일 (FR-NORM-004).
 *
 * <h2>왜 별도 타입인가</h2>
 * 이 계산은 두 곳에서 필요하다 — 탐지가 {@link DetectedCandidate#nextExpectedOn()} 을
 * 만들 때와 {@code REC-01} 이 저장된 행에서 {@code expectedNextAt} 을 내릴 때. 두 곳이
 * 다른 코드를 쓰면 같은 후보의 다음 발생일이 탐지 시점과 조회 시점에 달라진다.
 * 원래 {@link RecurringDetector} 의 private 메서드였던 것을 그대로 옮겼다 — <b>규칙은
 * 바꾸지 않았다.</b> {@code RecurringDetectorTest} 의 기존 단언이 그 증거다.
 *
 * <h2>저장하지 않고 계산한다</h2>
 * 다음 발생일을 컬럼으로 저장하면 재탐지 전까지 과거 날짜가 그대로 남는다. 조회 시
 * 기준일로부터 계산한다. 기준일은 <b>인자로 받는다</b> — 이 클래스는 시계를 읽지 않는다.
 *
 * <h2>규칙</h2>
 * <pre>
 *   MONTHLY       기준일 이후 처음 오는 expected_day. 그 달에 없는 날짜면 말일
 *   WEEKLY        last_occurred_on + 7k, 기준일을 넘는 가장 작은 k >= 1
 *   BUSINESS_DAY  기준일 다음 평일. 주말만 건너뛴다 — 공휴일은 모른다
 * </pre>
 * 기준일 당일은 세지 않는다. 오늘 이미 나갔는지는 거래 데이터가 답할 문제이고, 이 값은
 * "앞으로 언제 나갈 것인가" 를 말한다.
 *
 * <p>{@code BUSINESS_DAY} 를 {@code null} 로 두지 않는다. 날짜를 모른다고 지출이 없어지는
 * 것이 아니다 — 그 날짜를 쓰는 쪽(Twin 투영)이 해당 지출을 누락하게 된다. 주말만
 * 건너뛴다는 사실을 값의 의미로 남긴다.
 */
public final class NextOccurrence {

	/**
	 * {@code WEEKLY} 의 간격. 7 일 고정이다.
	 *
	 * <p>{@link Periodicity} 의 {@code WEEKLY} 판정 구간은 중앙값 5~9 일이라 관측 간격이
	 * 6 일·8 일일 수 있지만, 그것을 다음 발생일에 반영하지 않는다. 중앙값으로 걸으면
	 * 탐지 시점마다 값이 달라지고, 요일이 고정된 지출(매주 월요일 발주)이 밀린다.
	 */
	private static final int WEEKLY_STEP_DAYS = 7;

	private NextOccurrence() {
	}

	/**
	 * 탐지 시점의 다음 발생일. 입력이 모두 있을 때 쓴다 — {@link Periodicity} 가 보장한다.
	 *
	 * @param frequency          주기
	 * @param expectedDayOfMonth 월 중 예상 일자. {@code MONTHLY} 면 필수, 그 외 무시
	 * @param lastOccurredOn     마지막 발생일. {@code WEEKLY} 면 필수, 그 외 무시
	 * @param baseDate           기준일. 이 날 <b>다음</b>부터 찾는다
	 * @throws NullPointerException 주기가 요구하는 입력이 없을 때. 탐지에서는 생길 수
	 *                              없는 상태다 — 저장 행처럼 결측이 가능하면
	 *                              {@link #forStored} 를 쓴다
	 */
	public static LocalDate after(Frequency frequency, Integer expectedDayOfMonth,
			LocalDate lastOccurredOn, LocalDate baseDate) {

		Objects.requireNonNull(frequency, "frequency");
		Objects.requireNonNull(baseDate, "baseDate");
		return switch (frequency) {
			case MONTHLY -> nextMonthlyOn(
					Objects.requireNonNull(expectedDayOfMonth, "expectedDayOfMonth"), baseDate);
			case WEEKLY -> nextByStep(
					Objects.requireNonNull(lastOccurredOn, "lastOccurredOn"), baseDate, WEEKLY_STEP_DAYS);
			case BUSINESS_DAY -> nextBusinessDay(baseDate);
		};
	}

	/**
	 * 저장된 행의 다음 발생일. 조회 시점에만 생기는 조건 둘을 더한다.
	 *
	 * <ul>
	 *   <li>주기가 요구하는 입력이 없으면 비어 있다 — {@code V1} 시절 행은
	 *       {@code last_occurred_on} 이 {@code NULL} 이라 {@code WEEKLY} 를 계산할 수 없다.
	 *       없는 날짜를 지어내지 않는다 (BR-013)
	 *   <li>{@code endsAt} 이 있고 계산된 날짜가 그 <b>뒤</b>면 비어 있다 — 종료된 반복의
	 *       다음 발생일을 만들지 않는다. 종료일 당일은 유효하다
	 * </ul>
	 *
	 * <p>규칙 자체는 {@link #after} 와 같다 — 그것을 호출한다.
	 *
	 * @param endsAt 반복 종료 예정일. 없으면 {@code null}
	 */
	public static Optional<LocalDate> forStored(Frequency frequency, Integer expectedDayOfMonth,
			LocalDate lastOccurredOn, LocalDate endsAt, LocalDate baseDate) {

		Objects.requireNonNull(frequency, "frequency");
		Objects.requireNonNull(baseDate, "baseDate");

		boolean computable = switch (frequency) {
			case MONTHLY -> expectedDayOfMonth != null;
			case WEEKLY -> lastOccurredOn != null;
			case BUSINESS_DAY -> true;
		};
		if (!computable) {
			return Optional.empty();
		}

		LocalDate next = after(frequency, expectedDayOfMonth, lastOccurredOn, baseDate);
		if (endsAt != null && next.isAfter(endsAt)) {
			return Optional.empty();
		}
		return Optional.of(next);
	}

	/**
	 * 다음 달력상 해당 일자.
	 *
	 * <p>31 일이 예상 일자인데 그 달이 30 일까지면 말일로 당긴다. 임대료가 31 일
	 * 계약이면 2 월에는 28 일이나 29 일에 나가는데, 그것을 "다음 달 31 일"로 표시하면
	 * 존재하지 않는 날짜가 된다.
	 */
	private static LocalDate nextMonthlyOn(int expectedDayOfMonth, LocalDate baseDate) {
		LocalDate candidate = atDayOfMonth(baseDate, expectedDayOfMonth);
		return candidate.isAfter(baseDate) ? candidate : atDayOfMonth(baseDate.plusMonths(1), expectedDayOfMonth);
	}

	private static LocalDate atDayOfMonth(LocalDate month, int dayOfMonth) {
		return month.withDayOfMonth(Math.min(dayOfMonth, month.lengthOfMonth()));
	}

	/** 마지막 발생일에서 일정 간격으로 더해 기준일을 넘는 첫 날짜. */
	private static LocalDate nextByStep(LocalDate last, LocalDate baseDate, int stepDays) {
		LocalDate next = last;
		while (!next.isAfter(baseDate)) {
			next = next.plusDays(stepDays);
		}
		return next;
	}

	/**
	 * 기준일 다음 평일.
	 *
	 * <p>공휴일은 모른다. 휴업일 정보가 있어야 하고 그것은 이 작업 범위가 아니다.
	 * 주말만 건너뛴다는 사실을 값의 의미로 남긴다.
	 */
	private static LocalDate nextBusinessDay(LocalDate baseDate) {
		LocalDate next = baseDate.plusDays(1);
		while (next.getDayOfWeek() == DayOfWeek.SATURDAY || next.getDayOfWeek() == DayOfWeek.SUNDAY) {
			next = next.plusDays(1);
		}
		return next;
	}
}
