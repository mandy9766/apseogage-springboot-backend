package com.ssafy.apseogage.financial.transaction.presentation;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.ssafy.apseogage.financial.transaction.application.ClassificationRuleQuery;
import java.time.OffsetDateTime;

/**
 * {@code TX-03} 응답 한 건.
 *
 * @param counterpartyPattern {@code TX-05} 와 같은 거래처 원문 표시. 저장·매칭 원문과 같다
 * @param category   확정 분류. <b>제외만 하는 규칙은 {@code null}</b> 이다 — 임의 분류를
 *                   채우지 않는다 (BR-013)
 * @param createdBy  계약의 {@code createdBy} 다 — {@code rule_type} 컬럼에서 온다.
 *                   {@code created_by_user_id}(사람)와 다른 값이다
 * @param revertible 저장하지 않고 파생한다. 저장하면 규칙 상태와 어긋난다
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ClassificationRuleResponse(
		String ruleId,
		String counterpartyPattern,
		String category,
		boolean excluded,
		String excludeReason,
		long appliedCount,
		String createdBy,
		OffsetDateTime createdAt,
		boolean revertible) {

	public static ClassificationRuleResponse from(ClassificationRuleQuery.RuleView v) {
		return new ClassificationRuleResponse(
				v.ruleId(), v.counterpartyPattern(), v.category(),
				v.excluded(), v.excludeReason(), v.appliedCount(),
				v.createdBy(), v.createdAt(), v.revertible());
	}
}
