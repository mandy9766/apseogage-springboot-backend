package com.ssafy.apseogage.simulation.ai.chat.application;

import com.ssafy.apseogage.simulation.ai.chat.domain.AnswerSource;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatAnswer;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatQuestion;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatSafeContext;
import com.ssafy.apseogage.simulation.ai.summary.application.FigureExtractor;
import com.ssafy.apseogage.simulation.ai.summary.domain.ExtractedFigure;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.simulation.ai.summary.application.SafetyPolicyGuard;
import com.ssafy.apseogage.simulation.ai.summary.application.LimitationsFilter;
import com.ssafy.apseogage.simulation.ai.summary.application.SummaryVerifier;
import com.ssafy.apseogage.simulation.ai.summary.application.VerificationResult;
import com.ssafy.apseogage.simulation.ai.summary.domain.GeneratedSummary;
import com.ssafy.apseogage.simulation.ai.toolgateway.application.ToolExecutor;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCallRequest;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolResult;
import com.ssafy.apseogage.simulation.ai.whatif.application.WhatIfAnswers;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * {@code AI-11} 오케스트레이션.
 *
 * <pre>
 * 질문 ─→ [AI-I01 Tool 계획] ─→ [Tool Gateway 실행] ─→ [수치 조립]
 *                                                       │
 *                                         ┌─────────────┘
 *                                         ↓
 *                             [AI-I02 문장 생성] ─→ [교차검증] ─→ VERIFIED
 *                                         ↑                │
 *                                         └── 재생성 1회 ───┘ (불일치)
 * </pre>
 *
 * <p><b>루프는 이 클래스가 소유한다</b> ({@code OQ-015}). AI Service 는 무상태
 * 조언자다 — 교차검증 결과를 볼 수 없고 Tool 실행 권한도 없다. 루프를 그쪽에 두면
 * LLM 이 자기 답을 자기가 통과시킨다.
 *
 * <p><b>AI 장애는 오류가 아니다.</b> 예산 안에서 감지한 LLM 실패는 {@code 200} +
 * {@code UNAVAILABLE} + 조회한 수치다 ({@code OQ-016}, {@code FR-AI-013}).
 * {@code 503} 은 응답 예산 자체를 넘겼을 때만이다.
 */
@Service
public class ChatAnswerService {

	private static final Logger log = LoggerFactory.getLogger(ChatAnswerService.class);

	/** 계약이 정한 제안 상한. AI 가 더 많이 제안하면 자른다. */
	private static final int MAX_TOOL_CALLS = 3;

	/**
	 * 1차 문장 생성 최소 여유. 연결 2 + 읽기 20 + 검증 2 = 24초.
	 *
	 * <p>이보다 적으면 시작하지 않는다 — 시작해 놓고 중간에 끊으면 소모한 시간을
	 * 되돌릴 수 없다.
	 */
	private static final Duration MIN_FIRST_NARRATION = Duration.ofSeconds(24);

	/**
	 * 재생성 최소 여유. 연결 2 + 읽기 10 + 검증 2 = 14초.
	 *
	 * <p><b>1차와 같은 값을 쓰면 재생성이 영원히 시작되지 않는다.</b> 24초를 두 번
	 * 요구하면 48초가 필요한데 전체 예산은 40초다. 계약은 "생성(재생성 포함) 25초"이므로
	 * 재생성은 1차보다 짧은 상한을 갖는 것이 맞다 (`AI-11` §3, `AiServiceAnswerNarrator`).
	 *
	 * <p>게이트가 <b>남은 예산</b>을 보므로 전체 40초를 넘지 않는다.
	 */
	private static final Duration MIN_RETRY_NARRATION = Duration.ofSeconds(14);

	/** 조회를 한 번 시도할 최소 여유. */
	private static final Duration MIN_TOOLS = Duration.ofSeconds(1);

	private final AnswerPlanner planner;
	private final AnswerNarrator narrator;

	/** 인사·능력 안내. 근거 데이터를 쓰지 않는 답변 경로다 (S15P21A308-453). */
	private final ConversationalAnswerComposer conversational;
	private final ToolExecutor toolExecutor;
	private final ChatMetricAssembler assembler;
	private final SummaryVerifier verifier;

	/** 답변이 인용한 지표를 가려내는 데 쓴다. 교차검증과 같은 추출기다. */
	private final FigureExtractor figureExtractor;

