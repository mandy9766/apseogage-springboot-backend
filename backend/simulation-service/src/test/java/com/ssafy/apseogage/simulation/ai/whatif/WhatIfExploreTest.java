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
import com.ssafy.apseogage.simulation.ai.whatif.application.WhatIfAnswers;
import com.ssafy.apseogage.simulation.ai.whatif.infrastructure.WhatIfBestStartTool;
import com.ssafy.apseogage.simulation.ai.whatif.infrastructure.WhatIfLimitTool;
import com.ssafy.apseogage.simulation.ai.whatif.infrastructure.WhatIfSimulateTool;
import com.ssafy.apseogage.simulation.baseline.application.BaselineCalculationService;
import com.ssafy.apseogage.simulation.card.application.CardStorageService;
import com.ssafy.apseogage.simulation.card.application.EphemeralPlanPreview;
import com.ssafy.apseogage.simulation.card.application.EphemeralPlanPreview.Result;
import com.ssafy.apseogage.simulation.card.application.EphemeralPlanPreview.Shape;
import com.ssafy.apseogage.simulation.card.infrastructure.StaticCardPresetCatalog;
import com.ssafy.apseogage.simulation.engine.domain.CashflowEntry;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.run.support.StubTwinSnapshotPort;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 최적 시작 달·한도 찾기 (Spec 2026-09-26-chat-explore-tools §A·§B).
 *
 * <p>LLM 두 단계(플래너·문장)만 스크립트로 바꾸고 나머지는 진짜다 — Tool Gateway, 가드, Engine 계산, 교차검증.
 * Twin 은 결정론 고정값({@link StubTwinSnapshotPort}, 기준 12개월 2026-03 ~ 2027-02, 시작 잔액 1,000,000원).
 */
class WhatIfExploreTest {

	private static final long TWIN_VERSION = 18L;
	private static final long RESERVE = 500_000L;
	private static final CardStorageService.Scope SCOPE = new CardStorageService.Scope(10L, 20L, 30L);
	private static final YearMonth BASE = YearMonth.of(2026, 3);

	private final StubTwinSnapshotPort twins = new StubTwinSnapshotPort();
	private final BaselineCalculationService baselines = mock(BaselineCalculationService.class);
	private final Map<String, Object> frozenBaseline = new HashMap<>();
	private EphemeralPlanPreview engine;
	private ToolExecutor executor;

	@BeforeEach
	void setUp() {
		twins.reset();
		twins.completeBaseline();
		frozenBaseline.put("minimumReserveAmount", RESERVE);
		when(baselines.result(20L, 30L, TWIN_VERSION)).thenReturn(frozenBaseline);
		engine = new EphemeralPlanPreview(new StaticCardPresetCatalog(), twins, baselines);
		executor = executor(new WhatIfLimitTool(engine));
	}

	@AfterEach
	void tearDown() {
		executor.shutdown();
	}

	private ToolExecutor executor(WhatIfLimitTool limitTool) {
		return new ToolExecutor(new OwnershipGuard(), new ToolCallValidator(), new BasisGuard(),
				new CapabilityGate(), new ToolRegistry(List.of(new WhatIfSimulateTool(engine),
						new WhatIfBestStartTool(engine), limitTool)),
				new ToolAuditLogger(), ToolExecutionPolicy.defaults());
	}

	/** 매달 25일 1,000,000원이 들어오고, 7월 25일에 3,000,000원이 한 번 나간다. */
	private void risingWithJulyDip() {
		List<CashflowEntry> entries = new ArrayList<>();
		for (int m = 0; m < 13; m++) {
			entries.add(new CashflowEntry(LocalDate.of(2026, 3, 25).plusMonths(m), Money.of(1_000_000L),
					CashflowEntry.Origin.PLANNED));
		}
		entries.add(new CashflowEntry(LocalDate.of(2026, 7, 25), Money.of(-3_000_000L), CashflowEntry.Origin.PLANNED));
		twins.entries(entries);
	}

	/** 매달 25일 1,000,000원이 들어온다. */
	private void rising() {
		List<CashflowEntry> entries = new ArrayList<>();
		for (int m = 0; m < 13; m++) {
			entries.add(new CashflowEntry(LocalDate.of(2026, 3, 25).plusMonths(m), Money.of(1_000_000L),
					CashflowEntry.Origin.PLANNED));
		}
		twins.entries(entries);
	}

