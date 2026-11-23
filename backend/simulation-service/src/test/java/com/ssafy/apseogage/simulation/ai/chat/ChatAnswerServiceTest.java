package com.ssafy.apseogage.simulation.ai.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.ai.chat.application.AnswerNarrator;
import com.ssafy.apseogage.simulation.ai.chat.application.AnswerPlanner;
import com.ssafy.apseogage.simulation.ai.chat.application.ChatAnswerService;
import com.ssafy.apseogage.simulation.ai.chat.application.ChatMetricAssembler;
import com.ssafy.apseogage.simulation.ai.chat.application.ResponseBudget;
import com.ssafy.apseogage.simulation.ai.chat.domain.AnswerStatus;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatAnswer;
import com.ssafy.apseogage.simulation.ai.chat.application.ConversationalAnswerComposer;
import com.ssafy.apseogage.simulation.ai.chat.application.ConversationalAnswerGuard;
import com.ssafy.apseogage.simulation.ai.chat.application.ConversationalNarrator;
import com.ssafy.apseogage.simulation.ai.chat.application.CapabilityResolver;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatIntent;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatQuestion;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatSafeContext;
import com.ssafy.apseogage.simulation.ai.summary.application.FigureExtractor;
import com.ssafy.apseogage.simulation.ai.summary.application.SafetyPolicyGuard;
import com.ssafy.apseogage.simulation.ai.summary.application.SummaryVerifier;
import com.ssafy.apseogage.simulation.ai.summary.domain.GeneratedSummary;
import com.ssafy.apseogage.simulation.ai.toolgateway.application.ToolExecutor;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityReason;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityStatus;
import com.ssafy.apseogage.simulation.ai.toolgateway.application.ToolRegistry;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ReadOnlyTool;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolBasis;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCallRequest;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolResult;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mockito;

/**
 * {@code AI-11} 오케스트레이션.
 *
 * <p><b>LLM 없이 전부 검증한다.</b> {@link AnswerPlanner}·{@link AnswerNarrator} 를
 * 인터페이스로 끊어 둔 이유가 이것이다 — 재생성 루프·예산·폐기 판정은 실제 LLM 없이도
 * 검증할 수 있어야 한다.
 *
 * <p>여기서 확인할 것은 <b>안 되어야 할 때 안 되는지</b>다: 근거 없는 숫자가 통과하지
 * 않는지, AI 장애가 오류로 새지 않는지, 재생성이 무한히 돌지 않는지.
 */
class ChatAnswerServiceTest {

	private static final long USER_ID = 10L;
	private static final long BUSINESS_ID = 20L;
	private static final long STORE_ID = 30L;
	private static final long TWIN_VERSION = 18L;

	/** {@code FIN-I02} payload 를 흉내낸 조회 결과. */
	private static Map<String, Object> storePayload() {
		Map<String, Object> monthly = new LinkedHashMap<>();
		monthly.put("month", "2026-08");
		monthly.put("cashIn", 40_000_000L);
		monthly.put("cashOut", 38_760_000L);
		monthly.put("netCashFlow", 1_240_000L);
		monthly.put("sales", 32_400_000L);
		monthly.put("materialCost", 8_262_000L);
		monthly.put("laborCost", 5_400_000L);
		monthly.put("rent", 2_200_000L);
		monthly.put("materialCostRatio", 25.5);

		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("from", "2026-08-01");
		payload.put("to", "2026-08-31");
		payload.put("twinVersion", TWIN_VERSION);
		payload.put("currentCashBalance", 8_700_000L);
		payload.put("monthly", List.of(monthly));
		payload.put("unclassifiedTransactionCount", 3);
		payload.put("unmatchedSettlementCount", 0);
		return payload;
	}

	private static ToolResult storeResult() {
		return ToolResult.succeeded(ToolCode.STORE_FINANCIAL_READ, storePayload(),
				ToolBasis.ofTwin(TWIN_VERSION), 40L);
	}

	private static AiRequestContext context() {
		Map<CapabilityCode, CapabilityStatus> capabilities = new EnumMap<>(CapabilityCode.class);
		capabilities.put(CapabilityCode.STORE_FINANCIAL_READ, CapabilityStatus.AVAILABLE);
		capabilities.put(CapabilityCode.PLAN_RESULT_READ, CapabilityStatus.UNAVAILABLE);
		capabilities.put(CapabilityCode.COMMERCIAL_AREA_READ, CapabilityStatus.UNAVAILABLE);
		return new AiRequestContext(USER_ID, BUSINESS_ID, STORE_ID, null,
				ToolBasis.ofTwin(TWIN_VERSION), false, capabilities);
	}

	private static AiRequestContext contextWithNothingAvailable() {
		Map<CapabilityCode, CapabilityStatus> capabilities = new EnumMap<>(CapabilityCode.class);
		for (CapabilityCode code : CapabilityCode.values()) {
			capabilities.put(code, CapabilityStatus.UNAVAILABLE);
		}
		return new AiRequestContext(USER_ID, BUSINESS_ID, STORE_ID, null,
				ToolBasis.ofTwin(TWIN_VERSION), false, capabilities);
	}

