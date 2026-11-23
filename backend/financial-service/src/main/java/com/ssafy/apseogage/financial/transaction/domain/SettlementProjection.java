package com.ssafy.apseogage.financial.transaction.domain;

import java.time.LocalDate;
import java.util.Objects;

/**
 * 승인된 정산 가정을 POS 매출 한 건에 적용한 결과 (BE-015 · FR-REC-002).
 *
 * <p>{@link SettlementExpectationNormalizer} 의 입력이다. 계산은 이미 끝난 상태로 들어온다 —
 * 공제율과 지연일을 여기까지 들고 오지 않는 이유는 변환기가 계산을 다시 하지 않게
 * 하기 위해서다. 숫자를 만드는 곳은 {@code SettlementEstimator.project} 하나다.
 *
 * <p>가정 버전을 함께 나른다. 어느 승인값으로 만든 예정인지를 이벤트에 남기지 않으면
 * 나중에 가정이 바뀌었을 때 무엇을 다시 계산해야 하는지 알 수 없다.
 *
 * @param salesDate         매출 영업일. 예정일의 기준점이다
 * @param paymentChannel    {@code settlement_expectation.payment_channel}. POS 카드 매출은 {@code CARD}
 * @param grossAmount       공제 전 매출. {@code pos_daily_sales.net_sales_amount} 다 —
 *                          취소·환불을 이미 뺀 값이 정산 기준이다 (field-mapping §9.1)
 * @param deductionAmount   수수료·공제액
 * @param expectedNetAmount 실제로 들어올 금액. {@code grossAmount - deductionAmount}
 * @param expectedOn        입금 예정일. 매출일 + 달력일 지연
 * @param assumptionVersion 이 값을 만든 {@code settlement_assumption.version}
 */
public record SettlementProjection(
		LocalDate salesDate,
		String paymentChannel,
		long grossAmount,
		long deductionAmount,
		long expectedNetAmount,
		LocalDate expectedOn,
		long assumptionVersion) {

	public SettlementProjection {
		Objects.requireNonNull(salesDate, "salesDate");
		Objects.requireNonNull(paymentChannel, "paymentChannel");
		Objects.requireNonNull(expectedOn, "expectedOn");
		if (grossAmount - deductionAmount != expectedNetAmount) {
			// field-mapping §8 검증 규칙 1 — 두 값으로 나머지를 계산해 채우지 않는다.
			// 어긋나면 계산한 쪽이 틀린 것이라 여기서 멈춘다.
			throw new IllegalArgumentException("정산 금액이 맞지 않는다 gross=" + grossAmount
					+ " deduction=" + deductionAmount + " net=" + expectedNetAmount);
		}
		if (expectedOn.isBefore(salesDate)) {
			throw new IllegalArgumentException(
					"입금 예정일이 매출일보다 앞선다 salesDate=" + salesDate + " expectedOn=" + expectedOn);
		}
	}
}
