package com.ssafy.apseogage.financial.pattern.presentation;

import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternEntity;
import java.math.BigDecimal;

/** FIN-I36 실행 결과. REC-01과 같은 저장 필드를 즉시 확인하기 위한 내부 응답이다. */
public record RecurringCandidateAiClassificationResponse(
		String candidateId,
		String suggestedCategory,
		String classificationSource,
		BigDecimal categoryConfidence,
		String categoryReason,
		boolean needsReview) {

	static RecurringCandidateAiClassificationResponse from(RecurringPatternEntity row) {
		return new RecurringCandidateAiClassificationResponse(row.getPublicId(),
				row.getSuggestedCategory().name(), row.getCategorySource().name(),
				row.getCategoryConfidence(), row.getCategoryReason(), row.isNeedsReview());
	}
}