	private static ChatQuestion question() {
		return ChatQuestion.of("8월 순현금흐름 알려줘", null, false, List.of());
	}

	/** 항상 같은 계획을 내는 Planner. */
	private static AnswerPlanner planner(ToolCode... codes) {
		List<ToolCallRequest> calls = new ArrayList<>();
		for (ToolCode code : codes) {
			calls.add(ToolCallRequest.of(code, Map.of("from", "2026-08-01", "to", "2026-08-31")));
		}
		return (q, available) -> new AnswerPlanner.Plan(calls, false, ChatIntent.DATA);
	}

	/** 지정한 문장을 순서대로 내는 Narrator. 호출 횟수를 센다. */
	private static final class ScriptedNarrator implements AnswerNarrator {

		private final List<GeneratedSummary> scripted;
		private final List<ChatSafeContext> received = new ArrayList<>();

		private ScriptedNarrator(GeneratedSummary... scripted) {
			this.scripted = List.of(scripted);
		}

		@Override
		public GeneratedSummary narrate(ChatSafeContext context) {
			received.add(context);
			int index = Math.min(received.size() - 1, scripted.size() - 1);
			return scripted.get(index);
		}

		int calls() {
			return received.size();
		}

		ChatSafeContext lastContext() {
			return received.get(received.size() - 1);
		}
	}

	private static ChatAnswerService service(AnswerPlanner planner, AnswerNarrator narrator,
			ToolExecutor executor) {

		return new ChatAnswerService(
				Optional.ofNullable(planner),
				Optional.ofNullable(narrator),
				executor,
				new ChatMetricAssembler(),
				new SummaryVerifier(new FigureExtractor()),
				new SafetyPolicyGuard(),
				composer(null),
				new FigureExtractor());
	}

	/** Tool 이 등록된 Registry. CapabilityResolver 가 가용 판정에 쓴다. */
	private static ToolRegistry registryWith(ToolCode... codes) {
		List<ReadOnlyTool> tools = java.util.Arrays.stream(codes)
				.map(code -> (ReadOnlyTool) new ReadOnlyTool() {
					@Override
					public ToolCode code() {
						return code;
					}

					@Override
					public Map<String, Object> read(
							AiRequestContext context, Map<String, String> params) {
						return Map.of();
					}
				})
				.toList();
		return new ToolRegistry(tools);
	}

	/**
	 * 대화 답변 조립기 ({@code S15P21A308-453}).
	 *
	 * <p>{@code narrator} 가 {@code null} 이면 템플릿으로 답한다 — LLM 없이도
	 * 인사가 실패하지 않는다는 것이 이 경로의 요구사항이다.
	 */
	private static ConversationalAnswerComposer composer(ConversationalNarrator narrator) {
		return new ConversationalAnswerComposer(
				new CapabilityResolver(registryWith(ToolCode.STORE_FINANCIAL_READ)),
				Optional.ofNullable(narrator),
				new ConversationalAnswerGuard(new FigureExtractor()),
				new SafetyPolicyGuard());
	}

	private static ToolExecutor executorReturning(List<ToolResult> results) {
		ToolExecutor executor = Mockito.mock(ToolExecutor.class);
		Mockito.when(executor.execute(Mockito.any(), Mockito.anyList())).thenReturn(results);
		return executor;
	}

	@Nested
	@DisplayName("정상 흐름")
	class Success {

		@Test
		@DisplayName("확정 수치를 그대로 인용한 문장은 통과한다")
		void verified() {
			ScriptedNarrator narrator = new ScriptedNarrator(new GeneratedSummary(
					"8월 순현금흐름은 1,240,000원입니다.", List.of(), List.of()));

			ChatAnswer answer = service(planner(ToolCode.STORE_FINANCIAL_READ), narrator,
					executorReturning(List.of(storeResult())))
					.answer(context(), question(), ResponseBudget.start());

			assertThat(answer.status()).isEqualTo(AnswerStatus.VERIFIED);
			assertThat(answer.answer()).contains("1,240,000원");
			assertThat(answer.metrics()).isNotEmpty();
			assertThat(answer.notice()).isNull();
			assertThat(narrator.calls()).isEqualTo(1);
		}