	private static AiRequestContext context() {
		Map<CapabilityCode, CapabilityStatus> capabilities = new EnumMap<>(CapabilityCode.class);
		capabilities.put(CapabilityCode.WHAT_IF_SIMULATION, CapabilityStatus.AVAILABLE);
		return new AiRequestContext(10L, 20L, 30L, null, ToolBasis.ofTwin(TWIN_VERSION), false, capabilities);
	}

	private Map<String, Object> call(ToolCode tool, String... pairs) {
		Map<String, String> params = new LinkedHashMap<>();
		for (int i = 0; i < pairs.length; i += 2) params.put(pairs[i], pairs[i + 1]);
		var results = executor.execute(context(), List.of(ToolCallRequest.of(tool, params)));
		assertThat(results).singleElement().satisfies(r -> assertThat(r.usable()).isTrue());
		return results.get(0).payload();
	}

	/** 시작 달부터 끝까지의 가장 낮은 월말 잔액 — 단건 계산 결과에서 고른다. */
	private static long windowMin(Result r, YearMonth start) {
		int from = r.months().indexOf(start);
		return r.plan().subList(from, r.plan().size()).stream().mapToLong(Long::longValue).min().orElseThrow();
	}

	// ── 플래너·문장 스크립트 ──────────────────────────────────

	private static final class ScriptedPlanner implements AnswerPlanner {
		private final ToolCode tool;
		private final Map<String, String> params = new LinkedHashMap<>();
		private List<ToolCode> offered = List.of();

		ScriptedPlanner(ToolCode tool, String... pairs) {
			this.tool = tool;
			for (int i = 0; i < pairs.length; i += 2) params.put(pairs[i], pairs[i + 1]);
		}

		@Override
		public Plan plan(ChatQuestion question, List<ToolCode> availableTools) {
			offered = availableTools;
			return new Plan(List.of(ToolCallRequest.of(tool, params)), false, ChatIntent.DATA);
		}
	}

	private static final class ScriptedNarrator implements AnswerNarrator {
		private final Function<ChatSafeContext, String> script;
		private final List<ChatSafeContext> received = new ArrayList<>();

		ScriptedNarrator(Function<ChatSafeContext, String> script) {
			this.script = script;
		}

		@Override
		public GeneratedSummary narrate(ChatSafeContext context) {
			received.add(context);
			return new GeneratedSummary(script.apply(context), List.of(), List.of());
		}
	}

	private static long value(ChatSafeContext context, String code) {
		return context.metrics().stream().filter(m -> m.code().equals(code)).findFirst()
				.map(SummaryMetric::value).map(BigDecimal::longValueExact).orElseThrow();
	}

	private static String month(ChatSafeContext context, String code) {
		LocalDate d = context.timepoints().stream().filter(t -> t.code().equals(code)).findFirst()
				.map(SummaryTimepoint::date).orElseThrow();
		return d.getYear() + "년 " + d.getMonthValue() + "월";
	}

	private ChatAnswer ask(AnswerPlanner planner, AnswerNarrator narrator, String question) {
		FigureExtractor figures = new FigureExtractor();
		ConversationalAnswerComposer composer = new ConversationalAnswerComposer(
				new CapabilityResolver(new ToolRegistry(List.of())), Optional.empty(),
				new ConversationalAnswerGuard(figures), new SafetyPolicyGuard());
		ChatAnswerService service = new ChatAnswerService(Optional.of(planner), Optional.ofNullable(narrator),
				executor, new ChatMetricAssembler(), new SummaryVerifier(figures), new SafetyPolicyGuard(), composer,
				figures);
		return service.answer(context(), ChatQuestion.of(question, null, false, List.of()), ResponseBudget.start());
	}

	private static long metric(ChatAnswer answer, String code) {
		return answer.metrics().stream().filter(m -> m.code().equals(code)).findFirst().orElseThrow()
				.value().longValueExact();
	}

	// ── A. 최적 시작 달 ────────────────────────────────────────

	@Nested
	@DisplayName("A. 최적 시작 달")
	class BestStart {

