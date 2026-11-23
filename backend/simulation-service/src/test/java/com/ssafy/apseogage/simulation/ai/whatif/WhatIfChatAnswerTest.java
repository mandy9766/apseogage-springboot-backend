package com.ssafy.apseogage.simulation.ai.whatif;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.ssafy.apseogage.simulation.ai.chat.application.AnswerNarrator;
import com.ssafy.apseogage.simulation.ai.chat.application.AnswerPlanner;
import com.ssafy.apseogage.simulation.ai.chat.application.CapabilityResolver;
import com.ssafy.apseogage.simulation.ai.chat.application.ChatAnswerService;
import com.ssafy.apseogage.simulation.ai.chat.application.ChatMetricAssembler;
import com.ssafy.apseogage.simulation.ai.chat.application.ConversationalAnswerComposer;
import com.ssafy.apseogage.simulation.ai.chat.application.ConversationalAnswerGuard;
import com.ssafy.apseogage.simulation.ai.chat.application.ResponseBudget;
import com.ssafy.apseogage.simulation.ai.chat.domain.AnswerStatus;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatAnswer;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatIntent;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatQuestion;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatSafeContext;
import com.ssafy.apseogage.simulation.ai.chat.presentation.ChatAnswerResponse;
import com.ssafy.apseogage.simulation.ai.summary.application.FigureExtractor;
import com.ssafy.apseogage.simulation.ai.summary.application.SafetyPolicyGuard;
import com.ssafy.apseogage.simulation.ai.summary.application.SummaryVerifier;
import com.ssafy.apseogage.simulation.ai.summary.domain.GeneratedSummary;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryTimepoint;
import com.ssafy.apseogage.simulation.ai.toolgateway.application.BasisGuard;
import com.ssafy.apseogage.simulation.ai.toolgateway.application.CapabilityGate;
import com.ssafy.apseogage.simulation.ai.toolgateway.application.OwnershipGuard;
import com.ssafy.apseogage.simulation.ai.toolgateway.application.ToolAuditLogger;
import com.ssafy.apseogage.simulation.ai.toolgateway.application.ToolCallValidator;
import com.ssafy.apseogage.simulation.ai.toolgateway.application.ToolExecutionPolicy;
import com.ssafy.apseogage.simulation.ai.toolgateway.application.ToolExecutor;
import com.ssafy.apseogage.simulation.ai.toolgateway.application.ToolRegistry;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityStatus;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolBasis;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCallRequest;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.ai.whatif.domain.AnswerAction;
import com.ssafy.apseogage.simulation.ai.whatif.infrastructure.WhatIfSimulateTool;
import com.ssafy.apseogage.simulation.baseline.application.BaselineCalculationService;
import com.ssafy.apseogage.simulation.card.application.CardStorageService;
import com.ssafy.apseogage.simulation.card.application.EphemeralPlanPreview;
import com.ssafy.apseogage.simulation.card.infrastructure.StaticCardPresetCatalog;
import com.ssafy.apseogage.simulation.run.support.StubTwinSnapshotPort;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 챗봇의 "말로 하는 시뮬레이션" 전 과정 (Spec 2026-09-26-ai-chat-demo-upgrade §E).
 *
 * <p>LLM 두 단계(플래너·문장)만 스크립트로 바꾸고 나머지는 진짜다 — Tool Gateway, 가드, Engine 계산,
 * 교차검증. Twin 은 결정론 고정값({@link StubTwinSnapshotPort}, 기준 12개월 2026-03 ~ 2027-02).
 */
class WhatIfChatAnswerTest {

	private static final long TWIN_VERSION = 18L;
	private static final CardStorageService.Scope SCOPE = new CardStorageService.Scope(10L, 20L, 30L);

	private final StubTwinSnapshotPort twins = new StubTwinSnapshotPort();
	private final BaselineCalculationService baselines = mock(BaselineCalculationService.class);
	private EphemeralPlanPreview engine;
	private ToolExecutor executor;

