package com.ssafy.apseogage.financial.transaction.domain;

import com.ssafy.apseogage.financial.integration.domain.Direction;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * {@code financial.cash_flow_event} 한 행이 될 값 (FR-NORM-001).
 *
 * <p>{@link CashFlowNormalizer} 의 출력이다. 엔티티가 아니라 값이라 컨테이너 없이
 * 매핑 규칙을 검증할 수 있다.
 *
 * <h2>여기 없는 컬럼</h2>
 * <ul>
 *   <li>{@code public_id} — 생성 시각에 의존하는 값이라 도메인에서 만들지 않는다.
 *       적재하는 쪽이 붙인다</li>
 *   <li>{@code recurrence_rule} — 사용자가 등록한 예정 수입·지출의 반복 규칙이다
 *       (FR-DATA-012, BE-011). 원본에서 변환된 이벤트에는 언제나 없다</li>
 *   <li>{@code created_at} / {@code updated_at} — 시계는 적재하는 쪽이 읽는다</li>
 * </ul>
 *
 * @param amount     원 단위 정수 <b>절댓값</b>. 부호는 {@code direction} 이 가진다 (FR-NORM-003)
 * @param occurredAt 실제 발생 시각. {@code OBSERVED} 면 반드시 있다
 * @param expectedAt 예정 시각. 예정 이벤트가 아니면 {@code null}
 * @param eventMetadata 원본 부가 정보. 원본에 없는 키는 넣지 않는다 (field-mapping §3.2)
 */
public record NormalizedCashFlow(
		long businessId,
		Long storeId,
		long sourceRecordId,
		CashFlowEventType eventType,
		Direction direction,
		long amount,
		FlowStatus flowStatus,
		Instant occurredAt,
		Instant expectedAt,
		TransactionCategory category,
		String description,
		CashFlowSourceType sourceType,
		boolean affectsCashBalance,
		boolean excluded,
		boolean oneTime,
		String counterpartyName,
		String counterpartyNameNormalized,
		ClassificationSource classificationSource,
		BigDecimal classificationConfidence,
		Map<String, Object> eventMetadata,
		boolean userConfirmed,
		ReviewStatus reviewStatus) {

	/** {@code description} · {@code counterparty_name} 컬럼 길이. */
	public static final int TEXT_LIMIT = 255;

	public NormalizedCashFlow {
		Objects.requireNonNull(eventType, "eventType");
		Objects.requireNonNull(direction, "direction");
		Objects.requireNonNull(flowStatus, "flowStatus");
		Objects.requireNonNull(category, "category");
		Objects.requireNonNull(sourceType, "sourceType");
		Objects.requireNonNull(classificationSource, "classificationSource");
		Objects.requireNonNull(reviewStatus, "reviewStatus");

		if (amount < 0L) {
			// cash_flow_event_amount_ck 가 어차피 막지만, 여기서 막으면 어느 원본인지 아는
			// 자리에서 터진다. 제약 위반으로 터지면 메시지에 원본 식별자가 없다.
			throw new IllegalArgumentException(
					"금액은 절댓값이다. 방향은 direction 으로 표현한다 (FR-NORM-003): " + amount);
		}
		if (flowStatus == FlowStatus.OBSERVED && occurredAt == null) {
			// 완료 기준이 "날짜가 존재한다" 다 (FR-NORM-001). 발생 시각 없는 확정 거래를
			// 만들면 어느 달에 속하는지 말할 수 없고, 반복 탐지도 잔액 대사도 할 수 없다.
			throw new IllegalArgumentException(
					"OBSERVED 인데 발생 시각이 없다 — sourceRecordId=" + sourceRecordId);
		}
		if (tooLong(description) || tooLong(counterpartyName)) {
			// 절단은 매핑 규칙이라 변환기가 한다. 여기까지 온 긴 문자열은 절단을 빠뜨린 것이다.
			throw new IllegalArgumentException(
					"description / counterpartyName 이 " + TEXT_LIMIT + "자를 넘는다 — 변환기가 절단해야 한다");
		}
		eventMetadata = eventMetadata == null || eventMetadata.isEmpty()
				? Map.of()
				: Collections.unmodifiableMap(new LinkedHashMap<>(eventMetadata));
	}

	private static boolean tooLong(String text) {
		return text != null && text.length() > TEXT_LIMIT;
	}

	/** 컬럼 길이에 맞춰 자른다. {@code null} 은 그대로 둔다 — 빈 문자열로 만들지 않는다. */
	public static String truncate(String text) {
		if (text == null || text.length() <= TEXT_LIMIT) {
			return text;
		}
		return text.substring(0, TEXT_LIMIT);
	}
}