		@Test
		@DisplayName("12개 시작 달의 값이 각각 그 달로 단건 계산한 값과 같고, Twin 은 한 번만 읽는다")
		void everyStartEqualsSinglePreview() {
			risingWithJulyDip();
			long started = System.nanoTime();
			Map<String, Object> payload = call(ToolCode.WHAT_IF_BEST_START,
					"title", "인테리어", "flow", "ONE_TIME_EXPENSE", "amount", "2000000");
			long elapsedMs = (System.nanoTime() - started) / 1_000_000;
			System.out.println("[WHAT_IF_BEST_START] 12 engine runs, elapsedMs=" + elapsedMs);

			assertThat(payload).containsEntry("status", "COMPUTED");
			assertThat(twins.fetchCount()).isEqualTo(1);
			List<?> candidates = (List<?>) payload.get("candidates");
			assertThat(candidates).hasSize(12);

			Shape oneTime = new Shape(false, false, false);
			for (int i = 0; i < 12; i++) {
				YearMonth start = BASE.plusMonths(i);
				Result single = engine.compute(SCOPE, TWIN_VERSION, null, "인테리어", oneTime, 2_000_000L, start, null,
						"req");
				Map<?, ?> c = (Map<?, ?>) candidates.get(i);
				assertThat(c.get("startMonth")).isEqualTo(start.toString());
				// 막대 값 = 그 달로 단건 계산한 12개월 전체의 최저 (Spec 2026-09-26-chat-demo-polish-2 2).
				long yearlyMin = single.plan().stream().mapToLong(Long::longValue).min().orElseThrow();
				assertThat(c.get("minimumBalance")).as(start.toString()).isEqualTo(yearlyMin)
						.isEqualTo(single.planRisk().minimumBalance());
				assertThat(c.get("endingBalance")).isEqualTo(single.planRisk().endingBalance());
			}
		}

		@Test
		@DisplayName("가장 여유 있는 달은 최저 잔액이 가장 큰 달, 가장 빠듯한 달은 가장 작은 달이다 (동점이면 이른 달)")
		void picksBestAndWorst() {
			risingWithJulyDip();
			Map<String, Object> payload = call(ToolCode.WHAT_IF_BEST_START,
					"title", "알바", "flow", "MONTHLY_EXPENSE", "amount", "1500000", "durationMonths", "3");

			List<?> candidates = (List<?>) payload.get("candidates");
			// 3개월이 계산 기간에 다 들어가는 시작 달은 2026-03 ~ 2026-12 의 10개다.
			assertThat(candidates).hasSize(10);
			assertThat(payload).containsEntry("skippedStarts", true).containsEntry("durationAssumed", false);

			Map<?, ?> best = null;
			Map<?, ?> worst = null;
			int breaches = 0;
			for (Object o : candidates) {
				Map<?, ?> c = (Map<?, ?>) o;
				long min = (Long) c.get("minimumBalance");
				if (best == null || min > (Long) best.get("minimumBalance")) best = c;
				if (worst == null || min < (Long) worst.get("minimumBalance")) worst = c;
				if (min < RESERVE) breaches++;
			}
			assertThat(payload.get("best")).isEqualTo(best);
			assertThat(payload.get("worst")).isEqualTo(worst);
			assertThat(best).isNotEqualTo(worst);
			assertThat(payload).containsEntry("reserveBreachStartCount", breaches);
		}

