package com.ssafy.apseogage.financial.transaction.presentation;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.ssafy.apseogage.financial.transaction.application.TransactionClassificationChange;

/**
 * {@code TX-02} 응답.
 *
 * @param affectedTransactionCount <b>이번 호출이 실제로 바꾼 수</b>다. 같은 요청이라도 달라질
 *                                 수 있고, 이미 그 값이면 {@code 0} 이다
 * @param twinRebuildRequired      재생성이 <b>필요하다는 신호</b>일 뿐 반영 완료가 아니다
 *
 * <p>{@code createdRule.counterpartyPattern} 은 {@code TX-05} 와 같은 거래처 원문 표시이다.
 * 저장·매칭 원문과 같다 — 응답만 가린다.
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record TransactionClassificationResponse(
		String transactionId,
		String category,
		String classificationSource,
		boolean excluded,
		String appliedScope,
		int affectedTransactionCount,
		CreatedRule createdRule,
		String memo,
		boolean twinRebuildRequired,
		boolean oneTime) {

	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record CreatedRule(String ruleId, String counterpartyPattern, boolean revertible) {
	}

	public static TransactionClassificationResponse from(TransactionClassificationChange.Result r) {
		return new TransactionClassificationResponse(
				r.transactionId(),
				r.category(),
				r.classificationSource(),
				r.excluded(),
				r.appliedScope().name(),
				r.affectedTransactionCount(),
				r.createdRule() == null ? null : new CreatedRule(
						r.createdRule().publicId(),
						r.createdRule().counterparty(),
						r.createdRule().revertible()),
				r.memo(),
				r.twinRebuildRequired(), r.oneTime());
	}
}
