package com.ssafy.apseogage.simulation.ai.whatif.application;

import com.ssafy.apseogage.simulation.ai.chat.domain.AnswerSource;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryTimepoint;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.SourceType;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.ai.whatif.domain.AnswerAction;
import com.ssafy.apseogage.simulation.ai.whatif.domain.BalanceChart;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 최적 시작 달·한도 찾기 답변의 수치·그래프·버튼 (Spec 2026-09-26-chat-explore-tools §A·§B).
 *
 * <p>{@link WhatIfAnswers} 가 도구 종류를 보고 여기로 넘긴다. <b>값은 전부 Tool payload(Engine 계산)에서 온다.</b>
 * LLM 은 이 지표로 문장만 쓰고 {@code SummaryVerifier} 가 대조한다 — 어긋나면 문장만 버리고 지표·그래프는 남는다.
 *
 * <p>지표 코드는 {@code BEST_START_}·{@code LIMIT_} 로 시작한다. {@code WHAT_IF_} 와 겹치지 않게 해서
 * AI Service 가 답변 방식을 도구별로 고르게 한다.
 */
final class WhatIfExploreAnswers {

	static final String LIMIT_NEEDS_WHAT = "어떤 비용의 한도를 볼지 알려 주세요. "
			+ "'월 인건비 얼마까지 늘려도 괜찮아?', '매달 얼마까지 더 써도 돼?'처럼 물어봐 주세요.";
	static final String NOT_AN_EXPENSE = "들어오는 돈이나 줄어드는 비용은 늘릴수록 잔액이 늘어나서 한도가 없어요. "
			+ "나가는 돈이 얼마까지 괜찮은지 물어봐 주세요.";

	private WhatIfExploreAnswers() {
	}

	static WhatIfAnswers.Assembly assemble(ToolCode tool, Map<String, Object> payload, String sourceId) {
		if (!"COMPUTED".equals(payload.get("status"))) {
			return null;
		}
		return tool == ToolCode.WHAT_IF_BEST_START ? bestStart(payload, sourceId) : limit(payload, sourceId);
	}

	// ── A. 최적 시작 달 ────────────────────────────────────────