		@Test
		@DisplayName("엔진 수치로 쓴 비교 문장은 통과하고 막대 그래프·버튼(가장 여유 있는 달)이 붙는다")
		void verifiedAnswerWithBarChart() {
			risingWithJulyDip();
			ScriptedPlanner planner = new ScriptedPlanner(ToolCode.WHAT_IF_BEST_START,
					"title", "인테리어", "flow", "ONE_TIME_EXPENSE", "amount", "2000000", "startMonth", "2026-05");
			ScriptedNarrator narrator = new ScriptedNarrator(c -> String.format(Locale.US,
					"계산해 보니 %s에 시작할 때 가장 여유가 있어요(가장 낮은 월말 잔액 %,d원). "
							+ "%s에 시작하면 가장 빠듯해요(%,d원).",
					month(c, "BEST_START_BEST_MONTH"), value(c, "BEST_START_BEST_MIN_BALANCE"),
					month(c, "BEST_START_WORST_MONTH"), value(c, "BEST_START_WORST_MIN_BALANCE")));

			ChatAnswer answer = ask(planner, narrator, "인테리어 200만원, 언제 하는 게 제일 안전해?");

			assertThat(planner.offered).contains(ToolCode.WHAT_IF_BEST_START, ToolCode.WHAT_IF_LIMIT);
			assertThat(answer.status()).isEqualTo(AnswerStatus.VERIFIED);
			System.out.println("[WHAT_IF_BEST_START] answer=" + answer.answer());
			assertThat(answer.chart().kind()).isEqualTo("START_MONTH_COMPARISON");
			assertThat(answer.chart().months()).hasSize(12).startsWith("2026-03").endsWith("2027-02");
			assertThat(answer.chart().series()).singleElement().satisfies(s -> {
				assertThat(s.key()).isEqualTo("PLAN_MIN_BY_START");
				assertThat(s.label()).isEqualTo("시작 달별 1년 중 가장 적은 월말 잔액");
				assertThat(s.values()).hasSize(12);
			});
			assertThat(answer.chart().reserve()).isEqualTo(RESERVE);

			long bestMin = metric(answer, "BEST_START_BEST_MIN_BALANCE");
			assertThat(answer.chart().series().get(0).values()).contains(bestMin);
			assertThat(answer.chart().series().get(0).values().stream().mapToLong(Long::longValue).max().orElseThrow())
					.isEqualTo(bestMin);
			assertThat(metric(answer, "BEST_START_CANDIDATE_COUNT")).isEqualTo(12);
			assertThat(metric(answer, "BEST_START_AMOUNT")).isEqualTo(2_000_000L);

			// 사장님이 말하지 않은 시작 달(5월)은 가드가 지웠고, 버튼에는 서버가 찾은 달이 들어간다.
			int bestIndex = answer.chart().series().get(0).values().indexOf(bestMin);
			assertThat(answer.actions()).singleElement().satisfies(a -> {
				assertThat(a.type()).isEqualTo("OPEN_SIMULATION");
				assertThat(a.payload().startMonth()).isEqualTo(answer.chart().months().get(bestIndex));
				assertThat(a.payload().amount()).isEqualTo(2_000_000L);
			});
			assertThat(answer.limitations()).anyMatch(l -> l.contains("정답이라는 뜻은 아닙니다"));
			assertThat(answer.limitations()).anyMatch(l -> l.contains("저장되지 않습니다"));
			assertThat(twins.fetchCount()).isEqualTo(1);

			JsonNode json = JsonMapper.builder().build().valueToTree(ChatAnswerResponse.from(answer, 10L));
			assertThat(json.path("chart").path("kind").asText()).isEqualTo("START_MONTH_COMPARISON");
			assertThat(json.path("chart").path("series").get(0).path("values")).hasSize(12);
		}

		@Test
		@DisplayName("엔진과 다른 숫자를 쓰면 문장은 버리고 수치·막대 그래프는 남긴다")
		void mismatchKeepsChart() {
			risingWithJulyDip();
			ScriptedNarrator narrator = new ScriptedNarrator(c -> "12월에 시작하면 가장 여유가 있어요(9,999,999원).");
			ChatAnswer answer = ask(new ScriptedPlanner(ToolCode.WHAT_IF_BEST_START,
					"title", "인테리어", "flow", "ONE_TIME_EXPENSE", "amount", "2000000"), narrator,
					"인테리어 200만원, 언제 하는 게 제일 안전해?");

			assertThat(answer.status()).isEqualTo(AnswerStatus.DISCARDED);
			assertThat(answer.answer()).isNull();
			assertThat(answer.metrics()).isNotEmpty();
			assertThat(answer.chart().kind()).isEqualTo("START_MONTH_COMPARISON");
		}

		@Test
		@DisplayName("금액을 말하지 않았으면 AI 가 채운 금액을 버리고 되묻는다 — Twin 을 읽지 않는다")
		void asksForAmount() {
			ScriptedNarrator narrator = new ScriptedNarrator(c -> "x");
			ChatAnswer answer = ask(new ScriptedPlanner(ToolCode.WHAT_IF_BEST_START,
					"presetId", "hire-part-timer", "amount", "1500000"), narrator, "알바는 몇 월부터 뽑는 게 좋아?");

			assertThat(answer.answer()).contains("「알바 채용」").contains("한 달에 드는 금액").doesNotContain("150");
			assertThat(answer.chart()).isNull();
			assertThat(answer.metrics()).isEmpty();
			assertThat(narrator.received).isEmpty();
			assertThat(twins.fetchCount()).isZero();
			// 되묻기에는 시뮬레이션 열기 버튼이 없다 (Spec 2026-09-26-chat-demo-polish-2 8).
			assertThat(answer.actions()).isEmpty();
		}

