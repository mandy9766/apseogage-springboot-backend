package com.ssafy.apseogage.simulation.ai.chat.application;

import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCallRequest;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 상권 비교에 쓸 <b>끝난 달</b>이 내 가게 조회에 들어오게 한다 (Spec 2026-09-26-ai-answer-polish 2).
 *
 * <p>상권 평균은 점포당 한 달 평균이라 끝난 달과만 견줄 수 있다. 그런데 "동네 평균보다 높아?" 에
 * 플래너가 이번 달만 조회하면 끝난 달이 없어 비교가 불가능하다. 상권 조회가 함께 계획됐고
 * 내 가게 조회가 지난달을 덮지 않으면 <b>시작일만</b> 지난달 1일로 앞당긴다. 서버 규칙이다 —
 * 모델에게 다시 고르게 하지 않는다. 조회 상한(12개월)을 넘기게 되면 건드리지 않는다.
 */
final class AreaComparisonRange {

	private static final int MAX_MONTHS = 12;

	private AreaComparisonRange() {
	}

	static AnswerPlanner.Plan widen(AnswerPlanner.Plan plan, LocalDate today) {
		if (plan.toolCalls().stream().noneMatch(c -> c.toolCode() == ToolCode.COMMERCIAL_AREA_READ)) {
			return plan;
		}
		LocalDate lastMonth = YearMonth.from(today).minusMonths(1).atDay(1);
		List<ToolCallRequest> calls = plan.toolCalls().stream()
				.map(call -> call.toolCode() == ToolCode.STORE_FINANCIAL_READ ? widen(call, lastMonth) : call)
				.toList();
		return new AnswerPlanner.Plan(calls, plan.answerableWithoutTools(), plan.intent());
	}

	private static ToolCallRequest widen(ToolCallRequest call, LocalDate lastMonth) {
		LocalDate from = date(call.parameters().get("from"));
		LocalDate to = date(call.parameters().get("to"));
		if (from == null || to == null || !from.isAfter(lastMonth) || to.isBefore(lastMonth)
				|| ChronoUnit.MONTHS.between(YearMonth.from(lastMonth), YearMonth.from(to)) + 1 > MAX_MONTHS) {
			return call;
		}
		Map<String, String> params = new LinkedHashMap<>(call.parameters());
		params.put("from", lastMonth.toString());
		return new ToolCallRequest(call.toolCode(), params, call.expectedBasis());
	}

	private static LocalDate date(String raw) {
		if (raw == null) {
			return null;
		}
		try {
			return LocalDate.parse(raw.trim());
		} catch (DateTimeParseException e) {
			return null;
		}
	}
}
