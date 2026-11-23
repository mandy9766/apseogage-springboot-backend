package com.ssafy.apseogage.financial.pattern.presentation;

import com.ssafy.apseogage.financial.common.api.ApiPaths;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.pattern.application.RecurringCandidateAiClassification;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Rule 미분류 후보 하나에 AI-I06 제안을 적용하는 내부 실행 경로 (FIN-I36). */
@RestController
@RequestMapping(ApiPaths.INTERNAL + "/stores/{storeId}/recurring-candidates")
public class RecurringCandidateAiController {

	private final RecurringCandidateAiClassification classification;

	public RecurringCandidateAiController(RecurringCandidateAiClassification classification) {
		this.classification = classification;
	}

	@PostMapping("/{candidateId}/ai-classification")
	public RecurringCandidateAiClassificationResponse classify(
			@PathVariable long storeId, @PathVariable String candidateId, InternalContext context) {
		if (!context.matchesStore(storeId)) {
			throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
		}
		return RecurringCandidateAiClassificationResponse.from(
				classification.classify(context.businessId(), storeId, candidateId));
	}
}