		/**
		 * 수작업 정답 (Spec 2026-09-26-chat-demo-polish-2 2). 지금 그대로 월말 잔액은 3월 2,000,000 → 매달 +1,000,000,
		 * 7월만 3,000,000 (한 번 나가는 3,000,000원). 1년 최저는 3월 2,000,000원.
		 * 인테리어 2,000,000원을 시작 달에 한 번 쓰면 시작 달별 1년 최저는
		 * 3월 0 · 4~7월 1,000,000 · 8월~다음 해 2월 2,000,000(3월 그대로). 예전 기준(시작 달부터 끝까지)이면 늘 마지막 달이 이겼다.
		 */
		@Test
		@DisplayName("1년 전체 최저로 비교한다 — 가장 덜 낮추는 달은 동점 중 이른 8월, 가장 많이 낮추는 달은 3월")
		void yearlyMinimumGolden() {
			risingWithJulyDip();
			Map<String, Object> payload = call(ToolCode.WHAT_IF_BEST_START,
					"title", "인테리어", "flow", "ONE_TIME_EXPENSE", "amount", "2000000");

			List<Long> mins = ((List<?>) payload.get("candidates")).stream()
					.map(c -> (Long) ((Map<?, ?>) c).get("minimumBalance")).toList();
			assertThat(mins).containsExactly(0L, 1_000_000L, 1_000_000L, 1_000_000L, 1_000_000L, 2_000_000L,
					2_000_000L, 2_000_000L, 2_000_000L, 2_000_000L, 2_000_000L, 2_000_000L);
			assertThat(((Map<?, ?>) payload.get("best")).get("startMonth")).isEqualTo("2026-08");
			assertThat(((Map<?, ?>) payload.get("worst")).get("startMonth")).isEqualTo("2026-03");
			assertThat(payload).containsEntry("baselineMinimumBalance", 2_000_000L)
					.containsEntry("reserveBreachStartCount", 1);

			WhatIfAnswers.Assembly a = WhatIfAnswers.assemble(ToolCode.WHAT_IF_BEST_START, payload, "src");
			assertThat(a.metrics()).filteredOn(m -> m.code().equals("BEST_START_BEST_MIN_BALANCE")).singleElement()
					.satisfies(m -> {
						assertThat(m.value().longValueExact()).isEqualTo(2_000_000L);
						assertThat(m.label()).contains("2026년 8월").contains("이 달 이후 어느 달에 시작해도 같음")
								.contains("지금 그대로와 같음");
					});
			// 지금 그대로와 같으면 차이 지표를 만들지 않는다 — "0원 적어요" 대신 "같아요".
			assertThat(a.metrics()).noneMatch(m -> m.code().equals("BEST_START_BEST_GAP"));
			assertThat(a.metrics()).filteredOn(m -> m.code().equals("BEST_START_WORST_MIN_BALANCE")).singleElement()
					.satisfies(m -> assertThat(m.value().longValueExact()).isZero());
			assertThat(a.metrics()).filteredOn(m -> m.code().equals("BEST_START_WORST_GAP")).singleElement()
					.satisfies(m -> {
						assertThat(m.value().longValueExact()).isEqualTo(2_000_000L);
						assertThat(m.label()).contains("2026년 3월").contains("적은 돈");
					});
			assertThat(a.metrics()).filteredOn(m -> m.code().equals("BEST_START_BASELINE_MIN_BALANCE")).singleElement()
					.satisfies(m -> assertThat(m.value().longValueExact()).isEqualTo(2_000_000L));
			assertThat(a.timepoints()).filteredOn(t -> t.code().equals("BEST_START_BEST_MONTH")).singleElement()
					.satisfies(t -> assertThat(t.date()).isEqualTo(LocalDate.of(2026, 8, 1)));
			assertThat(a.limitations()).anyMatch(l -> l.contains("12개월 전체"));
		}

		@Test
		@DisplayName("모든 시작 달의 1년 최저가 같으면 달을 고르지 않고 '언제 해도 같다'고 밝힌다")
		void allStartsTie() {
			// 기본 고정값은 매달 줄어드는 흐름이라 1년 최저가 늘 마지막 달이다 — 언제 한 번 써도 마지막 달이 같은 만큼 준다.
			Map<String, Object> payload = call(ToolCode.WHAT_IF_BEST_START,
					"title", "인테리어", "flow", "ONE_TIME_EXPENSE", "amount", "1000000");
			List<Long> mins = ((List<?>) payload.get("candidates")).stream()
					.map(c -> (Long) ((Map<?, ?>) c).get("minimumBalance")).distinct().toList();
			assertThat(mins).hasSize(1);
			assertThat(((Map<?, ?>) payload.get("best")).get("startMonth")).isEqualTo("2026-03");

			WhatIfAnswers.Assembly a = WhatIfAnswers.assemble(ToolCode.WHAT_IF_BEST_START, payload, "src");
			assertThat(a.metrics()).filteredOn(m -> m.code().equals("BEST_START_BEST_MIN_BALANCE")).singleElement()
					.satisfies(m -> assertThat(m.label()).contains("모든 시작 달이 같음"));
			assertThat(a.metrics()).filteredOn(m -> m.code().equals("BEST_START_BEST_GAP")).singleElement()
					.satisfies(m -> assertThat(m.value().longValueExact()).isEqualTo(1_000_000L));
			assertThat(a.metrics()).noneMatch(m -> m.code().startsWith("BEST_START_WORST_"));
			assertThat(a.timepoints()).noneMatch(t -> t.code().equals("BEST_START_BEST_MONTH"));
			assertThat(a.limitations()).anyMatch(l -> l.contains("언제 시작해도 1년 중 가장 적은 월말 잔액이 같습니다"));
		}