	@BeforeEach
	void setUp() {
		twins.reset();
		twins.completeBaseline();
		Map<String, Object> baseline = new HashMap<>();
		baseline.put("minimumReserveAmount", 500_000L);
		when(baselines.result(20L, 30L, TWIN_VERSION)).thenReturn(baseline);
		engine = new EphemeralPlanPreview(new StaticCardPresetCatalog(), twins, baselines);
		executor = new ToolExecutor(new OwnershipGuard(), new ToolCallValidator(), new BasisGuard(),
				new CapabilityGate(), new ToolRegistry(List.of(new WhatIfSimulateTool(engine))),
				new ToolAuditLogger(), ToolExecutionPolicy.defaults());
	}

	@AfterEach
	void tearDown() {
		executor.shutdown();
	}

	private static AiRequestContext context() {
		Map<CapabilityCode, CapabilityStatus> capabilities = new EnumMap<>(CapabilityCode.class);
		capabilities.put(CapabilityCode.WHAT_IF_SIMULATION, CapabilityStatus.AVAILABLE);
		return new AiRequestContext(10L, 20L, 30L, null, ToolBasis.ofTwin(TWIN_VERSION), false, capabilities);
	}

	/** 플래너가 AI-I01 로 돌려줄 법한 초안을 그대로 낸다. 제안받은 Tool 목록도 기록한다. */
	private static final class ScriptedPlanner implements AnswerPlanner {
		private final Map<String, String> params;
		private List<ToolCode> offered = List.of();

		ScriptedPlanner(String... pairs) {
			Map<String, String> p = new LinkedHashMap<>();
			for (int i = 0; i < pairs.length; i += 2) p.put(pairs[i], pairs[i + 1]);
			this.params = p;
		}

		@Override
		public Plan plan(ChatQuestion question, List<ToolCode> availableTools) {
			offered = availableTools;
			return new Plan(List.of(ToolCallRequest.of(ToolCode.WHAT_IF_SIMULATE, params)), false, ChatIntent.DATA);
		}
	}

	/** 받은 지표로 문장을 쓴다 — 모델이 목록 값을 정확히 인용한 경우를 흉내낸다. */
	private static final class QuotingNarrator implements AnswerNarrator {
		private final List<ChatSafeContext> received = new ArrayList<>();
		private final String override;

		QuotingNarrator(String override) {
			this.override = override;
		}

		@Override
		public GeneratedSummary narrate(ChatSafeContext context) {
			received.add(context);
			if (override != null) {
				return new GeneratedSummary(override, List.of(), List.of());
			}
			long min = value(context, "WHAT_IF_PLAN_MIN_BALANCE");
			long gap = value(context, "WHAT_IF_ENDING_GAP");
			SummaryTimepoint when = context.timepoints().stream()
					.filter(t -> t.code().equals("WHAT_IF_PLAN_MIN_MONTH")).findFirst().orElseThrow();
			return new GeneratedSummary(String.format(java.util.Locale.US,
					"5월에 알바를 뽑아도 가장 빠듯한 %d년 %d월 월말 잔액이 %,d원이에요.",
					when.date().getYear(), when.date().getMonthValue(), min),
					List.of(String.format(java.util.Locale.US, "1년 뒤엔 지금보다 %,d원 적게 남아요.", gap)), List.of());
		}

		private static long value(ChatSafeContext context, String code) {
			return context.metrics().stream().filter(m -> m.code().equals(code)).findFirst()
					.map(SummaryMetric::value).map(BigDecimal::longValueExact).orElseThrow();
		}
	}

	private ChatAnswerService service(AnswerPlanner planner, AnswerNarrator narrator) {
		FigureExtractor figures = new FigureExtractor();
		ConversationalAnswerComposer composer = new ConversationalAnswerComposer(
				new CapabilityResolver(new ToolRegistry(List.of())), Optional.empty(),
				new ConversationalAnswerGuard(figures), new SafetyPolicyGuard());
		return new ChatAnswerService(Optional.of(planner), Optional.ofNullable(narrator), executor,
				new ChatMetricAssembler(), new SummaryVerifier(figures), new SafetyPolicyGuard(), composer, figures);
	}