	/** 금융 안전정책 판정 (FR-AI-009, FR-AI-011, FR-AI-012). */
	private final SafetyPolicyGuard safetyGuard;

	/** 말로 하는 시뮬레이션 (Spec 2026-09-26 §E). 규칙은 그쪽에 있고 여기는 부르기만 한다. */
	private final WhatIfAnswers whatIf;

	public ChatAnswerService(
			Optional<AnswerPlanner> planner,
			Optional<AnswerNarrator> narrator,
			ToolExecutor toolExecutor,
			ChatMetricAssembler assembler,
			SummaryVerifier verifier,
			SafetyPolicyGuard safetyGuard,
			ConversationalAnswerComposer conversational,
			FigureExtractor figureExtractor) {

		// Optional 로 받는다. AI Service 주소가 없으면 빈이 없고, 그때도 이 서비스는
		// 기동해야 한다 — 조회는 되므로 UNAVAILABLE + 수치로 답할 수 있다.
		this.planner = planner.orElse(null);
		this.narrator = narrator.orElse(null);
		this.toolExecutor = toolExecutor;
		this.assembler = assembler;
		this.verifier = verifier;
		this.safetyGuard = safetyGuard;
		this.conversational = conversational;
		this.figureExtractor = figureExtractor;
		this.whatIf = new WhatIfAnswers(figureExtractor);
	}

	/**
	 * 질문에 답한다.
	 *
	 * @param context  범위·기준 버전·기능 가용성이 고정된 요청 문맥
	 * @param question 사용자 질문
	 * @param budget   응답 예산
	 * @throws BusinessException {@code QUESTION_OUT_OF_SCOPE} · {@code AI_CAPABILITY_UNAVAILABLE}
	 *                           · {@code AI_UNAVAILABLE}(예산 초과)
	 */
	public ChatAnswer answer(
			AiRequestContext context, ChatQuestion question, ResponseBudget budget) {

		// 쓸 수 있는 근거가 하나도 없으면 조회할 것이 없다. 422 다 (FR-AI-016, FR-AI-018).
		if (!CapabilityResolver.anyAvailable(context.capabilities())) {
			throw new BusinessException(ErrorCode.AI_CAPABILITY_UNAVAILABLE);
		}

		// 1. Tool 계획. 실패하면 무엇을 조회할지 모르므로 수치도 없다 (Spec E7).
		AnswerPlanner.Plan plan;
		try {
			plan = planTools(context, question, budget);
		} catch (AnswerPlanner.PlanningException e) {
			log.info("Tool 계획 실패. 수치 없이 UNAVAILABLE 로 답한다. cause={}",
					e.getClass().getSimpleName());
			return ChatAnswer.unavailable(List.of(), List.of(), context.basis(), List.of());
		}

		if (plan.outOfScope()) {
			throw new BusinessException(ErrorCode.QUESTION_OUT_OF_SCOPE);
		}

		// 1-1. 조회할 것이 없는 말(인사·능력 질문)은 여기서 갈라진다 (S15P21A308-453).
		//
		// 예전에는 이 분기가 없어서 "안녕" 이 Tool 을 하나도 못 고르고, 수치 0개로
		// 아래 assembled.isEmpty() 에 걸려 "지금은 답변을 만들 수 없습니다" 로 끝났다.
		// 버그가 아니라 이 길이 없었다.
		if (plan.intent().conversational()) {
			return conversational.compose(context, question, plan.intent());
		}

		// 1-2. 가정 계산의 금액·시작 월은 사장님이 말한 값만 남긴다 (FR-SIM-014).
		plan = whatIf.screen(plan, question);

		// 1-3. 상권 비교가 끝난 달을 쓸 수 있게 내 가게 조회에 지난달을 넣는다 (Spec 2026-09-26-ai-answer-polish 2).
		plan = AreaComparisonRange.widen(plan, java.time.LocalDate.now(java.time.ZoneId.of("Asia/Seoul")));

		// 1-4. "요즘 어때?" 가 월평균과 견줄 끝난 달을 갖게 한다 (Spec 2026-09-26-chat-accuracy-and-tone 3).
		plan = JudgmentRange.widen(plan, question.content());

		// 2. Tool 실행. 검증 실패(파라미터·기준 버전)는 여기서 예외로 올라간다.
		List<ToolResult> results = execute(context, plan, budget);

		// 2-1. 화면이 보고 있는 버전이 실제 최신과 같은지 확인한다.
		confirmBasis(context, results);

		// 2-2. 가정 계산에 빠진 값이 있으면 짐작하지 않고 되묻는다 (FR-AI-002).
		Optional<ChatAnswer> clarification = whatIf.clarification(results, context.basis());
		if (clarification.isPresent()) {
			return clarification.get();
		}

		// 3. 수치 조립. 여기부터 AI 가 인용할 수 있는 값이 고정된다 (Spec 설계 4).
		ChatMetricAssembler.Assembled assembled = assembler.assemble(results);
		List<ToolResult.Warning> warnings = warnings(results);

		if (budget.exhausted()) {
			throw budgetExceeded();
		}

		// 조회 결과가 하나도 없으면 인용할 수치가 없다. 문장을 만들면 근거 없는 문장이 된다.
		if (assembled.isEmpty()) {
			return ChatAnswer.unavailable(
					List.of(), assembled.sources(), context.basis(), warnings);
		}

		// 4~5. 문장 생성 + 교차검증 + 재생성 1회.
		//
		// Backend 가 판정한 한계를 마지막에 덧붙인다. AI 의 판단에 맡길 수 없는 사실이고
		// (BR-045 백분위 불가), 상태가 VERIFIED 든 DISCARDED 든 metrics 는 화면에 남으므로
		// 어느 경로로 끝나든 함께 나가야 한다 (Spec 설계 6).
		ChatAnswer answer = narrate(question, assembled, warnings, context, budget)
				.plusLimitations(assembled.limitations());

		// 이어서 물어보기는 서버 템플릿이 먼저다 (Spec 2026-09-26-chat-accuracy-and-tone 4). 가정 계산이면 아래 attach 가 바꾼다.
		answer = answer.withFollowUps(
				FollowUpFilter.withTemplates(results, context.capabilities(), answer.followUpQuestions()));

		// 지표별 출처와 "답변이 실제로 인용한 지표" 를 덧붙인다 (S15P21A308-454).
		// 폐기된 답변에도 metrics 는 남으므로 출처는 그때도 정확해야 한다.
		// 가정 계산의 그래프·버튼은 판정과 무관하게 붙는다 — 값이 전부 Engine 결과다.
		// 상권 순위·추세·2호점 그래프도 같은 이유로 판정과 무관하게 붙는다 (Spec 2026-09-27-chat-agent-and-area-insights).
		return AreaInsightAnswers.attach(whatIf.attach(answer.withEvidence(
				assembled.sourceIdsByMetric(), cited(answer.answer(), assembled.metrics())), results), results);
	}

