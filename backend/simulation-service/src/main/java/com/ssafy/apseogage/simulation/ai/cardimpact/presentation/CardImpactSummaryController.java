package com.ssafy.apseogage.simulation.ai.cardimpact.presentation;

import com.ssafy.apseogage.simulation.ai.cardimpact.application.CardImpactSummaryService;
import com.ssafy.apseogage.simulation.ai.cardimpact.domain.CardImpactSummary;
import com.ssafy.apseogage.simulation.common.api.ApiPaths;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.common.web.InternalContext;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 저장 전 카드 영향 요약 (공개 계약 {@code CARD-09} 를 Gateway 가 여기로 라우팅한다).
 *
 * <p><b>{@code /internal} 아래에 두는 이유.</b> 도메인 서비스는 외부 진입점이 아니다.
 * 공개 {@code /api/v1/businesses/{businessId}/stores/{storeId}/card-impact-summary} 는
 * Gateway 가 받아 인증·Ownership 을 판정하고 이 경로로 넘긴다. Nginx 는
 * {@code /internal/} 을 외부로 라우팅하지 않는다 (공통규약 §13.1). {@code AI-06} 과 같은
 * 방식이다.
 *
 * <p>공개 경로에 있는 {@code businessId} 가 여기 없는 것은 의도다 —
 * <b>범위는 헤더가 정본이다</b> ({@code OQ-013}).
 *
 * <p><b>저장하지 않는다.</b> {@code POST} 이지만 만들어지는 자원이 없어
 * {@code Location} 도 {@code 201} 도 없다. 멱등성 키를 받지 않는 것도 같은 이유다 —
 * 쓰기가 없어 중복 요청이 상태를 바꾸지 않는다 (Spec 설계 7).
 */
@RestController
@RequestMapping(ApiPaths.INTERNAL + "/stores/{storeId}")
public class CardImpactSummaryController {

	private final CardImpactSummaryService service;

	public CardImpactSummaryController(CardImpactSummaryService service) {
		this.service = service;
	}

	/**
	 * 아직 저장하지 않은 카드의 종합 영향 요약.
	 *
	 * <p><b>AI 장애는 {@code 200} 이다.</b> {@code status=UNAVAILABLE} 로 알리고
	 * {@code summary} 를 {@code null} 로 둔다. 화면은 입력 내용과 저장·Simulation 경로를
	 * 그대로 유지한다 ({@code FR-AI-013}, {@code CARD-09} §4).
	 *
	 * <p>{@code 400} 은 AI 를 부르기 <b>전</b> 단계에서만 난다 — 효과·실행 월 형식 위반이다.
	 *
	 * @throws BusinessException {@code UNAUTHORIZED} — 필수 헤더 누락 (Resolver 판정).
	 *                           {@code RESOURCE_NOT_FOUND} — 경로와 헤더의 매장 불일치.
	 *                           {@code VALIDATION_ERROR} — 효과·실행 월 형식 또는 범위 위반
	 */
	@PostMapping("/card-impact-summary")
	public CardImpactSummaryResponse summarize(
		@PathVariable long storeId,
		@RequestBody CardImpactSummaryRequest request,
		InternalContext context) {

		// 경로와 헤더가 다르면 404 다. 403 이 아니다 — 자원 존재를 알려주지 않는다.
		if (!context.matchesStore(storeId)) {
			throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
		}

		if (request == null) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		}

		CardImpactSummary summary = service.summarize(request.toInput());
		return CardImpactSummaryResponse.from(summary);
	}
}
