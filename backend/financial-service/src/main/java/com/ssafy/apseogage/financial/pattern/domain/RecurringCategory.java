package com.ssafy.apseogage.financial.pattern.domain;

/**
 * 반복 후보의 분류 (FR-NORM-005, FR-NORM-009).
 *
 * <p>앞의 일곱 값은 FR-NORM-005 가 제시하도록 요구한 항목이다 — 임대료·급여·대출/리스·
 * 공과금·구독·식자재.
 *
 * <h2>{@code OTHER} 와 {@code UNCLASSIFIED} 는 다르다</h2>
 * <ul>
 *   <li>{@link #OTHER} — 사용자가 <b>"기타" 를 고른</b> 결과다. 분류가 끝난 상태다
 *   <li>{@link #UNCLASSIFIED} — <b>판정하지 못한</b> 상태다. 확인할 대상으로 남는다
 * </ul>
 * FR-NORM-009 는 분류하지 못한 거래를 미분류로 <b>보존</b>하라고 요구한다.
 * 판정 실패를 {@code OTHER} 로 내리면 "분류했다" 는 뜻이 되어 사용자가 확인할 목록에서
 * 빠진다. 그래서 <b>Rule 은 {@code OTHER} 를 산출하지 않는다</b> —
 * {@link CategoryClassifier} 가 이것을 지키고 테스트가 잠근다.
 *
 * <p>정산 카테고리({@code CARD_SETTLEMENT} 등)가 없는 것은 의도적이다. 정산 입금을 반복
 * 유입 후보로 만들면 {@code settlement_expectation} 경로와 같은 돈을 두 번 센다
 * (FR-REC-001, FR-REC-006). Twin 의 {@code recurringInflows} enum 과 같은 집합이 아니다.
 */
public enum RecurringCategory {

	/** 임대료. */
	RENT,

	/** 급여성 지출. 직원 수를 확정하지 않고 수취인 수만 제시한다 (FR-NORM-007). */
	PAYROLL,

	/** 대출 상환. */
	LOAN,

	/** 리스료. */
	LEASE,

	/** 공과금. */
	UTILITY,

	/** 구독료. */
	SUBSCRIPTION,

	/** 식자재·소모품 공급. */
	SUPPLY,

	/** 기타. <b>사용자만 고를 수 있다.</b> Rule 이 판정 실패로 내리는 값이 아니다. */
	OTHER,

	/** 미분류. 반복성은 확실하지만 의미를 정하지 못한 상태다 (FR-NORM-009). */
	UNCLASSIFIED
}
