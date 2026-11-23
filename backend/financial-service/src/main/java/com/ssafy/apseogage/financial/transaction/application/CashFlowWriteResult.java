package com.ssafy.apseogage.financial.transaction.application;

/**
 * 원본 1건을 공통 이벤트로 옮긴 결과.
 *
 * <p>셋을 구분하는 이유는 집계에서 뜻이 다르기 때문이다. {@link #ALREADY_PRESENT} 는
 * 재수집이 정상 동작한 것이고, {@link #FAILED} 는 사람이 봐야 하는 것이다. 하나로 합치면
 * "이벤트가 안 늘었다" 가 정상인지 고장인지 구분되지 않는다.
 */
public enum CashFlowWriteResult {

	/** 새로 만들었다. */
	CREATED,

	/** 같은 원본의 이벤트가 이미 있다. 재처리 멱등이 작동한 것이다 (FR-NORM-001). */
	ALREADY_PRESENT,

	/**
	 * 변환하지 못했다. 원본은 {@code RECEIVED} 로 남아 다음 시도의 대상이 된다.
	 *
	 * <p>같은 원본이 매번 여기로 오면 고쳐야 할 결함이다. 그래서 건수만 세지 않고
	 * {@code sourceRecordId} 를 로그에 남긴다.
	 */
	FAILED
}