		@Test
		@DisplayName("숫자가 맞아도 금융상품을 권유하면 폐기한다 (FR-AI-011)")
		void safetyDiscarded() {
			ScriptedNarrator narrator = new ScriptedNarrator(new GeneratedSummary(
					"8월 순현금흐름은 1,240,000원입니다.",
					List.of("사업자대출을 알아보세요."), List.of()));

			ChatAnswer answer = service(planner(ToolCode.STORE_FINANCIAL_READ), narrator,
					executorReturning(List.of(storeResult())))
					.answer(context(), question(), ResponseBudget.start());

			assertThat(answer.status()).isEqualTo(AnswerStatus.DISCARDED);
			assertThat(answer.answer()).isNull();
			// 수치는 남는다 (FR-AI-013).
			assertThat(answer.metrics()).isNotEmpty();
			assertThat(answer.notice()).contains("안내 기준");
			// 재생성하지 않는다 — 같은 성향이 재현된다.
			assertThat(narrator.calls()).isEqualTo(1);
		}

		@Test
		@DisplayName("인용한 수치가 하나도 없으면 사유를 구분해 안내한다 (S15P21A308-451)")
		void discardedWithoutFiguresHasItsOwnNotice() {
			// 질문한 기간의 자료가 없을 때 모델은 숫자 없이 "자료가 없습니다" 라고 쓴다.
			// 규칙상 그 문장은 통과할 수 없지만, 틀린 숫자를 말한 것은 아니다.
			// "계산 결과와 일치하지 않습니다" 로 안내하면 자기 데이터가 틀렸다고 읽는다.
			ScriptedNarrator narrator = new ScriptedNarrator(new GeneratedSummary(
					"물어보신 기간의 매출 자료가 없습니다.", List.of(), List.of()));

			ChatAnswer answer = service(planner(ToolCode.STORE_FINANCIAL_READ), narrator,
					executorReturning(List.of(storeResult())))
					.answer(context(), question(), ResponseBudget.start());

			assertThat(answer.status()).isEqualTo(AnswerStatus.DISCARDED);
			assertThat(answer.answer()).isNull();
			assertThat(answer.metrics()).isNotEmpty();
			assertThat(answer.notice()).contains("해당하는 수치가 없어");
			assertThat(answer.notice()).doesNotContain("일치하지 않아");
			// 재생성하지 않는다 — 어긋난 지표가 없어 다시 물어도 같은 답이 온다.
			assertThat(narrator.calls()).isEqualTo(1);
		}

		@Test
		@DisplayName("위반한 후속 질문만 빼고 답변은 살린다")
		void onlyViolatingFollowUpDropped() {
			ScriptedNarrator narrator = new ScriptedNarrator(new GeneratedSummary(
					"8월 순현금흐름은 1,240,000원입니다.", List.of(), List.of(),
					List.of("재료비 항목을 볼까요?", "대출을 알아볼까요?")));

			ChatAnswer answer = service(planner(ToolCode.STORE_FINANCIAL_READ), narrator,
					executorReturning(List.of(storeResult())))
					.answer(context(), question(), ResponseBudget.start());

			// 후속 질문은 답변의 논리에 참여하지 않는다. 전부 버리지 않는다.
			assertThat(answer.status()).isEqualTo(AnswerStatus.VERIFIED);
			assertThat(answer.followUpQuestions()).containsExactly("재료비 항목을 볼까요?");
		}

		@Test
		@DisplayName("답할 수 없는 후속 질문은 뺀다 — 공사 기간·방법, 쓸 수 없는 상권 (Spec 2026-09-26-chat-demo-polish-2 5)")
		void unanswerableFollowUpDropped() {
			ScriptedNarrator narrator = new ScriptedNarrator(new GeneratedSummary(
					"8월 순현금흐름은 1,240,000원입니다.", List.of(), List.of(),
					List.of("공사 기간은 얼마나 걸릴까요?", "인건비를 줄이는 방법을 볼까요?",
							"우리 동네 평균이랑 비교하면 어때?", "이번 달 매출은 얼마야?")));

			ChatAnswer answer = service(planner(ToolCode.STORE_FINANCIAL_READ), narrator,
					executorReturning(List.of(storeResult())))
					.answer(context(), question(), ResponseBudget.start());

			assertThat(answer.status()).isEqualTo(AnswerStatus.VERIFIED);
			assertThat(answer.followUpQuestions()).containsExactly("이번 달 매출은 얼마야?");
		}

		@Test
		@DisplayName("가게 현황 답변 뒤에는 서버 템플릿이 먼저 온다 (Spec 2026-09-26-chat-accuracy-and-tone 4)")
		void storeAnswerGetsTemplatesFirst() {
			ScriptedNarrator narrator = new ScriptedNarrator(new GeneratedSummary(
					"8월 순현금흐름은 1,240,000원이에요.", List.of(), List.of(),
					List.of("가게 매출은 어때요?")));
			AiRequestContext base = context();
			Map<CapabilityCode, CapabilityStatus> capabilities = new EnumMap<>(base.capabilities());
			capabilities.put(CapabilityCode.WHAT_IF_SIMULATION, CapabilityStatus.AVAILABLE);
			AiRequestContext withWhatIf = new AiRequestContext(USER_ID, BUSINESS_ID, STORE_ID, null,
					ToolBasis.ofTwin(TWIN_VERSION), false, capabilities);

			ChatAnswer answer = service(planner(ToolCode.STORE_FINANCIAL_READ), narrator,
					executorReturning(List.of(storeResult())))
					.answer(withWhatIf, question(), ResponseBudget.start());

			assertThat(answer.status()).isEqualTo(AnswerStatus.VERIFIED);
			assertThat(answer.followUpQuestions()).containsExactly(
					"12월부터 월 120만원으로 알바 한 명 뽑으면?", "매달 얼마까지 더 써도 괜찮아?", "가게 매출은 어때요?");
		}

