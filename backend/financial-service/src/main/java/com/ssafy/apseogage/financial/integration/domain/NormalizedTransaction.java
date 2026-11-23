package com.ssafy.apseogage.financial.integration.domain;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 계좌 거래 1건. {@code source_record} 1행 + {@code cash_flow_event} 1행이 된다.
 *
 * <p>매핑 근거는 {@code docs/integration/field-mapping.md} §3 이다.
 *
 * @param externalRecordId {@code source_record.external_record_id}. 구성 규칙은 field-mapping §1.1
 * @param amount 절대값 원 단위 정수. 부호는 {@link #direction()} 이 가진다
 * @param balanceAfter 거래 후 잔액. 정규 컬럼이 없어 {@code event_metadata} 로 간다. 없으면 null
 * @param counterpartyName 원본에서 상대방을 뽑을 수 있을 때만. 못 뽑으면 null (추측하지 않는다)
 * @param metadata {@code cash_flow_event.event_metadata} 로 갈 부가 정보. 원본에 없는 키는 넣지 않는다
 */
public record NormalizedTransaction(
		Long businessId,
		ProviderCode provider,
		String externalAccountId,
		String externalRecordId,
		OffsetDateTime occurredAt,
		Direction direction,
		long amount,
		Long balanceAfter,
		String description,
		String counterpartyName,
		Map<String, Object> metadata) {
}
