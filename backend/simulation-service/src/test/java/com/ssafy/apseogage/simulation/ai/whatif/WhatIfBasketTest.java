package com.ssafy.apseogage.simulation.ai.whatif;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.ssafy.apseogage.simulation.ai.chat.application.AnswerPlanner;
import com.ssafy.apseogage.simulation.ai.chat.application.CapabilityResolver;
import com.ssafy.apseogage.simulation.ai.chat.application.ChatAnswerService;
import com.ssafy.apseogage.simulation.ai.chat.application.ChatMetricAssembler;
import com.ssafy.apseogage.simulation.ai.chat.application.ConversationalAnswerComposer;
import com.ssafy.apseogage.simulation.ai.chat.application.ConversationalAnswerGuard;
import com.ssafy.apseogage.simulation.ai.chat.application.ResponseBudget;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatAnswer;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatIntent;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatQuestion;
import com.ssafy.apseogage.simulation.ai.chat.presentation.ChatAnswerResponse;
import com.ssafy.apseogage.simulation.ai.summary.application.FigureExtractor;
import com.ssafy.apseogage.simulation.ai.summary.application.SafetyPolicyGuard;
import com.ssafy.apseogage.simulation.ai.summary.application.SummaryVerifier;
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
import com.ssafy.apseogage.simulation.ai.whatif.domain.CollectedPlan;
import com.ssafy.apseogage.simulation.ai.whatif.infrastructure.WhatIfSimulateTool;
import com.ssafy.apseogage.simulation.baseline.application.BaselineCalculationService;
import com.ssafy.apseogage.simulation.card.application.CardStorageService;
import com.ssafy.apseogage.simulation.card.application.EphemeralPlanPreview;
import com.ssafy.apseogage.simulation.card.application.EphemeralPlanPreview.PlanCard;
import com.ssafy.apseogage.simulation.card.infrastructure.StaticCardPresetCatalog;
import com.ssafy.apseogage.simulation.run.support.StubTwinSnapshotPort;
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
 * 챗봇 계획 바구니 — 여러 계획을 함께 가정 계산 (Spec 2026-09-27-chat-plan-basket).
 *
 * <p>{@link WhatIfChatAnswerTest} 와 같은 배선이다 — 플래너만 스크립트, 가드·Tool Gateway·Engine 은 진짜.
 * 문장 생성은 끈다(UNAVAILABLE) — 그래프·버튼·모은 조건·지표는 판정과 무관하게 붙는다.
 * Twin 은 결정론 고정값({@link StubTwinSnapshotPort}, 2026-03 ~ 2027-02).
 */
class WhatIfBasketTest {

	private static final long TWIN_VERSION = 18L;
	private static final CardStorageService.Scope SCOPE = new CardStorageService.Scope(10L, 20L, 30L);
	private static final JsonMapper JSON = JsonMapper.builder().build();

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

	private static AnswerPlanner planner(Map<String, String> params) {
		return (question, tools) -> new AnswerPlanner.Plan(
				List.of(ToolCallRequest.of(ToolCode.WHAT_IF_SIMULATE, params)), false, ChatIntent.DATA);
	}

	/** 플래너가 {@code items} 에 넣을 JSON 배열. 원소는 이름·값 쌍. */
	@SafeVarargs
	private static Map<String, String> items(Map<String, Object>... elements) {
		return Map.of("items", JSON.writeValueAsString(List.of(elements)));
	}

	private static Map<String, Object> item(Object... pairs) {
		Map<String, Object> out = new LinkedHashMap<>();
		for (int i = 0; i < pairs.length; i += 2) out.put((String) pairs[i], pairs[i + 1]);
		return out;
	}

	private ChatAnswer ask(Map<String, String> params, String question, String... userHistory) {
		FigureExtractor figures = new FigureExtractor();
		ConversationalAnswerComposer composer = new ConversationalAnswerComposer(
				new CapabilityResolver(new ToolRegistry(List.of())), Optional.empty(),
				new ConversationalAnswerGuard(figures), new SafetyPolicyGuard());
		ChatAnswerService service = new ChatAnswerService(Optional.of(planner(params)), Optional.empty(), executor,
				new ChatMetricAssembler(), new SummaryVerifier(figures), new SafetyPolicyGuard(), composer, figures);
		List<ChatQuestion.Turn> turns = new ArrayList<>();
		for (String h : userHistory) turns.add(new ChatQuestion.Turn(ChatQuestion.Role.USER, h));
		return service.answer(context(), ChatQuestion.of(question, null, false, turns), ResponseBudget.start());
	}

