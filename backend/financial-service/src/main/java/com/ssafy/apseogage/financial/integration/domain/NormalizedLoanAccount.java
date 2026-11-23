package com.ssafy.apseogage.financial.integration.domain;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 부채 계정 1건. {@code financial.loan_account} 에 대응한다.
 *
 * <p>현금성 계좌와 <b>같은 목록에 담지 않는다</b> — 상계해 하나의 숫자로 보여주는 것을
 * 구조적으로 막기 위해서다 (FR-DATA-020).
 *
 * <p>마이너스통장도 여기로 온다. 이때 {@code outstandingBalance} 는 한도가 아니라
 * <b>사용액</b>이다 (field-mapping §5.2).
 *
 * @param outstandingBalance 원 단위 정수. Double 로 오는 값은 Adapter 경계에서 변환한다 (field-mapping §5.3)
 * @param interestRate {@code DECIMAL(10,6)}. Double 을 문자열 경유로 변환한다
 */
public record NormalizedLoanAccount(
		Long businessId,
		ProviderCode provider,
		String externalLoanId,
		String productName,
		long outstandingBalance,
		BigDecimal interestRate,
		LocalDate maturityAt,
		Integer repaymentDay,
		Long repaymentAmount,
		LocalDate nextRepaymentAt,
		String repaymentType) {
}