	private static WhatIfAnswers.Assembly bestStart(Map<String, Object> payload, String sourceId) {
		LocalDate from = monthStart(payload.get("baseMonth"));
		LocalDate to = YearMonth.parse(String.valueOf(payload.get("lastMonth"))).atEndOfMonth();
		Map<?, ?> best = (Map<?, ?>) payload.get("best");
		Map<?, ?> worst = (Map<?, ?>) payload.get("worst");
		List<?> candidates = (List<?>) payload.get("candidates");
		Long reserve = number(payload.get("reserve"));
		boolean recurring = Boolean.TRUE.equals(payload.get("recurring"));
		long bestMin = number(best.get("minimumBalance"));
		long worstMin = number(worst.get("minimumBalance"));
		long baselineMin = number(payload.get("baselineMinimumBalance"));
		// 모든 시작 달의 1년 최저가 같으면 고를 달이 없다 — 달을 말하지 않게 한다 (Spec 2026-09-26-chat-demo-polish-2 2).
		boolean allTie = bestMin == worstMin;
		String bestMonth = korean(best.get("startMonth"));
		String worstMonth = korean(worst.get("startMonth"));
		// 가장 덜 낮추는 달 이후의 시작 달이 모두 같은 값인가 — "○월 이후에 하면" 이라고 말해도 되는지.
		boolean sameAfterBest = true;
		boolean seenBest = false;
		for (Object o : candidates) {
			Map<?, ?> c = (Map<?, ?>) o;
			seenBest = seenBest || c.get("startMonth").equals(best.get("startMonth"));
			if (seenBest && number(c.get("minimumBalance")) != bestMin) {
				sameAfterBest = false;
			}
		}

		List<SummaryMetric> metrics = new ArrayList<>();
		metrics.add(SummaryMetric.money("BEST_START_AMOUNT", recurring ? "이 계획의 한 달 금액" : "이 계획의 금액",
				number(payload.get("amount")), from, to));
		metrics.add(SummaryMetric.count("BEST_START_CANDIDATE_COUNT", "비교한 시작 달 수", candidates.size(), from, to));
		String bestLabel = allTie
				? "어느 달에 시작해도 1년 중 가장 적은 월말 잔액(모든 시작 달이 같음)"
				: "1년 중 가장 적은 잔액을 가장 덜 낮추는 시작 달(" + bestMonth
						+ (sameAfterBest ? ", 이 달 이후 어느 달에 시작해도 같음" : "") + ")에 하면 1년 중 가장 적은 월말 잔액";
		metrics.add(SummaryMetric.money("BEST_START_BEST_MIN_BALANCE",
				bestLabel + (bestMin == baselineMin ? " — 지금 그대로와 같음" : ""), bestMin, from, to));
		if (bestMin != baselineMin) {
			metrics.add(SummaryMetric.money("BEST_START_BEST_GAP",
					(allTie ? "어느 달에 시작해도" : bestMonth + "에 시작하면") + " 1년 중 가장 적은 잔액이 지금 그대로보다 "
							+ (bestMin < baselineMin ? "적은 돈" : "많은 돈"),
					Math.abs(bestMin - baselineMin), from, to));
		}
		metrics.add(SummaryMetric.money("BEST_START_BEST_ENDING_BALANCE",
				bestMonth + "에 시작하면 1년 뒤(마지막 달) 월말 잔액", number(best.get("endingBalance")), from, to));
		if (!allTie) {
			metrics.add(SummaryMetric.money("BEST_START_WORST_MIN_BALANCE",
					"1년 중 가장 적은 잔액을 가장 많이 낮추는 시작 달(" + worstMonth + ")에 하면 1년 중 가장 적은 월말 잔액"
							+ (worstMin == baselineMin ? " — 지금 그대로와 같음" : ""),
					worstMin, from, to));
			if (worstMin != baselineMin) {
				metrics.add(SummaryMetric.money("BEST_START_WORST_GAP",
						worstMonth + "에 시작하면 1년 중 가장 적은 잔액이 지금 그대로보다 "
								+ (worstMin < baselineMin ? "적은 돈" : "많은 돈"),
						Math.abs(worstMin - baselineMin), from, to));
			}
		}
		metrics.add(SummaryMetric.money("BEST_START_BASELINE_MIN_BALANCE", "지금 그대로면 1년 중 가장 적은 월말 잔액",
				baselineMin, from, to));
		if (reserve != null) {
			metrics.add(SummaryMetric.money("BEST_START_RESERVE", "최소 유지 잔액", reserve, from, to));
			long margin = bestMin - reserve;
			metrics.add(SummaryMetric.money("BEST_START_BEST_RESERVE_MARGIN",
					margin >= 0 ? bestMonth + "에 시작해도 1년 중 가장 적은 잔액이 최소 유지 잔액보다 여유 있는 돈"
							: bestMonth + "에 시작해도 1년 중 가장 적은 잔액이 최소 유지 잔액보다 모자라는 돈",
					Math.abs(margin), from, to));
			metrics.add(SummaryMetric.count("BEST_START_RESERVE_BREACH_COUNT",
					"1년 중 가장 적은 잔액이 최소 유지 잔액보다 낮아지는 시작 달 수",
					number(payload.get("reserveBreachStartCount")), from, to));
		}

		List<SummaryTimepoint> timepoints = new ArrayList<>();
		if (!allTie) {
			timepoints.add(new SummaryTimepoint("BEST_START_BEST_MONTH", "1년 중 가장 적은 잔액을 가장 덜 낮추는 시작 달",
					monthStart(best.get("startMonth"))));
			timepoints.add(new SummaryTimepoint("BEST_START_WORST_MONTH", "1년 중 가장 적은 잔액을 가장 많이 낮추는 시작 달",
					monthStart(worst.get("startMonth"))));
			timepoints.add(new SummaryTimepoint("BEST_START_WORST_MIN_MONTH",
					worstMonth + "에 시작하면 1년 중 잔액이 가장 적은 달", monthStart(worst.get("minimumMonth"))));
		}
		timepoints.add(new SummaryTimepoint("BEST_START_BEST_MIN_MONTH",
				(allTie ? "어느 달에 시작해도" : bestMonth + "에 시작하면") + " 1년 중 잔액이 가장 적은 달",
				monthStart(best.get("minimumMonth"))));
		timepoints.add(new SummaryTimepoint("BEST_START_FIRST_CANDIDATE", "비교한 첫 시작 달",
				monthStart(((Map<?, ?>) candidates.get(0)).get("startMonth"))));
		timepoints.add(new SummaryTimepoint("BEST_START_LAST_CANDIDATE", "비교한 마지막 시작 달",
				monthStart(((Map<?, ?>) candidates.get(candidates.size() - 1)).get("startMonth"))));

		List<String> limitations = new ArrayList<>(List.of(WhatIfAnswers.NOT_SAVED, WhatIfAnswers.MONTH_END_ONLY,
				"시작 달마다 이 계획을 넣고 계산 기간 12개월 전체의 월말 잔액 중 가장 낮은 값을 비교했습니다. "
						+ "어느 달이 정답이라는 뜻은 아닙니다."));
		if (allTie) {
			limitations.add("언제 시작해도 1년 중 가장 적은 월말 잔액이 같습니다.");
		}
		if (Boolean.TRUE.equals(payload.get("durationAssumed"))) {
			limitations.add("기간을 말씀하지 않아 시작 달마다 계산 기간 끝(" + korean(payload.get("lastMonth"))
					+ ")까지 계속된다고 보고 비교했습니다. 늦게 시작할수록 계산에 들어가는 달 수가 줄어듭니다.");
		}
		if (Boolean.TRUE.equals(payload.get("skippedStarts"))) {
			limitations.add("말씀하신 기간이 계산 기간 안에 다 들어가는 시작 달만 비교했습니다.");
		}
		if (reserve == null) {
			limitations.add(WhatIfAnswers.RESERVE_UNKNOWN);
		}
		return new WhatIfAnswers.Assembly(List.copyOf(metrics), List.copyOf(timepoints),
				source(sourceId, "지금 가게 흐름에 이 계획을 시작 달별로 더해 본 가정 계산 (저장 안 함)", payload),
				List.copyOf(limitations));
	}