	private ChatAnswer ask(AnswerPlanner planner, AnswerNarrator narrator, String question, String... history) {
		List<ChatQuestion.Turn> turns = new ArrayList<>();
		for (String h : history) turns.add(new ChatQuestion.Turn(ChatQuestion.Role.USER, h));
		return service(planner, narrator)
				.answer(context(), ChatQuestion.of(question, null, false, turns), ResponseBudget.start());
	}

	private static final String[] COMPLETE = {
			"presetId", "hire-part-timer", "amount", "1200000", "startMonth", "2026-05"};

	@Test
	@DisplayName("카드 초안 → 저장 없이 계산 → 엔진 수치로 쓴 문장이 통과하고 그래프·버튼이 붙는다")
	void computesVerifiesAndAttachesChart() {
		ScriptedPlanner planner = new ScriptedPlanner(COMPLETE);
		ChatAnswer answer = ask(planner, new QuotingNarrator(null), "5월부터 월 120만원에 알바 한 명 더 뽑으면?");

		assertThat(planner.offered).contains(ToolCode.WHAT_IF_SIMULATE);
		assertThat(answer.status()).isEqualTo(AnswerStatus.VERIFIED);

		// 그래프의 값은 같은 카드로 Engine 을 직접 부른 값과 같다.
		EphemeralPlanPreview.PresetShape preset = engine.preset("hire-part-timer").orElseThrow();
		EphemeralPlanPreview.Result direct = engine.compute(SCOPE, TWIN_VERSION, "hire-part-timer", preset.title(),
				preset.shape(), 1_200_000L, YearMonth.of(2026, 5), null, "req");
		assertThat(answer.chart()).isNotNull();
		assertThat(answer.chart().kind()).isEqualTo("MONTHLY_BALANCE");
		assertThat(answer.chart().months()).hasSize(12).startsWith("2026-03").endsWith("2027-02");
		assertThat(answer.chart().series()).extracting(s -> s.key()).containsExactly("BASELINE", "PLAN");
		assertThat(answer.chart().series()).extracting(s -> s.label()).containsExactly("지금 그대로", "이 계획");
		assertThat(answer.chart().series().get(0).values()).isEqualTo(direct.baseline());
		assertThat(answer.chart().series().get(1).values()).isEqualTo(direct.plan());
		assertThat(answer.chart().reserve()).isEqualTo(500_000L);

		// 지표도 Engine 값이다.
		// 가장 빠듯한 달은 계획 시작(2026-05) 뒤의 Engine 월말 잔액 중 최저다 (Spec 2026-09-26-ai-answer-polish 4).
		long planMinAfterStart = Long.MAX_VALUE;
		for (int i = 0; i < direct.months().size(); i++) {
			if (!direct.months().get(i).isBefore(YearMonth.of(2026, 5))) {
				planMinAfterStart = Math.min(planMinAfterStart, direct.plan().get(i));
			}
		}
		assertThat(metric(answer, "WHAT_IF_PLAN_MIN_BALANCE")).isEqualTo(planMinAfterStart);
		assertThat(metric(answer, "WHAT_IF_ENDING_GAP"))
				.isEqualTo(direct.baselineRisk().endingBalance() - direct.planRisk().endingBalance());
		assertThat(metric(answer, "WHAT_IF_RESERVE")).isEqualTo(500_000L);
		assertThat(metric(answer, "WHAT_IF_AMOUNT")).isEqualTo(1_200_000L);

		assertThat(answer.actions()).singleElement().satisfies(action -> {
			assertThat(action.type()).isEqualTo("OPEN_SIMULATION");
			assertThat(action.payload()).isEqualTo(
					new AnswerAction.Draft("hire-part-timer", "알바 채용", 1_200_000L, "2026-05", 10));
		});
		// 저장하지 않았다는 사실과 기간 가정을 Backend 가 밝힌다.
		assertThat(answer.limitations()).anyMatch(l -> l.contains("저장되지 않습니다"));
		assertThat(answer.limitations()).anyMatch(l -> l.contains("기간을 말씀하지 않아"));
		assertThat(answer.sources()).singleElement()
				.satisfies(s -> assertThat(s.label()).contains("저장 안 함"));
	}

