package com.ssafy.apseogage.financial.transaction.domain;

import com.ssafy.apseogage.financial.integration.domain.Direction;
import java.time.LocalDate;
import java.util.Objects;

/**
 * 사용자가 등록한 예정 수입·지출 한 건 (BE-011 · FR-DATA-012).
 *
 * <h2>{@link NormalizedCashFlow} 를 쓰지 않는 이유</h2>
 * 그쪽은 {@code sourceRecordId} 가 원시 {@code long} 이라 원본 없는 이벤트를 표현할 수 없다.
 * 타입을 {@code Long} 으로 넓히면 BE-013 의 변환 경로 전체가 "원본이 없을 수도 있다" 를
 * 안고 가게 된다 — 그쪽은 언제나 원본이 있다.
 *
 * <p>적재 경로도 다르다. {@code CashFlowEventWriter} 는
 * {@code ON CONFLICT (source_record_id, event_type) DO NOTHING} 으로 재변환 멱등을 막는데,
 * 사용자 등록은 같은 값을 두 번 넣는 것이 정상일 수 있다(같은 날 같은 금액의 예정 둘).
 * 원본 식별자가 없어 그 유니크가 걸리지도 않는다.
 *
 * <h2>저장되는 값</h2>
 * V1 컬럼 주석이 허용값을 정해 뒀고 그대로 쓴다.
 *
 * <ul>
 *   <li>{@code event_type} = {@code USER_PLANNED}</li>
 *   <li>{@code flow_status} = {@code PLANNED}</li>
 *   <li>{@code source_type} = {@code USER}</li>
 *   <li>{@code source_record_id} = {@code NULL} — 원본 행이 없다 (V9 주석이 이 경우를
 *       지목한다)</li>
 *   <li>{@code occurred_at} = {@code NULL}, {@code expected_at} = 예정일.
 *       {@code occurred_at} 은 확정 이벤트의 발생 시각이다</li>
 * </ul>
 *
 * <h2>{@code affects_cash_balance} 는 {@code true} 다</h2>
 * 2026-09-19 FE-005 후속 승인: 사용자 예정은 앞으로 들어오거나 나갈 현금의 명시적 계획이다.
 * 새 Twin에 규칙까지 동결하며 기존 비용 지급과 관계가 미확인인 지출은 계산 준비를 보류한다.
 *
 * <p>POS 매출이 {@code false} 인 것과 다르다. POS 매출은 <b>매출 발생</b>이고 현금은 나중에
 * 정산 입금으로 따로 들어온다 — 둘을 다 세면 같은 돈을 두 번 센다 (BR-001·BR-003).
 * 사용자 예정은 그런 짝이 없다. 이 값을 {@code false} 로 두면 어떤 현금 계산에도 잡히지
 * 않아 등록한 의미가 사라진다.
 *
 * <p>{@code monthToDate} 실적을 오염시키지 않는다 — 그쪽은 {@code flow_status='OBSERVED'}
 * 만 센다.
 *
 * @param plannedAt 예정일. {@code expected_at} 으로 저장한다
 * @param amount 금액. 원 단위 정수이고 절댓값이다. 방향은 {@code direction} 이 표현한다
 * @param recurrence 반복 규칙. {@code null} 이면 일회성이고 {@code is_one_time} 이 참이다
 */
public record PlannedCashFlow(
		Direction direction,
		long amount,
		LocalDate plannedAt,
		TransactionCategory category,
		String description,
		RecurrenceRule recurrence) {

	public PlannedCashFlow {
		Objects.requireNonNull(direction, "direction");
		Objects.requireNonNull(plannedAt, "plannedAt");

		if (amount < 0L) {
			// cash_flow_event_amount_ck 가 어차피 막지만, 여기서 막으면 요청을 아는 자리에서
			// 터진다. 제약 위반은 400 이 아니라 500 으로 나간다.
			throw new IllegalArgumentException(
					"금액은 절댓값이다. 방향은 direction 으로 표현한다 (FR-NORM-003): " + amount);
		}
		if (description != null && description.length() > NormalizedCashFlow.TEXT_LIMIT) {
			// 사용자 입력이라 절단하지 않고 거절한다. 조용히 자르면 사용자가 쓴 것과 저장된
			// 것이 달라지고, 그 사실을 알 방법이 없다.
			throw new IllegalArgumentException(
					"설명이 " + NormalizedCashFlow.TEXT_LIMIT + "자를 넘는다");
		}
	}

	/** 반복이 아니면 일회성이다 ({@code is_one_time}). FR-NORM-012 / BR-029. */
	public boolean oneTime() {
		return recurrence == null;
	}

	/**
	 * 분류. 사용자가 고르지 않으면 {@link TransactionCategory#UNKNOWN} 이다.
	 *
	 * <p>임의로 추측하지 않는다 (FR-NORM-009). 컬럼이 NULL 을 허용하지만 값을 넣는 이유는
	 * 읽는 쪽이 "분류가 없다" 와 "분류를 모른다" 를 구분할 필요가 없어서다 — 사용자가 고르지
	 * 않았다는 사실은 {@code classification_source} 가 아니라 이 값이 말한다.
	 */
	public TransactionCategory categoryOrUnknown() {
		return category == null ? TransactionCategory.UNKNOWN : category;
	}
}
