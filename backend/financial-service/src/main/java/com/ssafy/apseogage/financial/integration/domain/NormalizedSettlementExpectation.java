package com.ssafy.apseogage.financial.integration.domain;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 정산 예정 1건. {@code financial.settlement_expectation} + 짝이 되는
 * {@code cash_flow_event}({@code flow_status = EXPECTED}) 가 된다.
 *
 * <p>{@code settlement_expectation.cash_flow_event_id} 가 NOT NULL 이므로
 * 적재 순서는 <b>cash_flow_event 가 먼저</b>다 (field-mapping §8.1).
 *
 * @param deductionAmount 공제 성분이 여러 열이면 <b>합계</b>. 성분 내역은 {@link #deductionBreakdown()} 에 보존한다
 * @param expectedSettlementAt NOT NULL. 파일에 없으면 추정하지 않고 Import 를 실패시킨다 (BR-045)
 * @param deductionBreakdown 원본 열 이름을 그대로 키로 쓴다. {@code event_metadata} 로 간다
 */
public record NormalizedSettlementExpectation(
		Long businessId,
		ProviderCode provider,
		PaymentChannel paymentChannel,
		String externalRecordId,
		LocalDate salesDate,
		LocalDate salesPeriodStart,
		LocalDate salesPeriodEnd,
		long grossAmount,
		long deductionAmount,
		long expectedNetAmount,
		OffsetDateTime expectedSettlementAt,
		Map<String, Long> deductionBreakdown) {

	/** {@code gross - deduction == expectedNet} 가 성립하는지. 어긋나면 오류 행이다 (field-mapping §8). */
	public boolean amountsConsistent() {
		return grossAmount - deductionAmount == expectedNetAmount;
	}
}
