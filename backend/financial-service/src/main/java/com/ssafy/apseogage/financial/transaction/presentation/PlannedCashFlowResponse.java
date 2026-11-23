package com.ssafy.apseogage.financial.transaction.presentation;

import com.ssafy.apseogage.financial.transaction.application.PlannedCashFlowService;
import java.time.Instant;
import java.time.LocalDate;

/**
 * TX-06~08 응답 (BE-011).
 *
 * <p>{@code plannedId} 는 {@code cash_flow_event.public_id} 다. 같은 테이블이라
 * {@code cfe_} 접두어를 그대로 쓰고 새 접두어를 만들지 않는다 —
 * {@code PublicId.Prefix} javadoc 이 "임의로 만들지 말고 팀에 확인한다" 로 못박고 있고,
 * 여기는 이미 정해진 접두어가 있는 자리다.
 *
 * <p>{@code flowStatus} 를 고정값으로 낸다. 이 API 가 만드는 것은 전부 {@code PLANNED}
 * 이지만, 받는 쪽이 TX-01 의 거래 항목과 같은 축으로 읽을 수 있어야 한다.
 *
 * <p>{@code excluded} 를 함께 낸다. 값을 바꾸는 것은 <b>TX-02</b> 이고 여기서는 읽기만
 * 한다 — 사용자가 등록한 예정도 분석에서 뺄 수 있고, 그 사실이 목록에 보여야 한다.
 */
public record PlannedCashFlowResponse(
		String plannedId,
		String direction,
		long amount,
		LocalDate plannedAt,
		String category,
		String description,
		String flowStatus,
		Recurrence recurrence,
		boolean excluded,
		Instant createdAt,
		Instant updatedAt) {

	/** 이 API 가 만드는 이벤트의 상태. V1 컬럼 주석의 값 하나다. */
	private static final String PLANNED = "PLANNED";

	/** 반복 규칙. 필드 이름이 FIN-I01 {@code recurringFlows[]} 와 같다. */
	public record Recurrence(String frequency, int interval, int dayOfMonth,
			LocalDate effectiveFrom, LocalDate effectiveTo, String invalidDayPolicy) {}

	public static PlannedCashFlowResponse from(PlannedCashFlowService.View view) {
		return new PlannedCashFlowResponse(
				view.plannedId(), view.direction(), view.amount(), view.plannedAt(),
				view.category(), view.description(), PLANNED,
				// null 이면 서비스 전역 non_null 설정이 키를 뺀다. 빈 객체를 내지 않는다 —
				// 일회성과 "반복인데 규칙이 비었다" 가 구분돼야 한다.
				view.recurrence() == null ? null : new Recurrence(
						view.recurrence().frequency(), view.recurrence().interval(),
						view.recurrence().dayOfMonth(), view.recurrence().effectiveFrom(),
						view.recurrence().effectiveTo(), view.recurrence().invalidDayPolicy()),
				view.excluded(), view.createdAt(), view.updatedAt());
	}
}