	private static final Map<String, Object> PART_TIMER =
			item("presetId", "hire-part-timer", "amount", "1200000", "startMonth", "2026-05");
	private static final Map<String, Object> COFFEE =
			item("presetId", "buy-coffee-machine", "amount", 5000000, "startMonth", "2026-06");
	private static final String BOTH = "5월부터 월 120만원에 알바 뽑고 6월에 500만원짜리 커피머신도 같이 사면?";

	@Test
	@DisplayName("두 계획을 함께 계산한다 — 그래프 PLAN 은 두 카드를 한 번에 계산한 Engine 값, 버튼·모은 조건은 계획마다")
	void computesTwoTogether() {
		ChatAnswer answer = ask(items(PART_TIMER, COFFEE), BOTH);

		// 같은 Snapshot 에 두 카드를 한 번에 얹은 Engine 값과 같다.
		EphemeralPlanPreview.PresetShape partTimer = engine.preset("hire-part-timer").orElseThrow();
		EphemeralPlanPreview.PresetShape coffee = engine.preset("buy-coffee-machine").orElseThrow();
		EphemeralPlanPreview.Result direct = engine.compute(engine.snapshot(SCOPE, TWIN_VERSION, "req"), List.of(
				new PlanCard("hire-part-timer", partTimer.title(), partTimer.shape(), 1_200_000L, YearMonth.of(2026, 5), null),
				new PlanCard("buy-coffee-machine", coffee.title(), coffee.shape(), 5_000_000L, YearMonth.of(2026, 6), null)));
		assertThat(answer.chart()).isNotNull();
		assertThat(answer.chart().series()).extracting(s -> s.label()).containsExactly("지금 그대로", "계획 2개 함께");
		assertThat(answer.chart().series().get(0).values()).isEqualTo(direct.baseline());
		assertThat(answer.chart().series().get(1).values()).isEqualTo(direct.plan());

		// 합친 결과 지표 + 계획마다 금액. 합친 금액 지표(WHAT_IF_AMOUNT)는 없다.
		assertThat(metric(answer, "WHAT_IF_ITEM_1_AMOUNT")).isEqualTo(1_200_000L);
		assertThat(metric(answer, "WHAT_IF_ITEM_2_AMOUNT")).isEqualTo(5_000_000L);
		assertThat(label(answer, "WHAT_IF_ITEM_1_AMOUNT")).isEqualTo("「알바 채용」 한 달 금액");
		assertThat(label(answer, "WHAT_IF_ITEM_2_AMOUNT")).isEqualTo("「장비 구매」 금액");
		assertThat(answer.metrics()).noneMatch(m -> m.code().equals("WHAT_IF_AMOUNT"));
		assertThat(metric(answer, "WHAT_IF_ENDING_GAP"))
				.isEqualTo(direct.baselineRisk().endingBalance() - direct.planRisk().endingBalance());
		// 가장 빠듯한 달은 가장 먼저 시작하는 계획(2026-05)부터 본다.
		long minFromMay = Long.MAX_VALUE;
		for (int i = 0; i < direct.months().size(); i++) {
			if (!direct.months().get(i).isBefore(YearMonth.of(2026, 5))) {
				minFromMay = Math.min(minFromMay, direct.plan().get(i));
			}
		}
		assertThat(metric(answer, "WHAT_IF_PLAN_MIN_BALANCE")).isEqualTo(minFromMay);
		assertThat(answer.limitations()).anyMatch(l -> l.startsWith("알바 채용은 기간을 말씀하지 않아 2026년 5월부터"));
		assertThat(answer.limitations()).anyMatch(l -> l.contains("시작 달 찾기·한도 찾기는 계획 하나씩만"));
		assertThat(answer.sources()).singleElement()
				.satisfies(s -> assertThat(s.label()).contains("계획 2개를 함께"));

		// 버튼 — 최상위는 첫 계획, items 는 전부.
		assertThat(answer.actions()).singleElement().satisfies(action -> {
			assertThat(action.payload().presetId()).isEqualTo("hire-part-timer");
			assertThat(action.payload().items()).containsExactly(
					new AnswerAction.Item("hire-part-timer", "알바 채용", 1_200_000L, "2026-05", 10),
					new AnswerAction.Item("buy-coffee-machine", "장비 구매", 5_000_000L, "2026-06", 1));
		});
		// 모은 조건 — 최상위는 초점(빠진 게 없으니 마지막), 가정한 기간은 비운다.
		assertThat(answer.collect()).isNotNull().satisfies(c -> {
			assertThat(c.title()).isEqualTo("장비 구매");
			assertThat(c.missing()).isEmpty();
			assertThat(c.items()).containsExactly(
					new CollectedPlan.Item("알바 채용", "hire-part-timer", 1_200_000L, "2026-05", null, List.of()),
					new CollectedPlan.Item("장비 구매", "buy-coffee-machine", 5_000_000L, "2026-06", 1, List.of()));
		});
		// 1 질문 = 1 Twin Snapshot (위 direct 계산 1회 포함).
		assertThat(twins.fetchCount()).isEqualTo(2);
	}