		@Test
		@DisplayName("출처가 함께 온다")
		void carriesSources() {
			ChatAnswer answer = service(planner(ToolCode.STORE_FINANCIAL_READ),
					new ScriptedNarrator(new GeneratedSummary(
							"8월 매출은 32,400,000원입니다.", List.of(), List.of())),
					executorReturning(List.of(storeResult())))
					.answer(context(), question(), ResponseBudget.start());

			assertThat(answer.sources()).hasSize(1);
			assertThat(answer.sources().get(0).version()).isEqualTo(TWIN_VERSION);
		}

		@Test
		@DisplayName("맥락을 문장 생성에 넘기지 않는다 (Spec 설계 8)")
		void historyNeverReachesNarrator() {
			ScriptedNarrator narrator = new ScriptedNarrator(new GeneratedSummary(
					"8월 매출은 32,400,000원입니다.", List.of(), List.of()));

			ChatQuestion withHistory = ChatQuestion.of("그럼 재료비는?", null, false,
					List.of(new ChatQuestion.Turn(ChatQuestion.Role.ASSISTANT,
							"9월 매출은 99,999,999원입니다.")));

			service(planner(ToolCode.STORE_FINANCIAL_READ), narrator,
					executorReturning(List.of(storeResult())))
					.answer(context(), withHistory, ResponseBudget.start());

			// ChatSafeContext 에 맥락을 담을 필드가 없다는 것을 실제로 확인한다 —
			// 이전 턴의 숫자가 재인용되면 답변 전체가 폐기된다.
			assertThat(narrator.lastContext().question()).doesNotContain("99,999,999");
		}
	}

	@Nested
	@DisplayName("근거 없는 숫자는 통과하지 못한다 (FR-AI-010)")
	class Verification {

		@Test
		@DisplayName("확정 수치에 없는 금액을 말하면 재생성하고, 또 틀리면 폐기한다")
		void discardsHallucination() {
			ScriptedNarrator narrator = new ScriptedNarrator(new GeneratedSummary(
					"8월 순현금흐름은 9,999,999원입니다.", List.of(), List.of()));

			ChatAnswer answer = service(planner(ToolCode.STORE_FINANCIAL_READ), narrator,
					executorReturning(List.of(storeResult())))
					.answer(context(), question(), ResponseBudget.start());

			assertThat(answer.status()).isEqualTo(AnswerStatus.DISCARDED);
			assertThat(answer.answer()).isNull();
			// 수치는 남는다. 조회는 성공했으므로 버릴 이유가 없다.
			assertThat(answer.metrics()).isNotEmpty();
			assertThat(answer.notice()).isNotEmpty();
		}

		@Test
		@DisplayName("값이 같은 다른 표기는 통과한다 — 표기는 정규화하고 값만 본다")
		void normalizesNotation() {
			// 124만원 == 1,240,000 이다. 표기가 달라도 값이 같으면 근거가 있다.
			ChatAnswer answer = service(planner(ToolCode.STORE_FINANCIAL_READ),
					new ScriptedNarrator(new GeneratedSummary(
							"8월 순현금흐름은 124만원입니다.", List.of(), List.of())),
					executorReturning(List.of(storeResult())))
					.answer(context(), question(), ResponseBudget.start());

			assertThat(answer.status()).isEqualTo(AnswerStatus.VERIFIED);
		}

		@Test
		@DisplayName("어림해서 값이 달라지면 폐기한다 — 1원 차이도 관용하지 않는다")
		void discardsRounded() {
			// 실제 값은 1,240,000 인데 120만원(1,200,000)으로 말했다.
			// 관용 범위를 두면 그 범위 안의 환각이 통과한다.
			ChatAnswer answer = service(planner(ToolCode.STORE_FINANCIAL_READ),
					new ScriptedNarrator(new GeneratedSummary(
							"8월 순현금흐름은 약 120만원입니다.", List.of(), List.of())),
					executorReturning(List.of(storeResult())))
					.answer(context(), question(), ResponseBudget.start());

			assertThat(answer.status()).isEqualTo(AnswerStatus.DISCARDED);
		}

		@Test
		@DisplayName("숫자가 하나도 없는 문장은 폐기한다")
		void discardsFigureless() {
			ChatAnswer answer = service(planner(ToolCode.STORE_FINANCIAL_READ),
					new ScriptedNarrator(new GeneratedSummary(
							"전반적으로 괜찮은 편입니다.", List.of(), List.of())),
					executorReturning(List.of(storeResult())))
					.answer(context(), question(), ResponseBudget.start());

			assertThat(answer.status()).isEqualTo(AnswerStatus.DISCARDED);
		}
	}

