package com.ssafy.apseogage.financial.transaction.domain;

import java.time.LocalDate;
import java.util.Objects;

/**
 * 사용자가 등록한 예정 현금흐름의 반복 규칙 (BE-011 · FR-DATA-012).
 *
 * <p>{@code cash_flow_event.recurrence_rule} JSONB 에 저장한다. 그 컬럼 주석이
 * "FR-DATA-012 사용자 등록 예정 수입/지출의 반복 규칙" 이라 이 티켓을 위해 이미 만들어져
 * 있었다.
 *
 * <h2>필드 이름을 FIN-I01 {@code recurringFlows[]} 에 맞춘다</h2>
 * 계약이 이미 반복 규칙의 형태를 정해 뒀다 — {@code dayOfMonth} · {@code effectiveFrom} ·
 * {@code effectiveTo} · {@code invalidDayPolicy}. 같은 이름을 쓰면 나중에 사용자 예정을
 * 반복 흐름으로 낼 때 변환이 없다.
 *
 * <p>{@code amount} · {@code direction} · {@code category} 는 담지 않는다. 이벤트 행의
 * 컬럼에 이미 있고, 두 곳에 두면 어느 쪽이 정본인지 모르게 된다.
 *
 * <p>{@code frequency} 와 {@code interval} 은 계약의 `recurringFlows[]` 에는 없지만 담는다.
 * {@code recurring_pattern} 이 두 컬럼을 갖고 있고 FIN-I01 조립이
 * {@code "MONTHLY".equals(frequency) && intervalValue == 1} 을 검사한다 — 그 검사를
 * 통과할 수 있는 형태로 저장해야 나중에 그대로 쓸 수 있다.
 *
 * <h2>Twin은 사용자 예정 규칙을 별도로 동결한다</h2>
 * FE-005 후속 구현은 planned_schedule에 이 규칙을 복사하고 승인 기본 예상의 futureCash로
 * 전개한다. FIN-I01 recurringFlows에 중복으로 싣지 않는다.
 *
 * <p>예정 이벤트 자체는 {@code financial_twin_cash_flow} 로 복사돼 Twin 버전에 들어간다
 * ({@code copyCashFlows} 에 {@code flow_status} 필터가 없다).
 *
 * @param frequency MVP 는 {@code MONTHLY} 뿐이다. {@code recurring_pattern.frequency} 와 같은 축
 * @param interval 반복 간격. MVP 는 1 뿐이다
 * @param dayOfMonth 발생일 1~31
 * @param effectiveFrom 효력 시작. 없으면 예정일이 곧 시작이다
 * @param effectiveTo 효력 종료. {@code null} 이면 종료가 정해지지 않았다는 뜻이며
 *     "끝나지 않는다" 가 아니다 (FIN-I01 의 같은 필드와 같은 해석)
 * @param invalidDayPolicy 29~31일이 없는 달의 처리. 계약이 MVP 를
 *     {@code LAST_CALENDAR_DAY} 로 고정해 뒀다
 */
public record RecurrenceRule(
		String frequency,
		int interval,
		int dayOfMonth,
		LocalDate effectiveFrom,
		LocalDate effectiveTo,
		String invalidDayPolicy) {

	/** MVP 가 표현할 수 있는 유일한 주기. {@code recurring_pattern.frequency} 의 값 하나다. */
	public static final String MONTHLY = "MONTHLY";

	/** 계약이 정해 둔 MVP 고정값. 판단이 아니다 (FIN-I01 `invalidDayPolicy`). */
	public static final String LAST_CALENDAR_DAY = "LAST_CALENDAR_DAY";

	public RecurrenceRule {
		Objects.requireNonNull(frequency, "frequency");
		Objects.requireNonNull(invalidDayPolicy, "invalidDayPolicy");

		if (!MONTHLY.equals(frequency)) {
			// 주간·영업일·다개월 간격을 월간으로 바꾸지 않는다. FIN-I01 도 같은 경우에
			// 409 TWIN_NOT_READY 를 내며 "조용히 제외하지 않는다" 를 명시한다.
			throw new IllegalArgumentException(
					"MVP 는 MONTHLY 만 표현한다. 다른 주기는 계약 보완이 먼저다: " + frequency);
		}
		if (interval != 1) {
			throw new IllegalArgumentException("MVP 는 간격 1 만 표현한다: " + interval);
		}
		if (dayOfMonth < 1 || dayOfMonth > 31) {
			// 없는 달의 처리는 invalidDayPolicy 가 맡는다. 여기서 28로 깎지 않는다 —
			// 사용자가 31일을 골랐다는 사실 자체를 보존해야 정책이 의미를 갖는다.
			throw new IllegalArgumentException("발생일은 1~31 이다: " + dayOfMonth);
		}
		if (!LAST_CALENDAR_DAY.equals(invalidDayPolicy)) {
			throw new IllegalArgumentException(
					"MVP 는 LAST_CALENDAR_DAY 만 표현한다: " + invalidDayPolicy);
		}
		if (effectiveTo != null && effectiveFrom != null && effectiveTo.isBefore(effectiveFrom)) {
			throw new IllegalArgumentException(
					"효력 종료가 시작보다 앞이다: from=%s, to=%s".formatted(effectiveFrom, effectiveTo));
		}
	}

	/**
	 * 월간 반복 하나.
	 *
	 * @param effectiveFrom {@code null} 이면 호출자가 예정일을 넣는다 — 여기서 오늘 날짜를
	 *     만들지 않는다. 시계를 도메인이 읽으면 테스트가 시간에 묶인다
	 */
	public static RecurrenceRule monthly(int dayOfMonth, LocalDate effectiveFrom,
			LocalDate effectiveTo) {
		return new RecurrenceRule(MONTHLY, 1, dayOfMonth, effectiveFrom, effectiveTo,
				LAST_CALENDAR_DAY);
	}
}