		@Test
		@DisplayName("최적 시작 달 뒤 이어서 물어보기는 서버 템플릿이다 — 찾은 달로 단건 계산, 한도 찾기")
		void followUpTemplates() {
			risingWithJulyDip();
			ScriptedNarrator narrator = new ScriptedNarrator(c -> String.format(Locale.US,
					"%s 이후에 하면 1년 중 가장 적은 잔액이 지금 그대로와 같아요(%,d원).",
					month(c, "BEST_START_BEST_MONTH"), value(c, "BEST_START_BEST_MIN_BALANCE")));
			ChatAnswer answer = ask(new ScriptedPlanner(ToolCode.WHAT_IF_BEST_START,
					"presetId", "interior-renovation", "amount", "2000000"), narrator, "인테리어 200만원, 언제 하는 게 제일 좋아?");

			assertThat(answer.status()).isEqualTo(AnswerStatus.VERIFIED);
			assertThat(answer.followUpQuestions())
					.containsExactly("2026년 8월에 시작하면 1년 뒤 잔액은 얼마야?", "인테리어 공사는 얼마까지 괜찮아?");
		}
	}

	// ── B. 한도 찾기 ───────────────────────────────────────────

	@Nested
	@DisplayName("B. 한도 찾기")
	class Limit {

		@Test
		@DisplayName("찾은 금액은 최소 유지 잔액을 지키고 1만원 더하면 모자란다 — Twin 한 번, 16회 이하")
		void boundary() {
			rising();
			long started = System.nanoTime();
			Map<String, Object> payload = call(ToolCode.WHAT_IF_LIMIT, "title", "인건비", "flow", "MONTHLY_EXPENSE");
			long elapsedMs = (System.nanoTime() - started) / 1_000_000;
			System.out.println("[WHAT_IF_LIMIT] engineRuns=" + payload.get("engineRuns") + " elapsedMs=" + elapsedMs
					+ " limit=" + payload.get("limitAmount"));

			assertThat(payload).containsEntry("status", "COMPUTED").containsEntry("exact", true)
					.containsEntry("startAssumed", true).containsEntry("startMonth", "2026-03");
			assertThat(twins.fetchCount()).isEqualTo(1);
			assertThat((Integer) payload.get("engineRuns")).isLessThanOrEqualTo(WhatIfLimitTool.MAX_RUNS);

			long limit = (Long) payload.get("limitAmount");
			Shape monthly = new Shape(true, false, false);
			Result at = engine.compute(SCOPE, TWIN_VERSION, null, "인건비", monthly, limit, BASE, null, "req");
			Result over = engine.compute(SCOPE, TWIN_VERSION, null, "인건비", monthly, limit + 10_000L, BASE, null, "req");
			assertThat(windowMin(at, BASE)).isGreaterThanOrEqualTo(RESERVE);
			assertThat(windowMin(over, BASE)).isLessThan(RESERVE);
			assertThat(payload.get("planAtLimit")).isEqualTo(at.plan());
			assertThat(payload.get("minimumBalanceAtLimit")).isEqualTo(windowMin(at, BASE));

			// 수작업 정답: 월말 잔액 = 1,000,000 + k × (1,000,000 − X), k = 1..12.
			// 12번째 달에 500,000 이상 → X ≤ 1,041,666 → 1만원 단위 1,040,000원. 1,050,000원이면 11번째 달(2027-01)에 400,000.
			assertThat(limit).isEqualTo(1_040_000L);
			assertThat(payload).containsEntry("minimumBalanceAtLimit", 520_000L)
					.containsEntry("minimumMonthAtLimit", "2027-02")
					.containsEntry("firstShortMonthOver", "2027-01");
		}