	@Nested
	@DisplayName("재생성은 한 번이다 (Spec 설계 6)")
	class Regeneration {

		@Test
		@DisplayName("첫 시도가 틀리고 두 번째가 맞으면 통과한다")
		void secondAttemptPasses() {
			ScriptedNarrator narrator = new ScriptedNarrator(
					new GeneratedSummary("8월 순현금흐름은 9,999,999원입니다.", List.of(), List.of()),
					new GeneratedSummary("8월 순현금흐름은 1,240,000원입니다.", List.of(), List.of()));

			ChatAnswer answer = service(planner(ToolCode.STORE_FINANCIAL_READ), narrator,
					executorReturning(List.of(storeResult())))
					.answer(context(), question(), ResponseBudget.start());

			assertThat(answer.status()).isEqualTo(AnswerStatus.VERIFIED);
			assertThat(narrator.calls()).isEqualTo(2);
		}

		@Test
		@DisplayName("두 번을 넘기지 않는다 — 예산이 있어도 무한히 돌지 않는다")
		void neverMoreThanTwice() {
			ScriptedNarrator narrator = new ScriptedNarrator(new GeneratedSummary(
					"8월 순현금흐름은 9,999,999원입니다.", List.of(), List.of()));

			service(planner(ToolCode.STORE_FINANCIAL_READ), narrator,
					executorReturning(List.of(storeResult())))
					.answer(context(), question(), ResponseBudget.start());

			assertThat(narrator.calls()).isEqualTo(2);
		}

		@Test
		@DisplayName("숫자 불일치와 안전 위반이 겹치면 재생성하지 않고 폐기한다")
		void simultaneousMismatchAndSafetyIsNotRetried() {
			// 숫자 불일치는 재생성 대상이고 안전 위반은 폐기 대상이다. 순서를 숫자 먼저로
			// 두면 안전 위반 문장을 한 번 더 만들게 된다 — 폐기가 우선이다.
			ScriptedNarrator narrator = new ScriptedNarrator(new GeneratedSummary(
					"매출은 999,999,999원입니다. 사업자대출을 알아보세요.", List.of(), List.of()));

			ChatAnswer answer = service(planner(ToolCode.STORE_FINANCIAL_READ), narrator,
					executorReturning(List.of(storeResult())))
					.answer(context(), question(), ResponseBudget.start());

			assertThat(answer.status()).isEqualTo(AnswerStatus.DISCARDED);
			assertThat(narrator.calls()).as("재생성하지 않는다").isEqualTo(1);
			assertThat(answer.notice()).contains("안내 기준");
		}

		@Test
		@DisplayName("재생성 요청에 값이 아니라 지표 코드만 실린다")
		void retryCarriesCodesNotValues() {
			ScriptedNarrator narrator = new ScriptedNarrator(new GeneratedSummary(
					"8월 순현금흐름은 9,999,999원입니다.", List.of(), List.of()));

			service(planner(ToolCode.STORE_FINANCIAL_READ), narrator,
					executorReturning(List.of(storeResult())))
					.answer(context(), question(), ResponseBudget.start());

			ChatSafeContext retry = narrator.lastContext();

			assertThat(retry.isRetry()).isTrue();
			assertThat(retry.mismatched()).isNotEmpty();
			// 값을 주면 모델이 그것을 그대로 박아 통과시킨다 — 검증이 무의미해진다.
			assertThat(retry.mismatched().toString()).doesNotContain("1240000", "1,240,000");
		}
	}

	@Nested
	@DisplayName("AI 장애는 오류가 아니다 (OQ-016 · FR-AI-013)")
	class AiFailure {

		@Test
		@DisplayName("문장 생성 실패는 UNAVAILABLE + 수치다")
		void narrationFailure() {
			AnswerNarrator failing = context -> {
				throw new AnswerNarrator.NarrationException("LLM 장애");
			};

			ChatAnswer answer = service(planner(ToolCode.STORE_FINANCIAL_READ), failing,
					executorReturning(List.of(storeResult())))
					.answer(context(), question(), ResponseBudget.start());

			assertThat(answer.status()).isEqualTo(AnswerStatus.UNAVAILABLE);
			assertThat(answer.metrics()).isNotEmpty();
		}

		@Test
		@DisplayName("빈 문장을 정상으로 취급하지 않는다")
		void blankNarration() {
			ChatAnswer answer = service(planner(ToolCode.STORE_FINANCIAL_READ),
					new ScriptedNarrator(new GeneratedSummary("", List.of(), List.of())),
					executorReturning(List.of(storeResult())))
					.answer(context(), question(), ResponseBudget.start());

			assertThat(answer.status()).isEqualTo(AnswerStatus.UNAVAILABLE);
			assertThat(answer.metrics()).isNotEmpty();
		}