	@Test
	@DisplayName("둘째 계획의 말하지 않은 금액은 지우고 그 계획의 금액을 묻는다 — 앞선 말의 금액을 이어받지 않는다")
	void asksSecondPlanAmount() {
		ChatAnswer answer = ask(items(
						item("presetId", "hire-part-timer", "amount", "1200000", "startMonth", "2026-12"),
						item("title", "장비 렌탈", "flow", "MONTHLY_EXPENSE", "amount", "300000", "startMonth", "2026-12")),
				"아 장비 렌탈도 같이", "2026년 12월부터 알바 월 120만원이면?");

		assertThat(answer.answer()).isEqualTo("「장비 렌탈」 계획을 계산하려면 한 달에 드는 금액을 알려 주세요. "
				+ "금액은 짐작해서 넣지 않아요. 예: '월 ○○만원이면?'");
		assertThat(answer.chart()).isNull();
		assertThat(answer.actions()).isEmpty();
		assertThat(twins.fetchCount()).isZero();
		assertThat(answer.collect()).isNotNull().satisfies(c -> {
			assertThat(c.title()).as("초점은 빠진 게 있는 첫 계획").isEqualTo("장비 렌탈");
			assertThat(c.amount()).isNull();
			assertThat(c.missing()).containsExactly("AMOUNT");
			assertThat(c.items()).containsExactly(
					new CollectedPlan.Item("알바 채용", "hire-part-timer", 1_200_000L, "2026-12", null, List.of()),
					new CollectedPlan.Item("장비 렌탈", "rent-equipment", null, "2026-12", null, List.of("AMOUNT")));
		});

		// 다음 턴에 금액을 말하면 두 계획을 합쳐 계산한다.
		ChatAnswer next = ask(items(
						item("presetId", "hire-part-timer", "amount", "1200000", "startMonth", "2026-12"),
						item("title", "장비 렌탈", "flow", "MONTHLY_EXPENSE", "amount", "300000", "startMonth", "2026-12")),
				"월 30만원", "2026년 12월부터 알바 월 120만원이면?", "아 장비 렌탈도 같이");
		assertThat(next.chart()).isNotNull();
		assertThat(next.chart().series().get(1).label()).isEqualTo("계획 2개 함께");
		assertThat(metric(next, "WHAT_IF_ITEM_2_AMOUNT")).isEqualTo(300_000L);
		assertThat(next.collect().items()).hasSize(2).allSatisfy(i -> assertThat(i.missing()).isEmpty());
	}

	@Test
	@DisplayName("여러 계획이면 빠진 시작 달도 이어받지 않고 그 계획의 시작 달을 묻는다")
	void doesNotCarryOverForMany() {
		ChatAnswer answer = ask(items(
						item("presetId", "hire-part-timer", "amount", "1200000", "startMonth", "2026-12"),
						item("title", "장비 렌탈", "flow", "MONTHLY_EXPENSE", "amount", "300000")),
				"장비 렌탈 월 30만원도 같이", "2026년 12월부터 알바 월 120만원이면?");

		assertThat(answer.answer())
				.isEqualTo("「장비 렌탈」 계획을 계산하려면 시작하는 달을 알려 주세요. 예: '12월부터라면?'");
		assertThat(answer.collect().items().get(1).missing()).containsExactly("START_MONTH");
		assertThat(answer.collect().items().get(1).amount()).isEqualTo(300_000L);
	}

	@Test
	@DisplayName("한 번에 5개까지 — 6개면 앞 5개만 함께 계산하고 한계로 밝힌다")
	void atMostFive() {
		List<Map<String, Object>> six = new ArrayList<>();
		for (int m = 4; m <= 9; m++) {
			six.add(item("title", "계획" + (char) ('가' + m), "flow", "MONTHLY_EXPENSE", "amount", "100000",
					"startMonth", "2026-0" + m));
		}
		@SuppressWarnings("unchecked")
		Map<String, Object>[] array = six.toArray(new Map[0]);
		ChatAnswer answer = ask(items(array), "4월, 5월, 6월, 7월, 8월, 9월에 월 10만원짜리 계획을 하나씩 더하면?");

		assertThat(answer.chart()).isNotNull();
		assertThat(answer.chart().series().get(1).label()).isEqualTo("계획 5개 함께");
		assertThat(answer.collect().items()).hasSize(5);
		assertThat(answer.actions().get(0).payload().items()).hasSize(5);
		assertThat(answer.limitations()).anyMatch(l -> l.startsWith("한 번에 5개까지 계산해요"));
		assertThat(answer.metrics()).anyMatch(m -> m.code().equals("WHAT_IF_ITEM_5_AMOUNT"))
				.noneMatch(m -> m.code().equals("WHAT_IF_ITEM_6_AMOUNT"));
	}

