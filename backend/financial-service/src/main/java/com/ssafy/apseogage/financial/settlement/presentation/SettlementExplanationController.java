package com.ssafy.apseogage.financial.settlement.presentation;

import com.ssafy.apseogage.financial.common.api.ApiPaths;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.settlement.application.SettlementExplanationService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** FIN-I10: 기존 조회/승인 API와 분리하여 AI 장애가 추정안 확인·저장을 지연시키지 않는다. */
@RestController
public class SettlementExplanationController {

	private final SettlementExplanationService service;
	public SettlementExplanationController(SettlementExplanationService service) { this.service = service; }

	@GetMapping(ApiPaths.INTERNAL + "/stores/{storeId}/settlement-assumptions/{posSourceId}/{bankSourceId}/ai-explanation")
	public SettlementExplanationService.Explanation explain(@PathVariable long storeId, @PathVariable String posSourceId,
			@PathVariable String bankSourceId, InternalContext context) {
		if (!context.matchesStore(storeId)) throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
		return service.explain(context.businessId(), storeId, posSourceId, bankSourceId);
	}
}