		@Test
		@DisplayName("Tool 계획 실패는 UNAVAILABLE 이고 수치가 없다 — 조회 대상을 모른다")
		void planningFailure() {
			AnswerPlanner failing = (q, available) -> {
				throw new AnswerPlanner.PlanningException("LLM 장애");
			};

			ChatAnswer answer = service(failing,
					new ScriptedNarrator(new GeneratedSummary("x", List.of(), List.of())),
					executorReturning(List.of(storeResult())))
					.answer(context(), question(), ResponseBudget.start());

			assertThat(answer.status()).isEqualTo(AnswerStatus.UNAVAILABLE);
			assertThat(answer.metrics()).isEmpty();
		}

		@Test
		@DisplayName("AI Service 미연동이면 UNAVAILABLE 로 답한다 — 기동은 막지 않는다")
		void unwired() {
			ChatAnswer answer = service(null, null, executorReturning(List.of(storeResult())))
					.answer(context(), question(), ResponseBudget.start());

			assertThat(answer.status()).isEqualTo(AnswerStatus.UNAVAILABLE);
		}
	}

	@Nested
	@DisplayName("일부 근거만 있어도 답한다 (FR-AI-017, FR-AI-018)")
	class PartialEvidence {

		@Test
		@DisplayName("실패한 Tool 의 경고를 남기고 성공한 근거로 답한다")
		void answersWithWarnings() {
			List<ToolResult> results = List.of(
					storeResult(),
					ToolResult.unavailable(ToolCode.COMMERCIAL_AREA_READ,
							CapabilityReason.CAPABILITY_NOT_INTEGRATED, ToolBasis.ofTwin(TWIN_VERSION)));

			ChatAnswer answer = service(
					planner(ToolCode.STORE_FINANCIAL_READ, ToolCode.COMMERCIAL_AREA_READ),
					new ScriptedNarrator(new GeneratedSummary(
							"8월 매출은 32,400,000원입니다.", List.of(), List.of())),
					executorReturning(results))
					.answer(context(), question(), ResponseBudget.start());

			assertThat(answer.status()).isEqualTo(AnswerStatus.VERIFIED);
			assertThat(answer.warnings()).hasSize(1);
			assertThat(answer.warnings().get(0).code())
					.isEqualTo(CapabilityReason.CAPABILITY_NOT_INTEGRATED);
		}

		@Test
		@DisplayName("조회 결과가 하나도 없으면 문장을 만들지 않는다")
		void noEvidenceNoSentence() {
			ChatAnswer answer = service(planner(ToolCode.STORE_FINANCIAL_READ),
					new ScriptedNarrator(new GeneratedSummary(
							"8월 매출은 32,400,000원입니다.", List.of(), List.of())),
					executorReturning(List.of(ToolResult.unavailable(
							ToolCode.STORE_FINANCIAL_READ, CapabilityReason.NO_DATA_AVAILABLE,
							ToolBasis.ofTwin(TWIN_VERSION)))))
					.answer(context(), question(), ResponseBudget.start());

			assertThat(answer.status()).isEqualTo(AnswerStatus.UNAVAILABLE);
			assertThat(answer.metrics()).isEmpty();
		}

		@Test
		@DisplayName("쓸 수 있는 기능이 하나도 없으면 422 다")
		void nothingAvailable() {
			assertThatThrownBy(() -> service(planner(ToolCode.STORE_FINANCIAL_READ),
					new ScriptedNarrator(new GeneratedSummary("x", List.of(), List.of())),
					executorReturning(List.of()))
					.answer(contextWithNothingAvailable(), question(), ResponseBudget.start()))
					.isInstanceOf(BusinessException.class)
					.extracting(e -> ((BusinessException) e).errorCode())
					.isEqualTo(ErrorCode.AI_CAPABILITY_UNAVAILABLE);
		}
	}

	@Nested
	@DisplayName("범위를 벗어난 질문")
	class OutOfScope {

		@Test
		@DisplayName("422 QUESTION_OUT_OF_SCOPE 다 — 답변을 만들어 주지 않는다")
		void rejected() {
			AnswerPlanner outOfScope = (q, available) ->
					new AnswerPlanner.Plan(List.of(), false, ChatIntent.OUT_OF_SCOPE);

			assertThatThrownBy(() -> service(outOfScope,
					new ScriptedNarrator(new GeneratedSummary("x", List.of(), List.of())),
					executorReturning(List.of()))
					.answer(context(), question(), ResponseBudget.start()))
					.isInstanceOf(BusinessException.class)
					.extracting(e -> ((BusinessException) e).errorCode())
					.isEqualTo(ErrorCode.QUESTION_OUT_OF_SCOPE);
		}
	}

	@Nested
	@DisplayName("재생성 예산 (S15P21A308-298)")
	class RetryBudget {