	/**
	 * 고정한 기준 버전이 실제 데이터의 버전과 같은지 확인한다.
	 *
	 * <p><b>조회 후에 확인하는 이유.</b> {@code FIN-I02} 는 버전을 파라미터로 받지 않고
	 * 최신 확정 Twin 을 스스로 고른 뒤 그 버전 번호를 응답에 담는다. 그래서 조회 전에는
	 * 최신 버전을 알 수 없다 — 이 서비스는 {@code financial} 스키마를 읽을 수 없다
	 * (CLAUDE.md §6, {@code OQ-020}).
	 *
	 * <p>다르면 <b>사용자 화면이 오래된 것이다.</b> 답변만 최신으로 만들면 화면의 숫자와
	 * 답변의 숫자가 달라지고, 사용자는 어느 쪽을 믿어야 할지 모른다 ({@code FR-AI-014}).
	 * 새로고침을 유도하는 편이 낫다.
	 */
	private static void confirmBasis(AiRequestContext context, List<ToolResult> results) {
		for (ToolResult result : results) {
			if (result.toolCode() != ToolCode.STORE_FINANCIAL_READ || !result.usable()) {
				continue;
			}
			Object actual = result.payload().get("twinVersion");
			if (actual instanceof Number version
					&& version.longValue() != context.basis().twinVersion()) {
				throw new BusinessException(ErrorCode.VERSION_CONFLICT);
			}
		}
	}