	// ── B. 한도 찾기 ───────────────────────────────────────────

	private static WhatIfAnswers.Assembly limit(Map<String, Object> payload, String sourceId) {
		LocalDate from = monthStart(payload.get("baseMonth"));
		LocalDate to = YearMonth.parse(String.valueOf(payload.get("lastMonth"))).atEndOfMonth();
		Long reserve = number(payload.get("reserve"));
		boolean recurring = Boolean.TRUE.equals(payload.get("recurring"));
		boolean exact = Boolean.TRUE.equals(payload.get("exact"));
		String floor = reserve == null ? "잔액이 0원 밑으로 내려가지 않는" : "최소 유지 잔액을 지키는";

		List<SummaryMetric> metrics = new ArrayList<>();
		metrics.add(SummaryMetric.money("LIMIT_MAX_AMOUNT",
				(exact ? "" : "확인한 범위에서 ") + floor + (recurring ? " 최대 한 달 금액" : " 최대 금액"),
				number(payload.get("limitAmount")), from, to));
		// 달은 라벨에 "2027년 8월" 로 싣는다 — 모델이 시점 목록의 날짜(2027-08-01)를 그대로 옮기지 않게 (Spec 4).
		metrics.add(SummaryMetric.money("LIMIT_MIN_BALANCE_AT_LIMIT",
				"그 금액이면 가장 빠듯한 달(" + korean(payload.get("minimumMonthAtLimit")) + ") 월말 잔액",
				number(payload.get("minimumBalanceAtLimit")), from, to));
		metrics.add(SummaryMetric.money("LIMIT_STEP", "찾은 금액의 단위(이만큼 더 쓰면 기준을 넘는지 확인한 차이)",
				number(payload.get("step")), from, to));
		metrics.add(SummaryMetric.money("LIMIT_BASELINE_MIN_BALANCE", "지금 그대로면 가장 낮은 월말 잔액",
				number(payload.get("baselineMinimumBalance")), from, to));
		if (reserve != null) {
			metrics.add(SummaryMetric.money("LIMIT_RESERVE", "최소 유지 잔액", reserve, from, to));
		}
		if (!exact && payload.get("upperBound") != null) {
			metrics.add(SummaryMetric.money("LIMIT_UPPER_BOUND", "기준을 넘는 것을 확인한 금액",
					number(payload.get("upperBound")), from, to));
		}

		List<SummaryTimepoint> timepoints = new ArrayList<>();
		timepoints.add(new SummaryTimepoint("LIMIT_START_MONTH", "계획 시작 달", monthStart(payload.get("startMonth"))));
		timepoints.add(new SummaryTimepoint("LIMIT_MIN_MONTH_AT_LIMIT", "그 금액이면 가장 빠듯한 달",
				monthStart(payload.get("minimumMonthAtLimit"))));
		timepoints.add(new SummaryTimepoint("LIMIT_FIRST_SHORT_MONTH_OVER", "한 단계(1만원) 더 쓰면 처음 모자라는 달",
				monthStart(payload.get("firstShortMonthOver"))));
		timepoints.add(new SummaryTimepoint("LIMIT_LAST_MONTH", "계산 기간 마지막 달", monthStart(payload.get("lastMonth"))));

		List<String> limitations = new ArrayList<>(List.of(WhatIfAnswers.NOT_SAVED, WhatIfAnswers.MONTH_END_ONLY,
				"1만원 단위로 찾았습니다. 계획 시작 달부터 계산 기간 끝까지 모든 월말 잔액이 "
						+ (reserve == null ? "0원" : "최소 유지 잔액") + " 이상인 가장 큰 금액입니다."));
		if (reserve == null) {
			limitations.add("최소 유지 잔액 정보를 찾지 못해 월말 잔액이 0원 밑으로 내려가지 않는 금액을 찾았습니다.");
		}
		if (Boolean.TRUE.equals(payload.get("startAssumed"))) {
			limitations.add("시작 달을 말씀하지 않아 계산 기간 첫 달(" + korean(payload.get("startMonth"))
					+ ")부터 쓴다고 보고 계산했습니다.");
		}
		if (Boolean.TRUE.equals(payload.get("durationAssumed"))) {
			limitations.add("기간을 말씀하지 않아 " + korean(payload.get("startMonth")) + "부터 계산 기간 끝("
					+ korean(payload.get("lastMonth")) + ")까지 계속된다고 보고 계산했습니다.");
		}
		if (Boolean.TRUE.equals(payload.get("baselineShort"))) {
			limitations.add("지금 그대로도 계획 시작 달 이후 기준보다 낮아지는 달이 있어 더 쓸 수 있는 금액을 찾지 못했습니다.");
		}
		if (!exact) {
			limitations.add("정해진 계산 횟수·시간 안에 끝까지 찾지 못해 확인한 범위까지만 알려 드립니다.");
		}
		return new WhatIfAnswers.Assembly(List.copyOf(metrics), List.copyOf(timepoints),
				source(sourceId, "지금 가게 흐름에서 이 비용의 한도를 찾은 가정 계산 (저장 안 함)", payload),
				List.copyOf(limitations));
	}