	@Test
	@DisplayName("엔진과 다른 숫자를 쓰면 문장을 버리지만 수치와 그래프는 남는다")
	void mismatchDiscardsTextButKeepsChart() {
		QuotingNarrator narrator = new QuotingNarrator("가장 빠듯한 달에도 99,999,999원이 남아요.");
		ChatAnswer answer = ask(new ScriptedPlanner(COMPLETE), narrator, "5월부터 월 120만원에 알바 한 명 더 뽑으면?");

		assertThat(answer.status()).isEqualTo(AnswerStatus.DISCARDED);
		assertThat(answer.answer()).isNull();
		assertThat(answer.metrics()).isNotEmpty();
		assertThat(answer.chart()).isNotNull();
		assertThat(answer.actions()).hasSize(1);
		assertThat(narrator.received).hasSize(2); // 재생성 1회 뒤 폐기
	}

	@Test
	@DisplayName("금액을 말하지 않았으면 AI 가 채운 금액을 버리고 되묻는다 — Twin 을 읽지도 않는다")
	void asksBackWhenAmountWasNotSaid() {
		QuotingNarrator narrator = new QuotingNarrator(null);
		ChatAnswer answer = ask(new ScriptedPlanner("presetId", "hire-part-timer", "amount", "1500000",
				"startMonth", "2026-12"), narrator, "12월에 알바 한 명 더 뽑으면?");

		assertThat(answer.status()).isEqualTo(AnswerStatus.VERIFIED);
		// 빠진 것은 금액뿐이다 — 시작 달을 묻지 않는다 (Spec 2026-09-26-chat-demo-polish-2 1).
		assertThat(answer.answer()).isEqualTo("「알바 채용」 계획을 계산하려면 한 달에 드는 금액을 알려 주세요. "
				+ "금액은 짐작해서 넣지 않아요. 예: '월 ○○만원이면?'");
		assertThat(answer.metrics()).isEmpty();
		assertThat(answer.chart()).isNull();
		// 계산하지 않은 되묻기에는 시뮬레이션 열기 버튼이 없다 (Spec 8).
		assertThat(answer.actions()).isEmpty();
		assertThat(narrator.received).isEmpty();
		assertThat(twins.fetchCount()).isZero();
	}

	@Test
	@DisplayName("다음 턴에 금액을 말하면 앞 턴의 시작 달과 합쳐 계산한다")
	void combinesWithEarlierTurn() {
		ChatAnswer answer = ask(new ScriptedPlanner("presetId", "hire-part-timer", "amount", "1200000",
				"startMonth", "2026-05"), new QuotingNarrator(null), "월 120만원이면?", "5월에 알바 한 명 더 뽑으면?");

		assertThat(answer.chart()).isNotNull();
		assertThat(answer.status()).isEqualTo(AnswerStatus.VERIFIED);
	}

