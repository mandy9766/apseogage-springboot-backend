package com.ssafy.apseogage.financial.transaction.presentation;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.ssafy.apseogage.financial.transaction.application.ClassificationScopeQuery;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * {@code TX-05} 응답 — 적용 전에 사용자가 보는 것.
 *
 * <p>조건만이 아니라 <b>표본</b>도 내린다. 건수만으로는 무엇이 바뀔지 알 수 없다.
 *
 * @param scopeToken {@code TX-02} 에 그대로 돌려줄 값. 클라이언트는 내용을 해석하지 않는다
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ClassificationScopeResponse(
		String appliedScope,
		MatchCondition matchCondition,
		int affectedTransactionCount,
		List<Sample> sample,
		String scopeToken) {

	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record MatchCondition(
			String counterparty, String direction, long storeId,
			OffsetDateTime periodFrom, OffsetDateTime periodTo) {
	}

	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Sample(String transactionId, OffsetDateTime occurredAt, long amount, String category) {
	}

	public static ClassificationScopeResponse from(ClassificationScopeQuery.Scope s) {
		var c = s.matchCondition();
		return new ClassificationScopeResponse(
				s.appliedScope().name(),
				new MatchCondition(
						// 거래처가 사람 이름일 수 있다. 화면에 그대로 내리지 않는다 (NFR-006).
						c.counterparty(),
						c.direction(), c.storeId(), c.periodFrom(), c.periodTo()),
				s.affectedTransactionCount(),
				s.sample().stream()
						.map(x -> new Sample(x.transactionId(), x.occurredAt(), x.amount(), x.category()))
						.toList(),
				s.scopeToken());
	}
}
