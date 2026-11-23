package com.ssafy.apseogage.financial.transaction.domain;

/**
 * 분석 제외 사유 ({@code TX-02}).
 *
 * <p>제외해도 <b>행을 지우지 않는다.</b> {@code FR-DATA-013} 이 <i>"제외 거래는 Twin과
 * Simulation 계산에서 빠지며 감사 이력은 남는다"</i> 고 요구한다. 잔액 계산에서 빼는 것은
 * 그 값을 읽는 쪽(Twin)의 몫이다.
 */
public enum ExcludeReason {

	/** 사장님 개인 거래. */
	PERSONAL,

	/** 계좌 간 이동 — 매출도 비용도 아니다 (기획서 §21). */
	INTERNAL_TRANSFER,

	OTHER
}
