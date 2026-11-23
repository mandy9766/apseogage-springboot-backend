package com.ssafy.apseogage.simulation.ai.chat.presentation;

import com.ssafy.apseogage.simulation.ai.chat.application.QueryContextService;
import com.ssafy.apseogage.simulation.ai.chat.domain.QueryContext;
import com.ssafy.apseogage.simulation.common.api.ApiPaths;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.common.web.InternalContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 질의 가능 범위 조회 ({@code AI-14}).
 *
 * <p><b>챗봇의 진입점이다.</b> 화면이 질문을 보내기 전에 한 번 부르고, 받은
 * {@code basis} 를 {@code AI-11} 의 {@code expectedBasis} 로 그대로 넘긴다
 * ({@code OQ-020}). 이 엔드포인트가 없으면 {@code AI-11} 을 호출할 수 있는
 * 클라이언트가 존재하지 않는다.
 *
 * <p>공개 경로 {@code /api/v1/businesses/{businessId}/stores/{storeId}/ai/context} 는
 * Gateway 몫이고 그 라우팅 계층은 아직 없다 — {@code FIN-I03}·{@code AI-11} 과 같은
 * 상태다.
 *
 * <p><b>서버 상태를 만들지 않는다</b> ({@code FR-AI-021}, {@code BR-044}). 대화를
 * 생성하지 않으므로 {@code POST} 가 아니라 {@code GET} 이고 {@code Idempotency-Key} 도
 * 쓰지 않는다 — 반복 호출해도 만들 레코드가 없다.
 */
@RestController
@RequestMapping(ApiPaths.INTERNAL + "/stores/{storeId}")
public class QueryContextController {

	private final QueryContextService service;

	public QueryContextController(QueryContextService service) {
		this.service = service;
	}

	/**
	 * 무엇을 물어볼 수 있고 어느 기준 시점인지.
	 *
	 * @param scenarioId 기준으로 삼을 계획의 공개 ID (선택). 그 계획의 버전과
	 *                   {@code stale} 여부를 함께 받는다
	 */
	@GetMapping("/ai/context")
	public QueryContextResponse context(
			@PathVariable long storeId,
			@RequestParam(required = false) String scenarioId,
			InternalContext context) {

		if (!context.matchesStore(storeId)) {
			// 403 을 쓰지 않는다 — 자원 존재를 알려주지 않는다 (공통규약 §13.4).
			throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
		}

		QueryContext result = service.describe(
				context.userId(), context.businessId(), storeId, scenarioId);

		return QueryContextResponse.from(result);
	}
}
