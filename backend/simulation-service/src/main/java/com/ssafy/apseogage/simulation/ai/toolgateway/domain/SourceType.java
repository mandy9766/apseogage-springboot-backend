package com.ssafy.apseogage.simulation.ai.toolgateway.domain;

/**
 * 근거의 출처 종류 (FR-AI-018).
 *
 * <p>사용자는 답변의 각 근거가 내 가게 데이터인지, 저장한 계획인지, 외부 상권 자료인지
 * 구분할 수 있어야 한다. 그 구분이 화면 Badge 와 출처 표기의 기준이 된다.
 *
 * <p>{@link #EXTERNAL} 만 별도의 사용자 동의를 요구한다 (FR-AI-017).
 */
public enum SourceType {

	/** 권한이 확인된 현재 사업장의 매출·비용·순현금흐름·정산 (financial 소유). */
	STORE,

	/** 사용자가 저장한 계획과 그 계산 결과 (simulation 소유). */
	PLAN,

	/** 소상공인365 등 외부 기관 상권 자료. 동의 없이는 조회하지 않는다. */
	EXTERNAL
}
