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
 * "요즘 어때?" 같은 판단 질문이 <b>평균과 견줄 끝난 달</b>을 갖게 한다 (Spec 2026-09-26-chat-accuracy-and-tone 3).
 *
 * <p>판단 문장의 근거는 서버의 "마지막 달 순현금흐름 vs 월평균" 지표다. 그런데 플래너가 이번 달(또는 두 달)만
 * 조회하면 평균을 낼 끝난 달이 없다. 판단 질문이고 내 가게 조회가 2개월 이하이면 <b>시작일만</b> 앞당겨
 * 조회 상한(12개월)을 채운다. 서버 규칙이다 — 모델에게 다시 고르게 하지 않는다.
 *
 * <p>시작일이 달의 1일일 때만 건드린다. "어제" 처럼 달 중간에서 시작하는 조회를 넓히면 그 달 행이 하루치에서
 * 여러 날의 합계로 바뀌어 질문의 답이 달라진다. 끝나는 날은 건드리지 않는다.
 */
final class JudgmentRange {

	private static final int MAX_MONTHS = 12;

	/** 이 길이 이하의 조회만 넓힌다. 사장님이 기간을 말했으면(예: 지난 3개월) 그대로 둔다. */
	private static final int SHORT_MONTHS = 2;

	/** 판단을 묻는 말. 평소·괜찮·어때 — 평균과 견줘야 답이 되는 질문이다. */
	private static final List<String> CUES = List.of("어때", "어땠", "어떤지", "괜찮", "평소");

	private JudgmentRange() {
	}

	static AnswerPlanner.Plan widen(AnswerPlanner.Plan plan, String question) {
		if (question == null || CUES.stream().noneMatch(question::contains)) {
			return plan;
		}
		List<ToolCallRequest> calls = plan.toolCalls().stream()
				.map(call -> call.toolCode() == ToolCode.STORE_FINANCIAL_READ ? widen(call) : call)
				.toList();
		return new AnswerPlanner.Plan(calls, plan.answerableWithoutTools(), plan.intent());
	}

	private static ToolCallRequest widen(ToolCallRequest call) {
		LocalDate from = date(call.parameters().get("from"));
		LocalDate to = date(call.parameters().get("to"));
		if (from == null || to == null || from.isAfter(to) || from.getDayOfMonth() != 1
				|| ChronoUnit.MONTHS.between(YearMonth.from(from), YearMonth.from(to)) + 1 > SHORT_MONTHS) {
			return call;
		}
		Map<String, String> params = new LinkedHashMap<>(call.parameters());
		params.put("from", YearMonth.from(to).minusMonths(MAX_MONTHS - 1L).atDay(1).toString());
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
