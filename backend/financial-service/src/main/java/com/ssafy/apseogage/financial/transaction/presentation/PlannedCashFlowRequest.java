package com.ssafy.apseogage.financial.transaction.presentation;

import com.ssafy.apseogage.financial.integration.domain.Direction;
import com.ssafy.apseogage.financial.transaction.domain.PlannedCashFlow;
import com.ssafy.apseogage.financial.transaction.domain.RecurrenceRule;
import com.ssafy.apseogage.financial.transaction.domain.TransactionCategory;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.time.LocalDate;

/**
 * TX-07 등록 · TX-08 수정 요청 본문 (BE-011).
 *
 * <h2>enum 으로 받는다</h2>
 * 모르는 값이 오면 Jackson 이 던지고 {@code GlobalExceptionHandler} 가
 * {@code 400 VALIDATION_ERROR} 로 바꾼다. {@code String} 으로 받아 직접 파싱하면 그 처리를
 * 또 써야 한다 ({@code ConnectRequest} 와 같은 판단).
 *
 * <h2>{@code amount} 는 절댓값이다</h2>
 * 방향은 {@code direction} 이 표현한다 (FR-NORM-003). 음수를 보내면 400 이다 —
 * {@code cash_flow_event_amount_ck} 가 막기 전에 여기서 막으면 500 이 아니라 400 으로 나간다.
 *
 * @param category 고르지 않으면 {@code UNKNOWN} 으로 저장한다. 임의로 추측하지 않는다
 *     (FR-NORM-009)
 * @param recurrence 반복 규칙. 없으면 일회성이다. <b>수정은 전체 교체</b>라 반복을 없애려면
 *     이 필드를 빼고 보낸다
 */
public record PlannedCashFlowRequest(
		@NotNull Direction direction,
		@NotNull @PositiveOrZero Long amount,
		@NotNull LocalDate plannedAt,
		TransactionCategory category,
		String description,
		@Valid Recurrence recurrence) {

	/**
	 * 반복 규칙.
	 *
	 * <p>필드 이름을 FIN-I01 {@code recurringFlows[]} 에 맞췄다. 계약이 이미 정한 형태를
	 * 쓰면 나중에 사용자 예정을 반복 흐름으로 낼 때 변환이 없다.
	 *
	 * @param frequency 생략하면 {@code MONTHLY} 다. MVP 가 그것뿐이다
	 * @param interval 생략하면 1 이다
	 * @param invalidDayPolicy 생략하면 {@code LAST_CALENDAR_DAY} 다. 계약이 MVP 를 그렇게
	 *     고정해 뒀다
	 */
	public record Recurrence(
			String frequency,
			Integer interval,
			@NotNull Integer dayOfMonth,
			LocalDate effectiveFrom,
			LocalDate effectiveTo,
			String invalidDayPolicy) {

		RecurrenceRule toDomain(LocalDate plannedAt) {
			return new RecurrenceRule(
					frequency == null ? RecurrenceRule.MONTHLY : frequency,
					interval == null ? 1 : interval,
					dayOfMonth,
					// 효력 시작을 안 보내면 예정일이 곧 시작이다. 오늘 날짜를 지어내지 않는다.
					effectiveFrom == null ? plannedAt : effectiveFrom,
					effectiveTo,
					invalidDayPolicy == null
							? RecurrenceRule.LAST_CALENDAR_DAY : invalidDayPolicy);
		}
	}

	/**
	 * 도메인 값으로 바꾼다.
	 *
	 * <p>검증은 {@link PlannedCashFlow}·{@link RecurrenceRule} 의 컴팩트 생성자가 한다.
	 * 여기서 또 검사하면 규칙이 두 곳에 생긴다.
	 */
	public PlannedCashFlow toDomain() {
		return new PlannedCashFlow(direction, amount, plannedAt, category, description,
				recurrence == null ? null : recurrence.toDomain(plannedAt));
	}
}
