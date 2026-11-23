package com.ssafy.apseogage.simulation.ai.cardrecommendation.presentation;

import com.ssafy.apseogage.simulation.ai.cardrecommendation.application.CardRecommendationService;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.application.TwinBasisPort;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.CardRecommendation;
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
 * 카드 나비효과 정성 추천 (공개 계약 {@code CARD-10} 을 Gateway 가 여기로 라우팅한다).
 *
 * <p>내부 ID 는 {@code SIM-I05} 다 — {@code SIM-I04} 는 {@code S15P21A308-392}(상권 비교
 * 기준)가 가져갔다.
 *
 * <p>공개 경로에 있는 {@code businessId} 가 여기 없는 것은 의도다 —
 * <b>범위는 헤더가 정본이다</b> ({@code OQ-013}).
 *
 * <p><b>저장하지 않는다.</b> {@code POST} 이지만 만들어지는 자원이 없어 {@code Location}
 * 도 {@code 201} 도 없다. 추천을 고르는 것만으로 카드·효과·승인 상태가 생기지 않는다.
 */
@RestController
@RequestMapping(ApiPaths.INTERNAL + "/stores/{storeId}")
public class CardRecommendationController {

	private final CardRecommendationService service;

	public CardRecommendationController(CardRecommendationService service) {
		this.service = service;
	}

	/**
	 * 입력 전 카드의 정성 추천.
	 *
	 * <p><b>AI 계층의 실패는 {@code 200} 이다.</b> {@code AI-I05} 의 {@code 422}(빈 추천·
	 * 미지원 유형)를 그대로 올리지 않는다 — 공개 계약의 {@code 422} 는
	 * {@code useExternalContext} 전용이라 같은 코드로 내보내면 클라이언트가 "동의가
	 * 필요하다" 와 "AI 가 실패했다" 를 구분할 수 없다.
	 *
	 * @throws BusinessException {@code RESOURCE_NOT_FOUND} — 경로와 헤더의 매장 불일치,
	 *                           Twin 접근 불가. {@code VALIDATION_ERROR} — 형식 위반.
	 *                           {@code EXTERNAL_CONTEXT_CONSENT_REQUIRED} — 외부 문맥 요청
	 */
	@PostMapping("/card-effect-recommendations")
	public CardRecommendationResponse recommend(
		@PathVariable long storeId,
		@RequestBody CardRecommendationRequest request,
		InternalContext context) {

		// 경로와 헤더가 다르면 404 다. 403 이 아니다 — 자원 존재를 알려주지 않는다.
		if (!context.matchesStore(storeId)) {
			throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
		}
		if (request == null) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		}

		CardRecommendation result = service.recommend(new TwinBasisPort.Scope(context.userId(), context.businessId(), storeId), request.toInput());
		return CardRecommendationResponse.from(result);
	}
}