		@Test
		@DisplayName("반복 상한에 걸리면 멈추고 확인한 범위만 돌려준다")
		void iterationCap() {
			rising();
			executor.shutdown();
			executor = executor(new WhatIfLimitTool(engine, System::nanoTime, Duration.ofSeconds(3), 4));
			Map<String, Object> payload = call(ToolCode.WHAT_IF_LIMIT, "title", "인건비", "flow", "MONTHLY_EXPENSE");

			assertThat(payload).containsEntry("status", "COMPUTED").containsEntry("exact", false)
					.containsEntry("engineRuns", 4);
			long lo = (Long) payload.get("limitAmount");
			long hi = (Long) payload.get("upperBound");
			assertThat(lo).isLessThanOrEqualTo(1_040_000L);
			assertThat(hi).isGreaterThan(1_040_000L);
			assertThat(hi - lo).isGreaterThan(10_000L);
			assertThat(payload.get("firstShortMonthOver")).isNull();
		}

		@Test
		@DisplayName("시간 예산을 넘기면 더 계산하지 않는다")
		void timeBudget() {
			rising();
			AtomicLong now = new AtomicLong();
			// 호출될 때마다 1초씩 흐른다 — 예산 2초면 첫 확인 뒤 곧 멈춘다.
			executor.shutdown();
			executor = executor(new WhatIfLimitTool(engine, () -> now.getAndAdd(1_000_000_000L), Duration.ofSeconds(2),
					WhatIfLimitTool.MAX_RUNS));
			Map<String, Object> payload = call(ToolCode.WHAT_IF_LIMIT, "title", "인건비", "flow", "MONTHLY_EXPENSE");

			assertThat(payload).containsEntry("status", "COMPUTED").containsEntry("exact", false);
			assertThat((Integer) payload.get("engineRuns")).isLessThanOrEqualTo(2);
		}

		@Test
		@DisplayName("최소 유지 잔액을 모르면 0원 기준으로 찾고 그 사실을 밝힌다")
		void zeroFloorWithoutReserve() {
			rising();
			frozenBaseline.clear();
			ChatAnswer answer = ask(new ScriptedPlanner(ToolCode.WHAT_IF_LIMIT, "title", "인건비", "flow",
					"MONTHLY_EXPENSE"), null, "월 인건비 얼마까지 늘려도 괜찮아?");

			// 0원 기준 수작업 정답: 1,000,000 + 12 × (1,000,000 − X) ≥ 0 → X ≤ 1,083,333 → 1,080,000원.
			assertThat(metric(answer, "LIMIT_MAX_AMOUNT")).isEqualTo(1_080_000L);
			assertThat(answer.metrics()).noneMatch(m -> m.code().equals("LIMIT_RESERVE"));
			assertThat(answer.limitations()).anyMatch(l -> l.contains("0원 밑으로 내려가지 않는 금액"));
			assertThat(answer.chart().reserve()).isNull();
		}

		@Test
		@DisplayName("지금 그대로도 기준보다 낮아지면 한도는 0원이고 버튼에 금액을 채우지 않는다")
		void baselineAlreadyShort() {
			// 기본 고정값은 매달 300,000원씩 줄어드는 흐름이다.
			ChatAnswer answer = ask(new ScriptedPlanner(ToolCode.WHAT_IF_LIMIT, "presetId", "hire-part-timer"), null,
					"알바 인건비 얼마까지 늘려도 돼?");

			assertThat(metric(answer, "LIMIT_MAX_AMOUNT")).isZero();
			assertThat(answer.limitations()).anyMatch(l -> l.contains("지금 그대로도"));
			assertThat(answer.actions()).singleElement().satisfies(a -> assertThat(a.payload().amount()).isNull());
		}

		@Test
		@DisplayName("엔진 수치로 쓴 문장은 통과하고 두 선 그래프가 붙는다")
		void verifiedAnswerWithLimitChart() {
			rising();
			ScriptedNarrator narrator = new ScriptedNarrator(c -> String.format(Locale.US,
					"계산해 보니 매달 %,d원까지는 최소 유지 잔액을 지켜요. 그때 가장 빠듯한 %s 월말 잔액이 %,d원이에요. "
							+ "%,d원만 더 쓰면 %s에 처음 모자라요.",
					value(c, "LIMIT_MAX_AMOUNT"), month(c, "LIMIT_MIN_MONTH_AT_LIMIT"),
					value(c, "LIMIT_MIN_BALANCE_AT_LIMIT"), value(c, "LIMIT_STEP"),
					month(c, "LIMIT_FIRST_SHORT_MONTH_OVER")));

			ChatAnswer answer = ask(new ScriptedPlanner(ToolCode.WHAT_IF_LIMIT, "title", "인건비", "flow",
					"MONTHLY_EXPENSE", "amount", "3000000"), narrator, "월 인건비 얼마까지 늘려도 괜찮아?");

			System.out.println("[WHAT_IF_LIMIT] answer=" + answer.answer());
			assertThat(answer.status()).isEqualTo(AnswerStatus.VERIFIED);
			assertThat(answer.chart().kind()).isEqualTo("AMOUNT_LIMIT");
			assertThat(answer.chart().series()).extracting(s -> s.key()).containsExactly("BASELINE", "PLAN_AT_LIMIT");
			assertThat(answer.chart().months()).hasSize(12);
			assertThat(answer.actions()).singleElement().satisfies(a -> {
				assertThat(a.payload().amount()).isEqualTo(1_040_000L);
				assertThat(a.payload().startMonth()).isEqualTo("2026-03");
			});
			assertThat(answer.limitations()).anyMatch(l -> l.contains("시작 달을 말씀하지 않아"));
		}