	/** {@code AI-I01} 로 Tool 을 제안받고 서버 규칙으로 다듬는다. */
	private AnswerPlanner.Plan planTools(
			AiRequestContext context, ChatQuestion question, ResponseBudget budget) {

		if (planner == null) {
			throw new AnswerPlanner.PlanningException("AI Service 가 연동되지 않았다");
		}
		if (!budget.canStart(ResponseBudget.PLANNING)) {
			throw budgetExceeded();
		}

		// 쓸 수 있는 기능의 Tool 만 보여 준다. 비가용 Tool 을 목록에 넣으면 AI 가 그것을
		// 제안하고, 게이트가 막아 조회가 한 번 낭비된다.
		List<ToolCode> available = availableTools(context);
		AnswerPlanner.Plan plan = planner.plan(question, available);

		List<ToolCallRequest> calls = plan.toolCalls().stream()
				// 목록에 없는 Tool 은 버린다. AI 가 제안했다는 사실이 권한이 되지 않는다.
				.filter(call -> available.contains(call.toolCode()))
				.limit(MAX_TOOL_CALLS)
				.toList();

		return new AnswerPlanner.Plan(calls, plan.answerableWithoutTools(), plan.intent());
	}

	/** 이 요청에서 실제로 부를 수 있는 Tool. */
	private static List<ToolCode> availableTools(AiRequestContext context) {
		List<ToolCode> out = new ArrayList<>();
		for (ToolCode code : ToolCode.values()) {
			if (context.capabilities().get(code.capability())
					== com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityStatus.AVAILABLE) {
				out.add(code);
			}
		}
		return List.copyOf(out);
	}

	/**
	 * Tool 을 실행한다.
	 *
	 * <p>남은 시간이 없으면 조회하지 않고 빈 결과를 돌려준다 — 시작해 놓고 중간에
	 * 끊으면 이미 소모한 시간을 되돌릴 수 없다 (Spec 설계 5).
	 */
	private List<ToolResult> execute(
			AiRequestContext context, AnswerPlanner.Plan plan, ResponseBudget budget) {

		if (plan.toolCalls().isEmpty() || !budget.canStart(MIN_TOOLS)) {
			return List.of();
		}
		return toolExecutor.execute(context, plan.toolCalls());
	}