	// ── 그래프·버튼 ────────────────────────────────────────────

	@SuppressWarnings("unchecked")
	static BalanceChart chart(ToolCode tool, Map<String, Object> payload) {
		Long reserve = number(payload.get("reserve"));
		if (tool == ToolCode.WHAT_IF_BEST_START) {
			List<Map<String, Object>> candidates = (List<Map<String, Object>>) payload.get("candidates");
			return new BalanceChart(BalanceChart.START_MONTH_COMPARISON,
					candidates.stream().map(c -> String.valueOf(c.get("startMonth"))).toList(),
					List.of(new BalanceChart.Series("PLAN_MIN_BY_START", "시작 달별 1년 중 가장 적은 월말 잔액",
							candidates.stream().map(c -> number(c.get("minimumBalance"))).toList())),
					reserve);
		}
		return new BalanceChart(BalanceChart.AMOUNT_LIMIT, (List<String>) payload.get("months"),
				List.of(new BalanceChart.Series("BASELINE", "지금 그대로", (List<Long>) payload.get("baseline")),
						new BalanceChart.Series("PLAN_AT_LIMIT", "찾은 한도 금액으로", (List<Long>) payload.get("planAtLimit"))),
				reserve);
	}

	/** 화면 이동 버튼. 찾은 시작 달·한도 금액을 초안에 채울 뿐 저장하지 않는다 (FR-AI-020). */
	static AnswerAction action(ToolCode tool, Map<String, Object> payload) {
		String presetId = (String) payload.get("presetId");
		String title = (String) payload.get("title");
		if (tool == ToolCode.WHAT_IF_BEST_START) {
			Map<?, ?> best = (Map<?, ?>) payload.get("best");
			return AnswerAction.openSimulation(new AnswerAction.Draft(presetId, title, number(payload.get("amount")),
					(String) best.get("startMonth"), integer(best.get("durationMonths"))));
		}
		Long limit = number(payload.get("limitAmount"));
		return AnswerAction.openSimulation(new AnswerAction.Draft(presetId, title,
				limit != null && limit > 0 ? limit : null, (String) payload.get("startMonth"),
				integer(payload.get("durationMonths"))));
	}

	private static AnswerSource source(String sourceId, String label, Map<String, Object> payload) {
		return new AnswerSource(sourceId, SourceType.STORE, label, "FINANCIAL_TWIN", null,
				number(payload.get("twinVersion")), null);
	}

	private static Long number(Object value) {
		return value instanceof Number n ? n.longValue() : null;
	}

	private static Integer integer(Object value) {
		return value instanceof Number n ? n.intValue() : null;
	}

	private static LocalDate monthStart(Object value) {
		return value == null ? null : YearMonth.parse(String.valueOf(value)).atDay(1);
	}

	private static String korean(Object month) {
		YearMonth ym = YearMonth.parse(String.valueOf(month));
		return ym.getYear() + "년 " + ym.getMonthValue() + "월";
	}
}