		@Test
		@DisplayName("무엇의 한도인지 모르면 되묻는다 — Twin 을 읽지 않는다")
		void asksForWhat() {
			ChatAnswer answer = ask(new ScriptedPlanner(ToolCode.WHAT_IF_LIMIT), new ScriptedNarrator(c -> "x"),
					"얼마까지 괜찮아?");

			assertThat(answer.answer()).contains("어떤 비용의 한도를 볼지");
			assertThat(answer.chart()).isNull();
			assertThat(twins.fetchCount()).isZero();
		}

		@Test
		@DisplayName("들어오는 돈에는 한도가 없다고 안내한다")
		void incomeHasNoLimit() {
			ChatAnswer answer = ask(new ScriptedPlanner(ToolCode.WHAT_IF_LIMIT, "title", "배달 매출", "flow",
					"MONTHLY_INCOME"), new ScriptedNarrator(c -> "x"), "배달 매출 얼마까지 늘어도 돼?");

			assertThat(answer.answer()).contains("한도가 없어요");
			assertThat(twins.fetchCount()).isZero();
			assertThat(answer.actions()).isEmpty();
		}

		@Test
		@DisplayName("카드 이름은 사장님 말로 — '인건비' 를 물었는데 기본 이름 '매달 더 쓰는 돈' 이 오면 '인건비 증가'")
		void titleFromOwnerWords() {
			rising();
			ChatAnswer answer = ask(new ScriptedPlanner(ToolCode.WHAT_IF_LIMIT, "title", "매달 더 쓰는 돈", "flow",
					"MONTHLY_EXPENSE"), null, "월 인건비 얼마까지 늘려도 괜찮아?");

			assertThat(answer.actions()).singleElement()
					.satisfies(a -> assertThat(a.payload().title()).isEqualTo("인건비 증가"));
			assertThat(answer.followUpQuestions()).first().isEqualTo("인건비 증가는 언제 시작하는 게 제일 좋아?");
		}

		@Test
		@DisplayName("무엇인지 전혀 말하지 않았으면 기본 이름을 그대로 쓴다")
		void defaultTitleWhenNothingSaid() {
			rising();
			ChatAnswer answer = ask(new ScriptedPlanner(ToolCode.WHAT_IF_LIMIT, "title", "매달 더 쓰는 돈", "flow",
					"MONTHLY_EXPENSE"), null, "매달 얼마까지 더 써도 괜찮아?");

			assertThat(answer.actions()).singleElement()
					.satisfies(a -> assertThat(a.payload().title()).isEqualTo("매달 더 쓰는 돈"));
		}

		@Test
		@DisplayName("달은 '2027년 2월' 로 라벨에 싣고, 이어서 물어보기는 계산할 수 있는 질문만")
		void monthLabelAndFollowUps() {
			rising();
			ChatAnswer answer = ask(new ScriptedPlanner(ToolCode.WHAT_IF_LIMIT, "title", "인건비", "flow",
					"MONTHLY_EXPENSE"), null, "월 인건비 얼마까지 늘려도 괜찮아?");

			assertThat(answer.metrics()).filteredOn(m -> m.code().equals("LIMIT_MIN_BALANCE_AT_LIMIT")).singleElement()
					.satisfies(m -> assertThat(m.label()).contains("(2027년 2월)").doesNotContain("2027-02"));
			// 시작 달을 말하지 않았으니 "다음 달부터" 로 이어 물을 수 있다. 한도 금액은 질문에 넣지 않는다.
			assertThat(answer.followUpQuestions())
					.containsExactly("인건비는 언제 시작하는 게 제일 좋아?", "다음 달부터 하면 매달 얼마까지 괜찮아?")
					.noneMatch(q -> q.matches(".*\\d.*"));
		}
	}
}