	/**
	 * 문장을 만들고 검증한다. 어긋나면 <b>한 번</b> 더 시도한다.
	 *
	 * <p>재생성 요청에는 어긋난 <b>지표 코드만</b> 실어 보낸다. 값을 보내면 모델이 그
	 * 값을 문장에 그대로 박아 통과시키므로, 검증이 "AI 가 맞는지"가 아니라 "AI 가 지시를
	 * 따랐는지"를 보는 것이 된다 (Spec 설계 6).
	 */
	private ChatAnswer narrate(
			ChatQuestion question,
			ChatMetricAssembler.Assembled assembled,
			List<ToolResult.Warning> warnings,
			AiRequestContext context,
			ResponseBudget budget) {

		if (narrator == null) {
			return ChatAnswer.unavailable(
					assembled.metrics(), assembled.sources(), context.basis(), warnings);
		}

		// 시점도 함께 넘긴다. 검증 대상과 모델이 보는 것이 같아야 한다
		// (S15P21A308-454) — 예전에는 검증만 시점을 알아서, 날짜를 말하면 반드시
		// 폐기됐고 "언제 위험해?" 에 답할 수 없었다.
		ChatSafeContext safe = ChatSafeContext.of(
				question.content(), priorQuestions(question), assembled.metrics(),
				assembled.timepoints(), sourceTypes(assembled.sources()));

		VerificationResult lastVerification = null;

		for (int attempt = 1; attempt <= 2; attempt++) {
			// 시도마다 필요한 여유가 다르다. 재생성은 짧은 상한을 쓰므로 적게 요구한다.
			Duration minimum = attempt == 1 ? MIN_FIRST_NARRATION : MIN_RETRY_NARRATION;
			if (!budget.canStart(minimum)) {
				// 재생성할 시간이 없다. 첫 시도가 있었다면 그 판정을 쓴다 (Spec E11).
				break;
			}

			GeneratedSummary draft;
			try {
				draft = narrator.narrate(safe);
			} catch (AnswerNarrator.NarrationException e) {
				if (budget.exhausted()) {
					throw budgetExceeded();
				}
				log.info("문장 생성 실패. UNAVAILABLE 로 답한다. attempt={} cause={}",
						attempt, e.getClass().getSimpleName());
				return ChatAnswer.unavailable(
						assembled.metrics(), assembled.sources(), context.basis(), warnings);
			}

			if (budget.exhausted()) {
				throw budgetExceeded();
			}
			if (draft == null || draft.isBlank()) {
				// 빈 문장을 통과시키면 빈 답변이 VERIFIED 로 나간다.
				log.info("문장이 비어 있다. UNAVAILABLE 로 답한다. attempt={}", attempt);
				return ChatAnswer.unavailable(
						assembled.metrics(), assembled.sources(), context.basis(), warnings);
			}

			VerificationResult verification =
					verifier.verify(draft, assembled.metrics(), assembled.timepoints());
			lastVerification = verification;

			// 숫자가 맞아도 해서는 안 되는 말이 있다 (FR-AI-009·011·012).
			// 숫자 불일치 여부와 무관하게 안전 위반은 즉시 폐기한다.
			SafetyPolicyGuard.Verdict safety =
					safetyGuard.inspect(draft.allSentences());

			if (!safety.passed()) {
				// 위반 문장 원문은 남기지 않는다. 사유 종류만 남긴다 (NFR-034).
				// 숫자 불일치도 함께 남긴다 — 폐기로 끝나므로 여기가 마지막 기록이다.
				log.warn("답변 안전정책 위반. 폐기한다. attempt={} reasons={} mismatch={} codes={}",
						attempt, safety.reasons(), verification.mismatchCount(),
						verification.mismatchedCodes());
				return ChatAnswer.discardedBySafety(
						assembled.metrics(), assembled.sources(),
						context.basis(), warnings);
			}

			if (verification.passed()) {
				// 후속 질문은 allSentences() 에 없지만 화면에는 표시된다.
				// 위반한 질문만 빼고 답변은 살린다 (Spec 설계 4).
				// 답할 수 없는 질문("공사 기간은?")도 뺀다 (Spec 2026-09-26-chat-demo-polish-2 5).
				return ChatAnswer.verified(
						answerText(draft), assembled.metrics(), assembled.sources(),
						context.basis(), warnings,
						LimitationsFilter.clean(draft.limitations()),
						FollowUpFilter.answerable(safetyGuard.filterFollowUps(draft.followUpQueries()),
								context.capabilities()));
			}

			// 값은 로그에 남기지 않는다. 코드와 개수만 남긴다 (NFR-034).
			log.info("교차검증 불일치. attempt={} checked={} mismatch={} codes={}",
					attempt, verification.checkedFigures(), verification.mismatchCount(),
					verification.mismatchedCodes());

			if (verification.mismatchCount() == 0) {
				// 어긋난 지표가 없다 — 모델이 인용할 수치가 없어 숫자를 쓰지 않았다.
				// 다시 물어도 같은 답이 온다. 재생성 프롬프트는 "다음 지표가 달랐다"
				// 인데 나열할 코드가 없어 빈 지시가 되기도 한다 (S15P21A308-451).
				break;
			}

			safe = safe.retryWith(verification.mismatchedCodes());
		}

		if (lastVerification == null) {
			// 한 번도 시도하지 못했다 — 예산이 없었다.
			return ChatAnswer.unavailable(
					assembled.metrics(), assembled.sources(), context.basis(), warnings);
		}

		// 불일치가 0인데 검증한 숫자도 0이면 틀린 숫자를 말한 것이 아니다 —
		// 인용할 수치가 없어 숫자를 쓰지 않은 것이다 (S15P21A308-451).
		// 폐기는 그대로 하되 안내 문구를 구분한다.
		if (lastVerification.mismatchCount() == 0 && lastVerification.checkedFigures() == 0) {
			return ChatAnswer.discardedWithoutFigures(
					assembled.metrics(), assembled.sources(), context.basis(), warnings);
		}

		return ChatAnswer.discarded(
				assembled.metrics(), assembled.sources(), context.basis(), warnings);
	}