		/** 호출될 때마다 시계를 정해진 만큼 밀어 LLM 지연을 흉내내는 Narrator. */
		private final class DelayingNarrator implements AnswerNarrator {

			private final AtomicLong nanos;
			private final long delayNanos;
			private final List<GeneratedSummary> scripted;
			private int calls;

			private DelayingNarrator(AtomicLong nanos, long delaySeconds,
					GeneratedSummary... scripted) {
				this.nanos = nanos;
				this.delayNanos = delaySeconds * 1_000_000_000L;
				this.scripted = List.of(scripted);
			}

			@Override
			public GeneratedSummary narrate(ChatSafeContext context) {
				nanos.addAndGet(delayNanos);
				return scripted.get(Math.min(calls++, scripted.size() - 1));
			}

			int calls() {
				return calls;
			}
		}

		private ChatAnswer answerWithClock(AtomicLong nanos, DelayingNarrator narrator) {
			return service(planner(ToolCode.STORE_FINANCIAL_READ), narrator,
					executorReturning(List.of(storeResult())))
					.answer(context(), question(), ResponseBudget.start(nanos::get));
		}

		@Test
		@DisplayName("1차가 18초 걸려도 재생성이 시작된다 — 남은 22초는 짧은 상한에 충분하다")
		void retryStartsAfterSlowFirstAttempt() {
			AtomicLong nanos = new AtomicLong();
			DelayingNarrator narrator = new DelayingNarrator(nanos, 18,
					new GeneratedSummary("순현금흐름은 9,999,999원입니다.", List.of(), List.of()),
					new GeneratedSummary("8월 순현금흐름은 1,240,000원입니다.", List.of(), List.of()));

			ChatAnswer answer = answerWithClock(nanos, narrator);

			// 예전에는 매 시도마다 24초를 요구해 여기서 재생성이 시작되지 않았다.
			assertThat(narrator.calls()).as("재생성이 시작돼야 한다").isEqualTo(2);
			assertThat(answer.status()).isEqualTo(AnswerStatus.VERIFIED);
		}

		@Test
		@DisplayName("1차가 30초를 먹으면 재생성하지 않고 폐기한다 — 남은 10초로는 못 한다")
		void retrySkippedWhenBudgetGone() {
			AtomicLong nanos = new AtomicLong();
			DelayingNarrator narrator = new DelayingNarrator(nanos, 30,
					new GeneratedSummary("순현금흐름은 9,999,999원입니다.", List.of(), List.of()));

			ChatAnswer answer = answerWithClock(nanos, narrator);

			assertThat(narrator.calls()).as("재생성하지 않는다").isEqualTo(1);
			assertThat(answer.status()).isEqualTo(AnswerStatus.DISCARDED);
			// 수치는 남는다 (FR-AI-013).
			assertThat(answer.metrics()).isNotEmpty();
		}
	}

	@Nested
	@DisplayName("기준 버전 확인 (FR-AI-014)")
	class Basis {

		@Test
		@DisplayName("조회된 Twin 버전이 화면의 것과 다르면 409 다")
		void staleScreen() {
			Map<String, Object> payload = new LinkedHashMap<>(storePayload());
			payload.put("twinVersion", TWIN_VERSION + 4);

			List<ToolResult> results = List.of(ToolResult.succeeded(
					ToolCode.STORE_FINANCIAL_READ, payload, ToolBasis.ofTwin(TWIN_VERSION), 10L));

			assertThatThrownBy(() -> service(planner(ToolCode.STORE_FINANCIAL_READ),
					new ScriptedNarrator(new GeneratedSummary("x", List.of(), List.of())),
					executorReturning(results))
					.answer(context(), question(), ResponseBudget.start()))
					.isInstanceOf(BusinessException.class)
					.extracting(e -> ((BusinessException) e).errorCode())
					.isEqualTo(ErrorCode.VERSION_CONFLICT);
		}

		@Test
		@DisplayName("같으면 통과한다")
		void freshScreen() {
			ChatAnswer answer = service(planner(ToolCode.STORE_FINANCIAL_READ),
					new ScriptedNarrator(new GeneratedSummary(
							"8월 매출은 32,400,000원입니다.", List.of(), List.of())),
					executorReturning(List.of(storeResult())))
					.answer(context(), question(), ResponseBudget.start());

			assertThat(answer.status()).isEqualTo(AnswerStatus.VERIFIED);
		}
	}

	@Nested
	@DisplayName("응답 예산 (계약 §3)")
	class Budget {

