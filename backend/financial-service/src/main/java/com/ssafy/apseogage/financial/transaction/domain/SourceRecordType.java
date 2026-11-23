package com.ssafy.apseogage.financial.transaction.domain;

import java.util.Optional;

/**
 * {@code financial.source_record.record_type} 의 허용값 (V1 주석).
 *
 * <p>값마다 {@link CashFlowNormalizer} 구현이 하나씩 붙는다. <b>구현이 없는 값은 아직
 * 공통 이벤트로 변환되지 않는다</b> — 이 enum 을 읽으면 무엇이 비어 있는지 보인다.
 * 빈 자리를 채우는 사람은 {@code CashFlowNormalizer} 를 구현하고 그 소스의 적재 경로에서
 * {@code CashFlowEventWriter} 에 넘기면 된다. 분기를 더할 곳은 없다.
 *
 * <p>변환기 유무는 {@code CashFlowNormalizerCoverageTest} 가 목록으로 확인한다.
 * 여기 값을 더하면 그 테스트가 먼저 말해준다.
 */
public enum SourceRecordType {

	/** 계좌 거래. 변환기 있음 — {@link BankTransactionNormalizer} (BE-013). */
	BANK_TRANSACTION,

	/** POS 일별 매출. 변환기 없음 — {@code pos_daily_sales} 까지만 적재된다 (BE-007). */
	POS_SALE,

	/** 카드 정산 명세. 변환기 없음 — {@code settlement_expectation} 까지만 적재된다 (BE-008). */
	CARD_SETTLEMENT,

	/** 배달 정산 명세. 변환기 없음 — {@code settlement_expectation} 까지만 적재된다 (BE-009). */
	DELIVERY_SETTLEMENT,

	/** 대출·마이너스통장. 변환기 없음 — {@code loan_account} 로 간다 (BE-006). */
	LOAN,

	/** 사용자 입력 원본. 변환기 없음 — 예정 수입·지출은 원본 없이 이벤트를 만든다 (BE-011). */
	USER_INPUT;

	/**
	 * DB 문자열을 해석한다.
	 *
	 * <p>{@link Optional} 인 이유는 모르는 값이 예외가 아니기 때문이다. 다른 기능이 새 소스를
	 * 추가하면서 이 enum 을 갱신하지 않았다는 뜻이고, 그 원본은 "변환기 없음" 으로 세고
	 * 넘어가야 한다. 던지면 수집 배치 전체가 남의 소스 때문에 죽는다.
	 */
	public static Optional<SourceRecordType> from(String raw) {
		if (raw == null) {
			return Optional.empty();
		}
		for (SourceRecordType type : values()) {
			if (type.name().equals(raw)) {
				return Optional.of(type);
			}
		}
		return Optional.empty();
	}
}