	@Test
	@DisplayName("비율 카드가 섞이면 나머지만 계산하지 않고 비율 카드 안내로 돌아간다")
	void unsupportedElementFallsBack() {
		ChatAnswer answer = ask(items(PART_TIMER, item("presetId", "raise-price", "startMonth", "2026-05")),
				"5월부터 월 120만원에 알바 뽑고 가격도 올리면?");

		assertThat(answer.answer()).contains("「가격 인상」").contains("비율");
		assertThat(answer.chart()).isNull();
		assertThat(answer.metrics()).isEmpty();
		assertThat(twins.fetchCount()).isZero();
		assertThat(answer.actions()).singleElement().satisfies(action -> {
			assertThat(action.payload().presetId()).isEqualTo("hire-part-timer");
			assertThat(action.payload().items()).extracting(AnswerAction.Item::presetId)
					.containsExactly("hire-part-timer", "raise-price");
		});
	}

	@Test
	@DisplayName("원소 하나짜리 items 는 단일 파라미터와 응답이 같다 — 이어받기도 같다(알바 3연타 회귀)")
	void oneItemEqualsLegacy() {
		String[] history = {"2026년 12월에 알바 한 명 더 뽑으면 어때?"};
		ChatAnswer legacy = ask(Map.of("presetId", "hire-part-timer", "amount", "1200000"), "월 120만원이면?", history);
		twins.reset();
		twins.completeBaseline();
		ChatAnswer oneItem = ask(items(item("presetId", "hire-part-timer", "amount", "1200000")), "월 120만원이면?",
				history);

		JsonNode a = JSON.valueToTree(ChatAnswerResponse.from(legacy, 0L));
		JsonNode b = JSON.valueToTree(ChatAnswerResponse.from(oneItem, 0L));
		assertThat(b).isEqualTo(a);
		// 한 계획의 응답 모양 — 예전 필드 그대로, items 는 최상위와 같은 원소 하나.
		assertThat(a.path("chart").path("series").get(1).path("label").asText()).isEqualTo("이 계획");
		assertThat(a.path("collect").path("startMonth").asText()).isEqualTo("2026-12");
		assertThat(a.path("collect").path("items")).hasSize(1);
		assertThat(a.path("collect").path("items").get(0).path("amount").asLong()).isEqualTo(1_200_000L);
		assertThat(a.path("actions").get(0).path("payload").path("items")).hasSize(1);
		assertThat(a.path("actions").get(0).path("payload").path("items").get(0).path("startMonth").asText())
				.isEqualTo("2026-12");
		assertThat(legacy.metrics()).anyMatch(m -> m.code().equals("WHAT_IF_AMOUNT"))
				.noneMatch(m -> m.code().startsWith("WHAT_IF_ITEM_"));
	}

	@Test
	@DisplayName("응답 본문에 collect.items·actions[].payload.items 가 계약 모양으로 실린다")
	void wireShape() {
		JsonNode json = JSON.valueToTree(ChatAnswerResponse.from(ask(items(PART_TIMER, COFFEE), BOTH), 0L));

		JsonNode collect = json.path("collect");
		assertThat(collect.path("tool").asText()).isEqualTo("WHAT_IF_SIMULATE");
		assertThat(collect.path("items")).hasSize(2);
		assertThat(collect.path("items").get(0).path("title").asText()).isEqualTo("알바 채용");
		assertThat(collect.path("items").get(0).has("missing")).isTrue();
		assertThat(collect.path("items").get(0).has("durationMonths")).isTrue();
		JsonNode payload = json.path("actions").get(0).path("payload");
		assertThat(payload.path("presetId").asText()).isEqualTo("hire-part-timer");
		assertThat(payload.path("items")).hasSize(2);
		assertThat(payload.path("items").get(1).path("presetId").asText()).isEqualTo("buy-coffee-machine");
		assertThat(payload.path("items").get(1).path("amount").asLong()).isEqualTo(5_000_000L);
		assertThat(json.path("chart").path("series").get(1).path("label").asText()).isEqualTo("계획 2개 함께");
	}

	private static long metric(ChatAnswer answer, String code) {
		return answer.metrics().stream().filter(m -> m.code().equals(code)).findFirst().orElseThrow()
				.value().longValueExact();
	}

	private static String label(ChatAnswer answer, String code) {
		return answer.metrics().stream().filter(m -> m.code().equals(code)).findFirst().orElseThrow().label();
	}
}
