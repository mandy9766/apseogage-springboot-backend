package com.ssafy.apseogage.simulation.ai.explanation.presentation;

import com.ssafy.apseogage.simulation.ai.explanation.application.ResultExplanationService;
import com.ssafy.apseogage.simulation.ai.explanation.domain.ResultExplanation;
import com.ssafy.apseogage.simulation.common.api.ApiPaths;
import com.ssafy.apseogage.simulation.common.api.PublicId;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.common.web.InternalContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 시뮬레이션 결과 설명 (공개 계약 {@code AI-06} 을 Gateway 가 여기로 라우팅한다).
 *
 * <p><b>{@code /internal} 아래에 두는 이유.</b> 도메인 서비스는 외부 진입점이 아니다.
 * 공개 {@code /api/v1/businesses/{businessId}/stores/{storeId}/simulation-results/{resultId}/explanation}
 * 은 Gateway 가 받아 인증·Ownership 을 판정하고 이 경로로 넘긴다. Nginx 는
 * {@code /internal/} 을 외부로 라우팅하지 않는다 (공통규약 §13.1).
 * {@code AI-11}·{@code AI-14}·{@code AI-15} 와 같은 방식이다.
 *
 * <p>공개 경로에 있는 {@code businessId} 가 여기 없는 것은 의도다 —
 * <b>범위는 헤더가 정본이다</b> ({@code OQ-013}). 경로에 두면 두 출처가 생기고,
 * 둘이 어긋날 때 무엇을 믿을지가 또 하나의 규약이 된다.
 *
 * <p><b>판정하지 않는다.</b> 조립은 {@code ResultExplanationService}, 교차검증은
 * {@code SummaryVerifier} 가 한다. 여기서는 범위 확인과 형식 검증만 한다.
 */
@RestController
@RequestMapping(ApiPaths.INTERNAL + "/stores/{storeId}/simulation-results/{resultId}")
public class ResultExplanationController {

	private final ResultExplanationService service;

	public ResultExplanationController(ResultExplanationService service) {
		this.service = service;
	}

	/**
	 * 결과 하나의 설명.
	 *
	 * <p><b>AI 장애는 {@code 200} 이다.</b> {@code explanationStatus=UNAVAILABLE} 로
	 * 알리고 계산값은 그대로 내보낸다 ({@code FR-AI-013}, {@code AI-I02} §6).
	 * 계약 상태표의 {@code 503} 은 이 경로에서 쓰지 않는다 — 판단 근거는 {@code OQ-032}.
	 *
	 * @throws BusinessException {@code UNAUTHORIZED} — 필수 헤더 누락 (Resolver 판정).
	 *                           {@code RESOURCE_NOT_FOUND} — 경로와 헤더의 매장 불일치.
	 *                           {@code RESULT_NOT_FOUND} — 없거나 남의 사업장 결과.
	 *                           {@code EXPLANATION_NOT_AVAILABLE_FOR_PREVIEW} — Preview 결과.
	 *                           {@code VALIDATION_ERROR} — {@code resultId} 형식 오류
	 */
	@GetMapping("/explanation")
	public ResultExplanationResponse explanation(
			@PathVariable long storeId,
			@PathVariable String resultId,
			InternalContext context) {

		// 경로와 헤더가 다르면 404 다. 403 이 아니다 — 자원 존재를 알려주지 않는다.
		if (!context.matchesStore(storeId)) {
			throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
		}

		// 형식이 틀린 값은 400 이지 404 가 아니다. DB 까지 가기 전에 막는다.
		// IllegalArgumentException 을 GlobalExceptionHandler 가 400 으로 바꾼다.
		PublicId parsed = PublicId.parse(PublicId.Prefix.RESULT, resultId);

		ResultExplanation explanation =
				service.explain(context.businessId(), storeId, parsed.toString());

		return ResultExplanationResponse.from(explanation);
	}
}
