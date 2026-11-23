package com.ssafy.apseogage.simulation.ai.chat.presentation;

import com.ssafy.apseogage.simulation.ai.chat.application.CapabilityResolver;
import com.ssafy.apseogage.simulation.ai.chat.application.ChatAnswerService;
import com.ssafy.apseogage.simulation.ai.chat.application.ResponseBudget;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatAnswer;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatQuestion;
import com.ssafy.apseogage.simulation.ai.chat.infrastructure.ChatScenarioResolver;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolBasis;
import com.ssafy.apseogage.simulation.common.api.ApiPaths;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.common.web.InternalContext;
import java.util.Optional;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 챗봇 질문 ({@code AI-11}).
 *
 * <p>{@code FIN-I03} 이 세운 {@code /internal} 패턴을 따른다. 공개 경로
 * {@code /api/v1/businesses/{businessId}/stores/{storeId}/ai/questions} 는 Gateway
 * 몫이고, 그 라우팅 계층은 아직 없다.
 *
 * <p><b>대화를 저장하지 않는다</b> ({@code FR-AI-021}, {@code BR-044}). 이 요청이
 * 만드는 DB 행이 없으므로 {@code Idempotency-Key} 도 쓰지 않는다 — 중복 요청이 중복
 * 레코드를 만들 수 없다.
 */
@RestController
@RequestMapping(ApiPaths.INTERNAL + "/stores/{storeId}")
public class ChatQuestionController {

	private final ChatAnswerService service;
	private final CapabilityResolver capabilityResolver;
	private final ChatScenarioResolver scenarioResolver;

	public ChatQuestionController(
			ChatAnswerService service,
			CapabilityResolver capabilityResolver,
			ChatScenarioResolver scenarioResolver) {

		this.service = service;
		this.capabilityResolver = capabilityResolver;
		this.scenarioResolver = scenarioResolver;
	}

	/**
	 * 질문에 동기로 답한다.
	 *
	 * <p>예산은 <b>가장 먼저</b> 시작한다. 계획·조회·생성이 모두 그 안에서 끝나야 하고,
	 * 계산 시작 후에 세면 앞단 처리 시간이 예산에서 빠진다.
	 */
	@PostMapping("/ai/questions")
	public ChatAnswerResponse ask(
			@PathVariable long storeId,
			@RequestBody ChatQuestionRequest request,
			InternalContext context) {

		ResponseBudget budget = ResponseBudget.start();

		if (!context.matchesStore(storeId)) {
			// 403 을 쓰지 않는다 — 자원 존재를 알려주지 않는다 (공통규약 §13.4).
			throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
		}

		ChatQuestion question = request.toQuestion();
		long twinVersion = request.requireTwinVersion();

		// 계획을 지정했으면 공개 ID 를 내부 PK 로 바꾼다. 없으면 404 다 —
		// 남의 계획인지 없는 계획인지 구분해 알려주지 않는다.
		Optional<ChatScenarioResolver.Resolved> scenario = request.hasScenario()
				? Optional.of(scenarioResolver
						.resolve(context.businessId(), storeId, request.scenarioId())
						.orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND)))
				: Optional.empty();

		// 계획 바구니(plan)도 그대로 넘긴다 — 빠뜨리면 "월 30만원" 에서 앞 계획이 빠진다(2026-09-27 리허설).
		ChatQuestion scoped = new ChatQuestion(
				question.content(),
				scenario.map(ChatScenarioResolver.Resolved::scenarioId).orElse(null),
				question.allowExternalSources(),
				question.history(),
				question.plan());

		AiRequestContext aiContext = new AiRequestContext(
				context.userId(),
				context.businessId(),
				storeId,
				scoped.scenarioId(),
				new ToolBasis(twinVersion,
						scenario.map(ChatScenarioResolver.Resolved::versionNo).orElse(null)),
				scoped.allowExternalSources(),
				capabilityResolver.resolve(scoped));

		ChatAnswer answer = service.answer(aiContext, scoped, budget);

		return ChatAnswerResponse.from(answer, budget.elapsedMillis());
	}
}