		/**
		 * 재생성 게이트의 경계 (`S15P21A308-298`).
		 *
		 * <p>이 테스트는 전에 "1차가 18초 걸리면 재생성하지 않는다"를 고정했다. 그것은
		 * 매 시도마다 24초를 요구한 결과였고, 계약이 "생성(재생성 포함) 25초"라고
		 * 정한 것과 어긋났다 — 24초를 두 번 요구하면 48초가 필요해 재생성이 사실상
		 * 도달 불가능했다.
		 *
		 * <p>이제 재생성은 <b>짧은 상한(연결 2 + 읽기 10 + 검증 2 = 14초)</b> 기준으로
		 * 판정한다. 보호하던 성질("예산이 없으면 시작하지 않는다")은 경계에서 더
		 * 날카롭게 확인한다.
		 */
		@ParameterizedTest(name = "{0}초 경과 → 시도 {1}회")
		@CsvSource({"26, 2", "27, 1"})
		@DisplayName("재생성은 남은 예산이 14초 이상일 때만 시작한다")
		void retryGateFollowsRetryTimeout(long elapsedSeconds, int expectedCalls) {
			AtomicLong now = new AtomicLong();
			java.util.concurrent.atomic.AtomicInteger calls =
					new java.util.concurrent.atomic.AtomicInteger();
			AnswerNarrator narrator = safe -> {
				calls.incrementAndGet();
				now.set(java.time.Duration.ofSeconds(elapsedSeconds).toNanos());
				return new GeneratedSummary("매출은 999,999,999원입니다.", List.of(), List.of());
			};

			ChatAnswer answer = service(planner(ToolCode.STORE_FINANCIAL_READ), narrator,
					executorReturning(List.of(storeResult())))
					.answer(context(), question(), ResponseBudget.start(now::get));

			assertThat(calls.get()).isEqualTo(expectedCalls);
			// 어느 쪽이든 폐기이고 수치는 남는다 (FR-AI-013).
			assertThat(answer.status()).isEqualTo(AnswerStatus.DISCARDED);
			assertThat(answer.metrics()).isNotEmpty();
		}

		@Test
		void rejectsNarrationReturnedAfterDeadline() {
			AtomicLong now = new AtomicLong();
			AnswerNarrator narrator = safe -> {
				now.set(java.time.Duration.ofSeconds(41).toNanos());
				return new GeneratedSummary("8월 매출은 32,400,000원입니다.", List.of(), List.of());
			};
			assertThatThrownBy(() -> service(planner(ToolCode.STORE_FINANCIAL_READ), narrator,
					executorReturning(List.of(storeResult())))
					.answer(context(), question(), ResponseBudget.start(now::get)))
					.isInstanceOf(BusinessException.class)
					.extracting(e -> ((BusinessException) e).errorCode())
					.isEqualTo(ErrorCode.AI_UNAVAILABLE);
		}

		/** 호출될 때마다 지정한 만큼 시간이 흐르는 시계. */
		private static java.util.function.LongSupplier advancing(long stepNanos) {
			AtomicLong now = new AtomicLong(0L);
			return () -> now.getAndAdd(stepNanos);
		}

		@Test
		@DisplayName("계획 단계 전에 예산이 없으면 503 이다")
		void exceededBeforePlanning() {
			// 한 번 읽을 때마다 30초가 흐른다 — 시작 직후 이미 예산을 넘긴다.
			ResponseBudget budget = ResponseBudget.start(
					advancing(java.time.Duration.ofSeconds(30).toNanos()));

			assertThatThrownBy(() -> service(planner(ToolCode.STORE_FINANCIAL_READ),
					new ScriptedNarrator(new GeneratedSummary("x", List.of(), List.of())),
					executorReturning(List.of(storeResult())))
					.answer(context(), question(), budget))
					.isInstanceOf(BusinessException.class)
					.extracting(e -> ((BusinessException) e).errorCode())
					.isEqualTo(ErrorCode.AI_UNAVAILABLE);
		}

		@Test
		@DisplayName("문장 생성할 시간이 없으면 폐기가 아니라 UNAVAILABLE 이다")
		void noTimeToNarrate() {
			// 계획·조회까지는 되고 문장 생성 직전에 예산이 거의 없는 상황을 만든다.
			AtomicLong now = new AtomicLong(0L);
			ResponseBudget budget = ResponseBudget.start(now::get);

			ScriptedNarrator narrator = new ScriptedNarrator(new GeneratedSummary(
					"8월 매출은 32,400,000원입니다.", List.of(), List.of()));

			ToolExecutor executor = Mockito.mock(ToolExecutor.class);
			Mockito.when(executor.execute(Mockito.any(), Mockito.anyList()))
					.thenAnswer(invocation -> {
						// 조회가 37초를 썼다. 남은 3초로는 문장 생성을 시작하지 않는다.
						now.set(java.time.Duration.ofSeconds(37).toNanos());
						return List.of(storeResult());
					});

			ChatAnswer answer = service(planner(ToolCode.STORE_FINANCIAL_READ), narrator, executor)
					.answer(context(), question(), budget);

			assertThat(answer.status()).isEqualTo(AnswerStatus.UNAVAILABLE);
			assertThat(answer.metrics()).isNotEmpty();
			assertThat(narrator.calls()).isZero();
		}
	}
}