	/**
	 * 운영 리허설 (0926 14:40): "12월에 알바 한 명 더 뽑으면 어때?" → 금액 되묻기 → "월 120만원이면?" 에서
	 * 플래너가 앞 턴의 시작 달을 빠뜨렸고, 시작 달을 또 물었다. 서버가 앞선 사장님 말에서 채운다.
	 * (연도를 함께 적어 오늘 날짜와 무관하게 고정한다 — 연도 없는 "12월" 은 WhatIfCarryOverTest 가 오늘을 고정해 본다.)
	 */
	@Test
	@DisplayName("플래너가 앞 턴의 시작 달을 빠뜨려도 앞선 질문에서 채워 계산한다 — 도우미 답변은 쓰지 않는다")
	void fillsStartMonthFromEarlierTurn() {
		List<ChatQuestion.Turn> turns = List.of(
				new ChatQuestion.Turn(ChatQuestion.Role.USER, "2026년 12월에 알바 한 명 더 뽑으면 어때?"),
				new ChatQuestion.Turn(ChatQuestion.Role.ASSISTANT,
						"「알바 채용」 계획을 계산하려면 한 달에 드는 금액을 알려 주세요. 2026년 5월부터라면 알려 주세요."));
		// 문장 생성은 끈다(UNAVAILABLE) — 여기서 보는 것은 계산 입력이다. 그래프·버튼은 판정과 무관하게 붙는다.
		ChatAnswer answer = service(new ScriptedPlanner("presetId", "hire-part-timer", "amount", "1200000"), null)
				.answer(context(), ChatQuestion.of("월 120만원이면?", null, false, turns), ResponseBudget.start());

		assertThat(answer.chart()).isNotNull();
		assertThat(metric(answer, "WHAT_IF_AMOUNT")).isEqualTo(1_200_000L);
		assertThat(answer.actions()).singleElement().satisfies(a -> {
			assertThat(a.payload().startMonth()).isEqualTo("2026-12");
			assertThat(a.payload().amount()).isEqualTo(1_200_000L);
		});
		// 이어서 물어보기는 서버 템플릿 — 같은 계획으로 최적 시작 달·한도를 묻는다 (Spec 5).
		assertThat(answer.followUpQuestions())
				.containsExactly("알바 채용은 언제 시작하는 게 제일 좋아?", "알바 채용은 매달 얼마까지 괜찮아?");
		// 계산 완료 턴에도 모은 조건이 실린다. 기간은 말하지 않아 서버가 가정했으므로 비운다 (Spec 2026-09-27).
		assertThat(answer.collect()).isNotNull().satisfies(c -> {
			assertThat(c.tool()).isEqualTo("WHAT_IF_SIMULATE");
			assertThat(c.amount()).isEqualTo(1_200_000L);
			assertThat(c.startMonth()).isEqualTo("2026-12");
			assertThat(c.durationMonths()).isNull();
			assertThat(c.missing()).isEmpty();
		});
	}

	@Test
	@DisplayName("앞선 말에도 시작 달이 없으면 시작 달만 묻는다 — 금액 문장을 덧붙이지 않는다")
	void asksOnlyForStartMonth() {
		ChatAnswer answer = ask(new ScriptedPlanner("presetId", "hire-part-timer", "amount", "1200000"),
				new QuotingNarrator(null), "월 120만원이면?", "알바 한 명 더 뽑으면 어때?");

		assertThat(answer.answer())
				.isEqualTo("「알바 채용」 계획을 계산하려면 시작하는 달을 알려 주세요. 예: '12월부터라면?'");
		assertThat(answer.actions()).isEmpty();
		assertThat(twins.fetchCount()).isZero();
	}

	@Test
	@DisplayName("금액·시작 달이 모두 빠지면 금액부터 하나씩 묻고, 모은 조건에 빠진 둘을 싣는다")
	void asksForBoth() {
		ChatAnswer answer = ask(new ScriptedPlanner("presetId", "hire-part-timer"), new QuotingNarrator(null),
				"알바 한 명 더 뽑으면 어때?");

		// 한 번에 하나씩 (Spec 2026-09-27-chat-agent-and-area-insights).
		assertThat(answer.answer()).isEqualTo("「알바 채용」 계획을 계산하려면 한 달에 드는 금액을 알려 주세요. "
				+ "금액은 짐작해서 넣지 않아요. 예: '월 ○○만원이면?'");
		assertThat(answer.actions()).isEmpty();
		assertThat(answer.collect()).isNotNull().satisfies(c -> {
			assertThat(c.tool()).isEqualTo("WHAT_IF_SIMULATE");
			assertThat(c.presetId()).isEqualTo("hire-part-timer");
			assertThat(c.title()).isEqualTo("알바 채용");
			assertThat(c.amount()).as("말하지 않은 금액은 짐작하지 않는다").isNull();
			assertThat(c.startMonth()).isNull();
			assertThat(c.durationMonths()).isNull();
			assertThat(c.missing()).containsExactly("AMOUNT", "START_MONTH");
		});
	}