	/**
	 * 앞선 <b>사용자 질문</b>만 추린다 ({@code S15P21A308-454}).
	 *
	 * <p>도우미 답변은 넘기지 않는다 — 이전 턴의 숫자가 재인용되면 이번
	 * {@code metrics} 에 없어 답변 전체가 폐기된다 (Spec 설계 8). 그런데 맥락을
	 * 통째로 막았더니 "그게 몇월인데" 의 '그게' 를 풀 방법이 없었다. 질문에는
	 * 인용할 숫자가 없으므로 질문만 넘기면 폐기 위험 없이 맥락이 산다.
	 */
	private static List<String> priorQuestions(ChatQuestion question) {
		return question.history().stream()
				.filter(turn -> turn.role() == ChatQuestion.Role.USER)
				.map(ChatQuestion.Turn::content)
				.filter(content -> content != null && !content.isBlank())
				.toList();
	}

	/**
	 * 답변 문장이 실제로 인용한 지표 ({@code S15P21A308-454}).
	 *
	 * <p>조회한 것을 전부 화면에 그리면 "이번 달 남는 돈 얼마야" 에 최저 잔액·
	 * 안전마진·기말 잔액까지 카드로 뜬다. 무엇이 답이고 무엇이 곁다리인지 알 수 없다.
	 *
	 * <p><b>추가 LLM 호출이 없다.</b> 교차검증이 이미 문장의 숫자를 뽑으므로 같은
	 * 추출기를 다시 쓴다. 값과 단위가 같으면 인용한 것으로 본다 —
	 * {@code SummaryVerifier} 가 대조하는 방식과 같다.
	 *
	 * <p>같은 값·단위의 지표가 둘이면 둘 다 인용으로 표시된다. 문장만 보고는
	 * 어느 쪽인지 알 수 없으므로 그것이 사실에 가깝다.
	 */
	private Set<String> cited(String answer, List<SummaryMetric> metrics) {
		if (answer == null || answer.isBlank() || metrics.isEmpty()) {
			return Set.of();
		}
		List<ExtractedFigure> figures = figureExtractor.extract(List.of(answer));
		if (figures.isEmpty()) {
			return Set.of();
		}

		Set<String> out = new LinkedHashSet<>();
		for (SummaryMetric metric : metrics) {
			for (ExtractedFigure figure : figures) {
				if (figure.valid() && figure.unit() == metric.unit()
						&& figure.value().compareTo(metric.value()) == 0) {
					out.add(metric.code());
					break;
				}
			}
		}
		return Set.copyOf(out);
	}

	/**
	 * 문장을 한 덩어리로 합친다. 계약의 {@code answer} 는 문자열 하나다.
	 *
	 * <p>첫 문장은 마침표 없이 오는 일이 잦다. 그대로 이으면 "…원이에요 그 금액이면…" 처럼
	 * 두 문장이 붙어 읽힌다. 마지막 조각을 뺀 조각이 문장 부호로 끝나지 않으면 마침표를 붙인다.
	 */
	static String answerText(GeneratedSummary draft) {
		List<String> parts = new ArrayList<>();
		if (draft.headline() != null && !draft.headline().isBlank()) {
			parts.add(draft.headline().trim());
		}
		draft.body().stream()
				.filter(s -> s != null && !s.isBlank())
				.map(String::trim)
				.forEach(parts::add);
		for (int i = 0; i < parts.size() - 1; i++) {
			String part = parts.get(i);
			if (!part.matches(".*[.!?。…:)\\]\"'”’]$")) {
				parts.set(i, part + ".");
			}
		}
		return String.join(" ", parts);
	}

	/** 근거 종류. 중복을 없애고 순서를 유지한다. */
	private static List<String> sourceTypes(List<AnswerSource> sources) {
		Set<String> types = new LinkedHashSet<>();
		for (AnswerSource source : sources) {
			types.add(source.type().name());
		}
		return List.copyOf(types);
	}

	/** 사용자에게 보일 경고만 모은다. */
	private static List<ToolResult.Warning> warnings(List<ToolResult> results) {
		return results.stream()
				.map(ToolResult::warning)
				.filter(java.util.Objects::nonNull)
				.toList();
	}

	/**
	 * 응답 예산 초과.
	 *
	 * <p><b>부분 결과를 억지로 만들지 않는다</b> (계약 §3). 여기까지 왔다면 Nginx 60초
	 * 벽이 가까우므로, 사용자가 {@code 504} 대신 재시도 안내를 받는 것이 낫다.
	 */
	private static BusinessException budgetExceeded() {
		return new BusinessException(ErrorCode.AI_UNAVAILABLE);
	}
}
