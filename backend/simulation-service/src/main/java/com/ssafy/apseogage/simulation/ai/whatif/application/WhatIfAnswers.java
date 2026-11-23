package com.ssafy.apseogage.simulation.ai.whatif.application;

import com.ssafy.apseogage.simulation.ai.chat.application.AnswerPlanner;
import com.ssafy.apseogage.simulation.ai.chat.domain.AnswerSource;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatAnswer;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatQuestion;
import com.ssafy.apseogage.simulation.ai.summary.application.FigureExtractor;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryTimepoint;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.SourceType;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolBasis;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCallRequest;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolResult;
import com.ssafy.apseogage.simulation.ai.whatif.domain.AnswerAction;
import com.ssafy.apseogage.simulation.ai.whatif.domain.BalanceChart;
import com.ssafy.apseogage.simulation.ai.whatif.domain.CollectedPlan;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 챗봇 답변 파이프라인에 "말로 하는 시뮬레이션"을 끼우는 자리 (Spec 2026-09-26-ai-chat-demo-upgrade §E).
 *
 * <p>{@code ChatAnswerService} 는 이 클래스를 네 번 부른다 — 계획을 거른 뒤({@link #screen}), 조회 뒤
 * 되물을지({@link #clarification}), 수치 조립({@link #assemble}), 마지막에 그래프·버튼({@link #attach}).
 * 가정 계산의 규칙을 여기 모아 두어 공용 파이프라인은 호출 한 줄씩만 갖는다.
 *
 * <p><b>숫자는 전부 Engine 결과다.</b> 지표·시점·그래프는 {@code WhatIfSimulateTool} payload 에서만
 * 만든다. LLM 은 이 지표로 문장만 쓰고, 문장은 {@code SummaryVerifier} 가 대조한다.
 */
public final class WhatIfAnswers {

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	static final String NOT_SAVED =
			"챗봇의 가정 계산은 저장되지 않습니다. 계획으로 남기려면 시뮬레이션에서 직접 추가해 저장해 주세요.";
	static final String MONTH_END_ONLY =
			"월말 잔액 기준으로 계산했습니다. 달 중간의 일시적인 부족은 보이지 않을 수 있습니다.";
	static final String RESERVE_UNKNOWN =
			"최소 유지 잔액 정보를 찾지 못해 최소 유지 잔액과는 비교하지 않았습니다.";
	static final String TOGETHER_ONLY_HERE =
			"여러 계획을 함께 계산했습니다. 시작 달 찾기·한도 찾기는 계획 하나씩만 계산해요.";
	static final String MAX_ITEMS_REACHED =
			"한 번에 " + WhatIfToolSpec.MAX_ITEMS + "개까지 계산해요. 앞의 계획 " + WhatIfToolSpec.MAX_ITEMS
					+ "개만 함께 계산했습니다.";

	private final WhatIfDraftGuard guard;
	private final WhatIfCarryOver carryOver;

	public WhatIfAnswers(FigureExtractor figures) {
		this.guard = new WhatIfDraftGuard(figures);
		this.carryOver = new WhatIfCarryOver(guard, figures);
	}

	// ── 1. 계획 거르기 ─────────────────────────────────────────

	/**
	 * 가정 계산 호출의 파라미터에서 사장님이 말하지 않은 금액·시작 월·기간을 지우고, 빠진 값은 사장님이 앞서
	 * 한 말에서 채운 뒤 다시 거른다 (Spec 2026-09-26-chat-demo-polish-2 1).
	 */
	public AnswerPlanner.Plan screen(AnswerPlanner.Plan plan, ChatQuestion question) {
		return screen(plan, question, YearMonth.now(KST));
	}

	AnswerPlanner.Plan screen(AnswerPlanner.Plan plan, ChatQuestion question, YearMonth today) {
		if (plan.toolCalls().stream().noneMatch(c -> isWhatIf(c.toolCode()))) {
			return plan;
		}
		// 이번 질문이 맨 앞, 앞선 질문은 최근 것부터 — 이어받기는 가장 최근 말이 이긴다.
		List<String> previous = question.history().stream()
				.filter(turn -> turn.role() == ChatQuestion.Role.USER)
				.map(ChatQuestion.Turn::content)
				.toList();
		List<String> utterances = new ArrayList<>();
		utterances.add(question.content());
		for (int i = previous.size() - 1; i >= 0; i--) {
			utterances.add(previous.get(i));
		}

		List<ToolCallRequest> calls = plan.toolCalls().stream()
				.map(call -> {
					if (!isWhatIf(call.toolCode())) {
						return call;
					}
					// 함께 계산할 계획이 둘 이상이면 원소마다 거르기만 한다 (Spec 2026-09-27-chat-plan-basket).
					// 빠진 값은 이어받지 않는다 — 앞선 말의 값이 어느 계획 것인지 결정적으로 가릴 수 없어 되묻는다.
					List<Map<String, String>> items = call.toolCode() == ToolCode.WHAT_IF_SIMULATE
							? WhatIfItems.parse(call.parameters().get(WhatIfToolSpec.ITEMS)) : List.of();
					if (call.toolCode() == ToolCode.WHAT_IF_SIMULATE && items.size() <= 1) {
						items = WhatIfBasket.merge(items.size() == 1 ? items.get(0) : call.parameters(),
								question.plan(), question.content());
					}
					if (items.size() > 1) {
						// 상한+1 개까지 넘긴다 — Tool 이 상한을 넘었는지 알고 한계를 밝힌다.
						List<Map<String, String>> screenedItems = items.stream()
								.limit(WhatIfToolSpec.MAX_ITEMS + 1L)
								.map(item -> guard.screen(item, utterances, today))
								.toList();
						return new ToolCallRequest(call.toolCode(),
								Map.of(WhatIfToolSpec.ITEMS, WhatIfItems.format(screenedItems)), call.expectedBasis());
					}
					// 계획 하나면 예전 단일 파라미터와 같다 — 이어받기도 그대로다.
					Map<String, String> draft = items.size() == 1 ? items.get(0) : call.parameters();
					Map<String, String> screened = guard.screen(draft, utterances, today);
					Map<String, String> filled = carryOver.fill(call.toolCode(), screened, utterances, today);
					return new ToolCallRequest(call.toolCode(), guard.screen(filled, utterances, today),
							call.expectedBasis());
				})
				.toList();
		return new AnswerPlanner.Plan(calls, plan.answerableWithoutTools(), plan.intent());
	}

	// ── 2. 되묻기 ──────────────────────────────────────────────

	/**
	 * 계산하지 못한 가정 계산이면 <b>서버가 만든</b> 되묻기 답변. 계산했거나 가정 질문이 아니면 비어 있다.
	 *
	 * <p>문장은 LLM 이 쓰지 않는다 — 무엇이 빠졌는지는 서버가 안다. 숫자 없이 사장님이 말한 계획 이름과
	 * 빠진 항목만 말한다. 금액을 짐작해 채우지 않는다 (FR-AI-002).
	 */
	public Optional<ChatAnswer> clarification(List<ToolResult> results, ToolBasis basis) {
		ToolResult found = result(results);
		Map<String, Object> payload = found == null ? null : found.payload();
		if (payload == null || "COMPUTED".equals(payload.get("status"))) {
			return Optional.empty();
		}
		String text = switch (String.valueOf(payload.get("status"))) {
			case "NEEDS_INPUT" -> found.toolCode() == ToolCode.WHAT_IF_LIMIT
					? WhatIfExploreAnswers.LIMIT_NEEDS_WHAT : askFor(payload);
			case "NOT_AN_EXPENSE" -> WhatIfExploreAnswers.NOT_AN_EXPENSE;
			case "UNSUPPORTED" -> "「" + payload.get("title") + "」처럼 비율로 계산하는 계획은 챗봇에서 아직 계산하지 못해요. "
					+ "시뮬레이션에서 직접 넣어 보세요.";
			case "OUT_OF_RANGE" -> "지금 계산할 수 있는 기간은 " + korean(payload.get("baseMonth")) + "부터 "
					+ korean(payload.get("lastMonth")) + "까지예요. 그 안의 달로 다시 알려 주세요.";
			case "TWIN_NOT_READY" -> "가게 분석이 아직 끝나지 않아 계산할 수 없어요. 분석을 먼저 완료해 주세요.";
			default -> "이 계획은 아직 시뮬레이션을 실행하기 전이에요. 아래 버튼으로 조건을 넣고 직접 돌려보세요.";
		};
		ChatAnswer answer = ChatAnswer.conversational(text, basis, List.of());
		// 되묻기 턴에도 지금까지 모은 조건을 싣는다 (Spec 2026-09-27-chat-agent-and-area-insights).
		String status = String.valueOf(payload.get("status"));
		if ("NEEDS_INPUT".equals(status)) {
			answer = answer.withCollect(collect(found.toolCode(), payload));
		}
		// 되묻기(계산 안 함)에는 시뮬레이션 열기 버튼을 붙이지 않는다 (Spec 2026-09-26-chat-demo-polish-2 8).
		// 챗봇이 계산하지 못해 시뮬레이션으로 안내하는 답변(비율 카드·계산 불가)에만 남긴다.
		return Optional.of("UNSUPPORTED".equals(status) || "NOT_COMPUTABLE".equals(status)
				? answer.withWhatIf(null, List.of(action(payload))) : answer);
	}

	/**
	 * 빠진 항목만 묻는다 — 시작 달만 빠졌는데 금액 이야기를 덧붙이지 않는다 (Spec 2026-09-26-chat-demo-polish-2 1).
	 * 여러 개가 빠졌으면 한 번에 하나씩, WHAT → AMOUNT → START_MONTH 순서로 묻는다 (Spec 2026-09-27-chat-agent-and-area-insights).
	 */
	static String askFor(Map<String, Object> payload) {
		@SuppressWarnings("unchecked")
		List<String> missing = (List<String>) payload.getOrDefault("missing", List.of());
		if (missing.contains("WHAT")) {
			return "어떤 계획인지 조금 더 알려 주세요. '알바 한 명 더 뽑으면?', '커피머신을 사면?'처럼 물어봐 주세요.";
		}
		boolean recurring = Boolean.TRUE.equals(payload.get("recurring"));
		boolean amount = missing.contains("AMOUNT");
		String prefix = "「" + payload.get("title") + "」 계획을 계산하려면 ";
		String cost = recurring ? "한 달에 드는 금액" : "드는 금액";
		if (amount) {
			return prefix + cost + "을 알려 주세요. 금액은 짐작해서 넣지 않아요. 예: '"
					+ (recurring ? "월 ○○만원이면?" : "○○만원이면?") + "'";
		}
		return prefix + "시작하는 달을 알려 주세요. 예: '" + (recurring ? "12월부터라면?" : "12월에 한다면?") + "'";
	}

	// ── 3. 수치 조립 ───────────────────────────────────────────

	/**
	 * 조립 결과.
	 *
	 * @param limitations Backend 가 판정한 사실. AI 문구와 섞지 않는다
	 */
	public record Assembly(List<SummaryMetric> metrics, List<SummaryTimepoint> timepoints,
			AnswerSource source, List<String> limitations) {
	}

	/** 가정 계산 계열 Tool 인가 — 단건·최적 시작 달·한도 찾기 (Spec 2026-09-26-chat-explore-tools). */
	public static boolean isWhatIf(ToolCode tool) {
		return tool == ToolCode.WHAT_IF_SIMULATE || tool == ToolCode.WHAT_IF_BEST_START || tool == ToolCode.WHAT_IF_LIMIT;
	}

	/** 도구 종류에 맞게 조립한다. 계산하지 않았으면 {@code null}. */
	public static Assembly assemble(ToolCode tool, Map<String, Object> payload, String sourceId) {
		return tool == ToolCode.WHAT_IF_SIMULATE ? assemble(payload, sourceId)
				: WhatIfExploreAnswers.assemble(tool, payload, sourceId);
	}

	/** 계산된 payload → 확정 수치·시점. 계산하지 않았으면 {@code null}. */
	public static Assembly assemble(Map<String, Object> payload, String sourceId) {
		if (!"COMPUTED".equals(payload.get("status"))) {
			return null;
		}
		YearMonth base = YearMonth.parse(String.valueOf(payload.get("baseMonth")));
		YearMonth last = YearMonth.parse(String.valueOf(payload.get("lastMonth")));
		LocalDate from = base.atDay(1);
		LocalDate to = last.atEndOfMonth();
		Map<?, ?> plan = (Map<?, ?>) payload.get("planRisk");
		Map<?, ?> baseline = (Map<?, ?>) payload.get("baselineRisk");
		Long reserve = number(payload.get("reserve"));
		boolean recurring = Boolean.TRUE.equals(payload.get("recurring"));
		// 계획 여럿을 함께 계산했는가 (Spec 2026-09-27-chat-plan-basket). 하나면 아래 지표는 예전과 같다.
		List<Map<?, ?>> items = items(payload);
		boolean together = items.size() > 1;

		Tightest tightest = tightest(payload, plan);
		String tightMonth = korean(tightest.month());
		LocalDate tightFrom = tightest.month().atDay(1);
		LocalDate tightTo = tightest.month().atEndOfMonth();

		List<SummaryMetric> metrics = new ArrayList<>();
		if (!together) {
			metrics.add(SummaryMetric.money("WHAT_IF_AMOUNT", recurring ? "이 계획의 한 달 금액" : "이 계획의 금액",
					number(payload.get("amount")), from, to));
		} else {
			// 계획마다 금액 — 사장님이 어느 계획에 얼마를 넣었는지 확인할 수 있게 한다. 합치지 않는다.
			for (int i = 0; i < items.size(); i++) {
				Map<?, ?> item = items.get(i);
				metrics.add(SummaryMetric.money("WHAT_IF_ITEM_" + (i + 1) + "_AMOUNT",
						"「" + item.get("title") + "」 " + (Boolean.TRUE.equals(item.get("recurring")) ? "한 달 금액" : "금액"),
						number(item.get("amount")), from, to));
			}
		}
		long planMin = tightest.plan();
		metrics.add(SummaryMetric.money("WHAT_IF_PLAN_MIN_BALANCE",
				"이 계획을 시작한 뒤 가장 빠듯한 달(" + tightMonth + ") 월말 잔액", planMin, tightFrom, tightTo));
		if (tightest.baseline() != null) {
			// 같은 달의 "지금 그대로" 와 차이. 차이는 부호 없이 싣고 방향을 이름에 담는다 — ENDING_GAP 과 같다.
			metrics.add(SummaryMetric.money("WHAT_IF_BASELINE_SAME_MONTH_BALANCE",
					"지금 그대로면 같은 달(" + tightMonth + ") 월말 잔액", tightest.baseline(), tightFrom, tightTo));
			long diff = planMin - tightest.baseline();
			if (diff != 0) {
				metrics.add(SummaryMetric.money("WHAT_IF_TIGHTEST_MONTH_GAP",
						"가장 빠듯한 달(" + tightMonth + ")에 지금 그대로보다 " + (diff < 0 ? "적은 돈" : "많은 돈"),
						Math.abs(diff), tightFrom, tightTo));
			}
		}
		metrics.add(SummaryMetric.money("WHAT_IF_BASELINE_MIN_BALANCE", "지금 그대로면 가장 낮은 월말 잔액",
				number(baseline.get("minimumBalance")), from, to));
		long planEnd = number(plan.get("endingBalance"));
		long baseEnd = number(baseline.get("endingBalance"));
		metrics.add(SummaryMetric.money("WHAT_IF_PLAN_ENDING_BALANCE", "이 계획대로면 1년 뒤(마지막 달) 월말 잔액", planEnd, from, to));
		metrics.add(SummaryMetric.money("WHAT_IF_BASELINE_ENDING_BALANCE", "지금 그대로면 1년 뒤(마지막 달) 월말 잔액",
				baseEnd, from, to));
		// 차이는 부호 없이 싣고 방향을 이름에 담는다. "900만원 적게 남아요" 의 900만원이 그대로 대조되게 한다.
		long gap = planEnd - baseEnd;
		metrics.add(SummaryMetric.money("WHAT_IF_ENDING_GAP",
				gap < 0 ? "1년 뒤 지금 그대로보다 적게 남는 돈" : "1년 뒤 지금 그대로보다 더 남는 돈",
				Math.abs(gap), from, to));
		if (reserve != null) {
			metrics.add(SummaryMetric.money("WHAT_IF_RESERVE", "최소 유지 잔액", reserve, from, to));
			long margin = planMin - reserve;
			metrics.add(SummaryMetric.money("WHAT_IF_RESERVE_MARGIN",
					margin >= 0 ? "가장 빠듯한 달에도 최소 유지 잔액보다 여유 있는 돈"
							: "가장 빠듯한 달에 최소 유지 잔액보다 모자라는 돈",
					Math.abs(margin), from, to));
		}

		List<SummaryTimepoint> timepoints = new ArrayList<>();
		timepoints.add(new SummaryTimepoint("WHAT_IF_START_MONTH",
				together ? "가장 먼저 시작하는 계획의 시작 달" : "계획 시작 달", monthStart(planStart(payload))));
		timepoints.add(new SummaryTimepoint("WHAT_IF_PLAN_MIN_MONTH", "이 계획을 시작한 뒤 가장 빠듯한 달", tightFrom));
		timepoints.add(new SummaryTimepoint("WHAT_IF_BASELINE_MIN_MONTH", "지금 그대로면 가장 빠듯한 달",
				monthStart(baseline.get("minimumMonth"))));
		timepoints.add(new SummaryTimepoint("WHAT_IF_PLAN_FIRST_CASH_GAP", "이 계획대로면 처음 잔액이 마이너스가 되는 달",
				monthStart(plan.get("firstCashGapMonth"))));
		if (reserve != null) {
			timepoints.add(new SummaryTimepoint("WHAT_IF_PLAN_FIRST_RESERVE_BREACH",
					"이 계획대로면 처음 최소 유지 잔액보다 낮아지는 달", monthStart(plan.get("firstReserveBreachMonth"))));
		}

		List<String> limitations = new ArrayList<>(List.of(NOT_SAVED, MONTH_END_ONLY));
		if (!together && Boolean.TRUE.equals(payload.get("durationAssumed"))) {
			limitations.add("기간을 말씀하지 않아 " + korean(payload.get("startMonth")) + "부터 계산 기간 끝("
					+ korean(payload.get("lastMonth")) + ")까지 계속된다고 보고 계산했습니다.");
		}
		if (together) {
			for (Map<?, ?> item : items) {
				if (Boolean.TRUE.equals(item.get("durationAssumed"))) {
					limitations.add(subject(item.get("title")) + " 기간을 말씀하지 않아 " + korean(item.get("startMonth"))
							+ "부터 계산 기간 끝(" + korean(payload.get("lastMonth")) + ")까지 계속된다고 보고 계산했습니다.");
				}
			}
			limitations.add(TOGETHER_ONLY_HERE);
		}
		if (Boolean.TRUE.equals(payload.get("truncated"))) {
			limitations.add(MAX_ITEMS_REACHED);
		}
		if (reserve == null) {
			limitations.add(RESERVE_UNKNOWN);
		}

		AnswerSource source = new AnswerSource(sourceId, SourceType.STORE,
				together ? "지금 가게 흐름에 계획 " + items.size() + "개를 함께 더한 가정 계산 (저장 안 함)"
						: "지금 가게 흐름에 이 계획을 더한 가정 계산 (저장 안 함)", "FINANCIAL_TWIN", null,
				number(payload.get("twinVersion")), null);
		return new Assembly(List.copyOf(metrics), List.copyOf(timepoints), source, List.copyOf(limitations));
	}

	/** 계획이 시작하는 달. 여럿을 함께 계산했으면 가장 먼저 시작하는 계획의 달이다 (Spec 2026-09-27-chat-plan-basket). */
	private static Object planStart(Map<String, Object> payload) {
		Object together = payload.get("planStartMonth");
		return together != null ? together : payload.get("startMonth");
	}

	/** 함께 계산한 계획마다의 값 ({@code WhatIfSimulateTool} 의 {@code items}). 없으면 빈 목록. */
	private static List<Map<?, ?>> items(Map<String, Object> payload) {
		List<Map<?, ?>> out = new ArrayList<>();
		if (payload.get("items") instanceof List<?> raw) {
			for (Object item : raw) {
				if (item instanceof Map<?, ?> map) {
					out.add(map);
				}
			}
		}
		return out;
	}

	/** 계획 시작 뒤 가장 빠듯한 달과 그 달의 두 월말 잔액. {@code baseline} 은 모르면 {@code null}. */
	record Tightest(YearMonth month, long plan, Long baseline) {
	}

	/**
	 * 계획 시작 달부터 계산 끝까지에서 이 계획의 월말 잔액이 가장 낮은 달 (Spec 2026-09-26-ai-answer-polish 4).
	 *
	 * <p>Engine 의 12개월 최저는 계획 시작 전 달일 수 있다 — 그 달은 계획과 무관하게 지금 그대로와 같다.
	 * "12월부터 알바를 뽑으면 9월이 가장 빠듯해요" 는 참이지만 답이 아니다. 계산하지 않고 Engine 이 낸
	 * 월별 값({@code months}·{@code plan}·{@code baseline}) 중에서 고른다. 같으면 이른 달이다.
	 * 월별 값이 없거나 모양이 어긋나면 Engine 의 12개월 최저를 쓴다 (예전 동작).
	 */
	static Tightest tightest(Map<String, Object> payload, Map<?, ?> planRisk) {
		if (payload.get("months") instanceof List<?> months && payload.get("plan") instanceof List<?> plan
				&& payload.get("baseline") instanceof List<?> baseline && planStart(payload) != null
				&& months.size() == plan.size() && months.size() == baseline.size()) {
			YearMonth start = YearMonth.parse(String.valueOf(planStart(payload)));
			Tightest best = null;
			for (int i = 0; i < months.size(); i++) {
				YearMonth month = YearMonth.parse(String.valueOf(months.get(i)));
				Long planBalance = number(plan.get(i));
				Long baseBalance = number(baseline.get(i));
				if (month.isBefore(start) || planBalance == null || baseBalance == null) {
					continue;
				}
				if (best == null || planBalance < best.plan()) {
					best = new Tightest(month, planBalance, baseBalance);
				}
			}
			if (best != null) {
				return best;
			}
		}
		return new Tightest(YearMonth.parse(String.valueOf(planRisk.get("minimumMonth"))),
				number(planRisk.get("minimumBalance")), null);
	}

	// ── 4. 그래프·버튼 ─────────────────────────────────────────

	/** 계산한 가정 계산이 있으면 그래프와 "시뮬레이션 열기" 버튼, 이어서 물어볼 질문을 붙인다. */
	public ChatAnswer attach(ChatAnswer answer, List<ToolResult> results) {
		ToolResult found = result(results);
		Map<String, Object> payload = found == null ? null : found.payload();
		if (payload == null || !"COMPUTED".equals(payload.get("status"))) {
			return answer;
		}
		ChatAnswer asked = answer.withFollowUps(followUps(found.toolCode(), payload))
				.withCollect(collect(found.toolCode(), payload));
		if (found.toolCode() != ToolCode.WHAT_IF_SIMULATE) {
			return asked.withWhatIf(WhatIfExploreAnswers.chart(found.toolCode(), payload),
					List.of(WhatIfExploreAnswers.action(found.toolCode(), payload)));
		}
		return asked.withWhatIf(chart(payload), List.of(action(payload)));
	}

	/**
	 * 이어서 물어볼 질문 — LLM 이 지어내지 않고 서버가 도구별로 만든다 (Spec 2026-09-26-chat-demo-polish-2 5).
	 *
	 * <p>전부 챗봇이 실제로 계산할 수 있는 질문이다. 계획 이름은 이미 되묻기 문장에 쓰는 초안 이름(숫자 없음)이고,
	 * 달은 Engine 이 고른 시작 달이다 — 그 달이 질문에 적혀 있어야 다음 턴의 가드가 사장님이 말한 달로 받는다.
	 * 한도 금액은 넣지 않는다 (사장님이 말한 금액이 아니므로 다음 턴에서 계산 입력이 될 수 없다).
	 */
	static List<String> followUps(ToolCode tool, Map<String, Object> payload) {
		String subject = subject(payload.get("title"));
		boolean recurring = Boolean.TRUE.equals(payload.get("recurring"));
		String when = subject + " 언제 시작하는 게 제일 좋아?";
		String howMuch = subject + (recurring ? " 매달" : "") + " 얼마까지 괜찮아?";
		List<String> out = new ArrayList<>();
		switch (tool) {
			case WHAT_IF_SIMULATE -> {
				out.add(when);
				if (Boolean.TRUE.equals(payload.get("expense"))) out.add(howMuch);
			}
			case WHAT_IF_BEST_START -> {
				out.add(korean(((Map<?, ?>) payload.get("best")).get("startMonth")) + "에 시작하면 1년 뒤 잔액은 얼마야?");
				if (Boolean.TRUE.equals(payload.get("expense"))) out.add(howMuch);
			}
			case WHAT_IF_LIMIT -> {
				out.add(when);
				if (Boolean.TRUE.equals(payload.get("startAssumed"))) {
					out.add("다음 달부터 하면" + (recurring ? " 매달" : "") + " 얼마까지 괜찮아?");
				}
			}
			default -> {
			}
		}
		return List.copyOf(out);
	}

	/** {@code 알바 채용} → {@code 알바 채용은}. 받침이 없으면 {@code 는}. 계획 답변의 후속 질문도 쓴다. */
	public static String subject(Object title) {
		String name = title == null ? "이 계획" : String.valueOf(title);
		char last = name.charAt(name.length() - 1);
		if (last < 0xAC00 || last > 0xD7A3) {
			return name + "은(는)";
		}
		return name + ((last - 0xAC00) % 28 == 0 ? "는" : "은");
	}

	@SuppressWarnings("unchecked")
	static BalanceChart chart(Map<String, Object> payload) {
		// 여러 계획이면 PLAN 은 전부를 합친 잔액이다 (Spec 2026-09-27-chat-plan-basket).
		int count = items(payload).size();
		return new BalanceChart(BalanceChart.MONTHLY_BALANCE, (List<String>) payload.get("months"),
				List.of(new BalanceChart.Series("BASELINE", "지금 그대로", (List<Long>) payload.get("baseline")),
						new BalanceChart.Series("PLAN", count > 1 ? "계획 " + count + "개 함께" : "이 계획",
								(List<Long>) payload.get("plan"))),
				number(payload.get("reserve")));
	}

	/**
	 * 모은 조건 — 가드를 통과한 도구 payload 에서만 (Spec 2026-09-27-chat-agent-and-area-insights).
	 *
	 * <p>서버가 정한 값은 싣지 않는다: 한도 찾기의 금액(파라미터가 아니다 — payload 의 {@code amount} 도 없다),
	 * 최적 시작 달 찾기의 시작 달(서버가 찾는다), 가정한 시작 달({@code startAssumed})·기간({@code durationAssumed}).
	 */
	static CollectedPlan collect(ToolCode tool, Map<String, Object> payload) {
		boolean computed = "COMPUTED".equals(payload.get("status"));
		List<Map<?, ?>> items = items(payload);
		if (tool == ToolCode.WHAT_IF_SIMULATE && !items.isEmpty()) {
			// 계획마다 모은 조건. 최상위는 초점 계획 — 빠진 게 있는 첫 계획, 없으면 마지막 (Spec 2026-09-27-chat-plan-basket).
			List<CollectedPlan.Item> collected = items.stream().map(item -> collectItem(item, computed)).toList();
			CollectedPlan.Item focus = collected.stream().filter(i -> !i.missing().isEmpty()).findFirst()
					.orElse(collected.get(collected.size() - 1));
			return new CollectedPlan(tool.name(), focus.title(), focus.presetId(), focus.amount(), focus.startMonth(),
					focus.durationMonths(), focus.missing(), collected);
		}
		Object duration = payload.get("durationMonths");
		@SuppressWarnings("unchecked")
		List<String> missing = computed ? List.of() : (List<String>) payload.getOrDefault("missing", List.of());
		String start = tool == ToolCode.WHAT_IF_BEST_START || Boolean.TRUE.equals(payload.get("startAssumed"))
				? null : (String) payload.get("startMonth");
		return new CollectedPlan(tool.name(), (String) payload.get("title"), (String) payload.get("presetId"),
				tool == ToolCode.WHAT_IF_LIMIT ? null : number(payload.get("amount")), start,
				Boolean.TRUE.equals(payload.get("durationAssumed")) || !(duration instanceof Number n)
						? null : n.intValue(),
				missing);
	}

	/** 계획 하나의 모은 조건. 가정한 기간은 싣지 않는다. */
	@SuppressWarnings("unchecked")
	private static CollectedPlan.Item collectItem(Map<?, ?> item, boolean computed) {
		Object duration = item.get("durationMonths");
		return new CollectedPlan.Item((String) item.get("title"), (String) item.get("presetId"),
				number(item.get("amount")), (String) item.get("startMonth"),
				Boolean.TRUE.equals(item.get("durationAssumed")) || !(duration instanceof Number n) ? null : n.intValue(),
				computed || !(item.get("missing") instanceof List<?> missing) ? List.of() : (List<String>) missing);
	}

	/** 시뮬레이션 열기 버튼. 최상위는 첫 계획, 함께 계산한 계획 전부는 {@code items} (Spec 2026-09-27-chat-plan-basket). */
	private static AnswerAction action(Map<String, Object> payload) {
		List<AnswerAction.Item> items = items(payload).stream()
				.map(item -> {
					Object duration = item.get("durationMonths");
					return new AnswerAction.Item((String) item.get("presetId"), (String) item.get("title"),
							number(item.get("amount")), (String) item.get("startMonth"),
							duration instanceof Number n ? n.intValue() : null);
				})
				.toList();
		if (!items.isEmpty()) {
			AnswerAction.Item first = items.get(0);
			return AnswerAction.openSimulation(new AnswerAction.Draft(first.presetId(), first.title(), first.amount(),
					first.startMonth(), first.durationMonths(), items));
		}
		Object duration = payload.get("durationMonths");
		return AnswerAction.openSimulation(new AnswerAction.Draft(
				(String) payload.get("presetId"), (String) payload.get("title"), number(payload.get("amount")),
				(String) payload.get("startMonth"), duration instanceof Number n ? n.intValue() : null));
	}

	/** 이 답변의 가정 계산 결과 하나. 없거나 실패했으면 {@code null}. */
	private static ToolResult result(List<ToolResult> results) {
		for (ToolResult result : results) {
			if (isWhatIf(result.toolCode()) && result.usable() && !result.payload().isEmpty()) {
				return result;
			}
		}
		return null;
	}

	private static Long number(Object value) {
		return value instanceof Number n ? n.longValue() : null;
	}

	private static LocalDate monthStart(Object value) {
		return value == null ? null : YearMonth.parse(String.valueOf(value)).atDay(1);
	}

	/** {@code 2026-12} → {@code 2026년 12월}. */
	private static String korean(Object month) {
		YearMonth ym = YearMonth.parse(String.valueOf(month));
		return ym.getYear() + "년 " + ym.getMonthValue() + "월";
	}
}