	@Test
	@DisplayName("비율로 계산하는 카드는 챗봇에서 계산하지 않고 시뮬레이션으로 안내한다")
	void unsupportedPreset() {
		ChatAnswer answer = ask(new ScriptedPlanner("presetId", "raise-price", "startMonth", "2026-05"),
				new QuotingNarrator(null), "5월에 가격 올리면?");

		assertThat(answer.answer()).contains("「가격 인상」").contains("비율");
		assertThat(answer.chart()).isNull();
		assertThat(answer.actions()).hasSize(1);
		assertThat(twins.fetchCount()).isZero();
	}

	@Test
	@DisplayName("기준 12개월 밖의 달이면 계산 가능한 기간을 알려 준다")
	void outOfRange() {
		ChatAnswer answer = ask(new ScriptedPlanner("presetId", "hire-part-timer", "amount", "1200000",
				"startMonth", "2027-06"), new QuotingNarrator(null), "2027년 6월부터 월 120만원에 알바 뽑으면?");

		assertThat(answer.answer()).contains("2026년 3월부터 2027년 2월까지");
		assertThat(answer.chart()).isNull();
		assertThat(answer.actions()).isEmpty();
	}

	@Test
	@DisplayName("Twin 이 없으면 분석을 먼저 완료하라고 안내한다")
	void twinNotReady() {
		twins.mode(StubTwinSnapshotPort.Mode.NOT_FOUND);
		ChatAnswer answer = ask(new ScriptedPlanner(COMPLETE), new QuotingNarrator(null),
				"5월부터 월 120만원에 알바 한 명 더 뽑으면?");

		assertThat(answer.answer()).contains("분석을 먼저 완료해 주세요");
		assertThat(answer.actions()).isEmpty();
	}

	@Test
	@DisplayName("응답 본문에 chart·actions 가 계약 모양으로 실린다")
	void wireShape() {
		ChatAnswer answer = ask(new ScriptedPlanner(COMPLETE), new QuotingNarrator(null),
				"5월부터 월 120만원에 알바 한 명 더 뽑으면?");

		JsonNode json = JsonMapper.builder().build().valueToTree(ChatAnswerResponse.from(answer, 10L));

		assertThat(json.path("chart").path("kind").asText()).isEqualTo("MONTHLY_BALANCE");
		assertThat(json.path("chart").path("months")).hasSize(12);
		assertThat(json.path("chart").path("series").get(1).path("key").asText()).isEqualTo("PLAN");
		assertThat(json.path("chart").path("series").get(1).path("values")).hasSize(12);
		assertThat(json.path("chart").path("reserve").asLong()).isEqualTo(500_000L);
		JsonNode action = json.path("actions").get(0);
		assertThat(action.path("type").asText()).isEqualTo("OPEN_SIMULATION");
		assertThat(action.path("label").asText()).isEqualTo("이 계획으로 시뮬레이션 열기");
		assertThat(action.path("payload").path("presetId").asText()).isEqualTo("hire-part-timer");
		assertThat(action.path("payload").path("amount").asLong()).isEqualTo(1_200_000L);
		assertThat(action.path("payload").path("startMonth").asText()).isEqualTo("2026-05");
	}

	private static long metric(ChatAnswer answer, String code) {
		return answer.metrics().stream().filter(m -> m.code().equals(code)).findFirst().orElseThrow()
				.value().longValueExact();
	}
}
