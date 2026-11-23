package com.ssafy.apseogage.financial.ai.summary.application;

import com.ssafy.apseogage.financial.ai.summary.domain.SummaryMetric;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * {@code TwinReadTool} payload 에서 {@code metrics} 배열을 만든다 (Spec 설계 5).
 *
 * <p><b>AI 가 제안한 값은 쓰지 않는다.</b> 대조의 기준이 대조 대상에서 나오면 대조가
 * 성립하지 않는다. {@code metrics} 는 언제나 Tool payload 에서만 나온다.
 *
 * <p>지표 코드는 프런트가 분기하는 안정적인 식별자다. 한 번 쓴 코드를 다른 의미로
 * 재사용하지 않는다 — 이미 그 코드로 분기해둔 화면이 엉뚱하게 동작한다.
 */
@Component
public class MetricAssembler {

	/**
	 * payload 를 지표 목록으로 바꾼다.
	 *
	 * <p>기간은 요청 월의 첫날 ~ 마지막날이다. 명세의 {@code period} 는 종료일을
	 * 포함하므로 {@code atEndOfMonth} 를 쓴다 — {@code TwinReadTool} 의 SQL 이
	 * 반열린 구간을 쓰는 것과 다르며, 그건 조회 조건이고 이건 표시용이다.
	 *
	 * <p>{@code materialCostRatio} 가 null 이면 지표를 만들지 않는다. 매출이 0이면
	 * 비율이 정의되지 않으며, 0으로 채우면 근거 없는 수치가 요약에 들어간다 (FR-AI-022).
	 */
	public List<SummaryMetric> assemble(Map<String, Object> payload) {
		if ("YEAR".equals(payload.get("period"))) {
			return assembleYear(payload);
		}
		YearMonth month = YearMonth.parse((String) payload.get("month"));
		LocalDate from = month.atDay(1);
		LocalDate to = month.atEndOfMonth();

		List<SummaryMetric> metrics = new ArrayList<>();
		money(payload, "cashIn", "CASH_IN", "현금 유입", from, to, metrics);
		money(payload, "cashOut", "CASH_OUT", "현금 유출", from, to, metrics);
		money(payload, "netCashFlow", "NET_CASH_FLOW", "순현금흐름", from, to, metrics);
		money(payload, "currentCashBalance", "CURRENT_CASH_BALANCE", "현재 현금 잔액", from, to, metrics);
		// 통장에 매출로 분류돼 들어온 돈이다. POS 매출이 아니다 — "매출" 이라 부르면 사장님이
		// POS 매출로 읽는다 (Spec 2026-09-26-ai-answer-polish 5). 코드는 그대로 둔다.
		money(payload, "sales", "SALES", "가게 입금(통장 기준)", from, to, metrics);
		money(payload, "materialCost", "MATERIAL_COST", "재료비", from, to, metrics);

		Object ratio = payload.get("materialCostRatio");
		if (ratio instanceof Number n) {
			metrics.add(SummaryMetric.percent(
					"MATERIAL_COST_RATIO", "가게 입금 대비 재료비 비중", n.doubleValue(), from, to));
		}

		yearAverageComparison(payload, month, metrics);

		// 요약이 다루지 못한 범위도 지표다. AI 가 "미분류 거래 3건" 이라고 쓰면
		// 그 숫자도 검증돼야 하므로 metrics 에 있어야 한다 (Spec 설계 5).
		count(payload, "unclassifiedTransactionCount",
				"UNCLASSIFIED_TRANSACTION_COUNT", "미분류 거래", from, to, metrics);
		count(payload, "unmatchedSettlementCount",
				"UNMATCHED_SETTLEMENT_COUNT", "미대사 정산", from, to, metrics);

		Object days = payload.get("dataCoverageDays");
		if (days instanceof Number n) {
			metrics.add(SummaryMetric.days(
					"DATA_COVERAGE_DAYS", "데이터 보유 일수", n.longValue(), from, to));
		}

		return List.copyOf(metrics);
	}

	/**
	 * 최근 1년 요약의 지표 (OQ-065).
	 *
	 * <p>값은 전부 {@code TwinReadTool} 이 동결 진단에서 옮긴 것이다. 여기서 더하거나 나누지 않는다.
	 *
	 * <p><b>기간이 지표마다 다르다.</b> 합계는 분석 기간 12개월, 월평균은 완결 월 창,
	 * 최고·최저 달은 그 달이다. 교차검증기는 달만 적은 언급을 지표 기간과 대조하므로
	 * ("3월에 가장 많이 들어왔습니다"), 최고·최저 달 지표의 기간이 그 달이어야 한다.
	 */
	private static List<SummaryMetric> assembleYear(Map<String, Object> payload) {
		YearMonth first = YearMonth.parse((String) payload.get("fromMonth"));
		YearMonth last = YearMonth.parse((String) payload.get("month"));
		LocalDate from = first.atDay(1);
		LocalDate to = last.atEndOfMonth();

		List<SummaryMetric> metrics = new ArrayList<>();
		money(payload, "yearCashIn", "YEAR_CASH_IN", "최근 1년 현금 유입 합계", from, to, metrics);
		money(payload, "yearCashOut", "YEAR_CASH_OUT", "최근 1년 현금 유출 합계", from, to, metrics);
		money(payload, "yearNetCashFlow", "YEAR_NET_CASH_FLOW", "최근 1년 순현금흐름 합계", from, to, metrics);

		if (payload.get("averageFromMonth") instanceof String a && payload.get("averageToMonth") instanceof String b) {
			LocalDate avgFrom = YearMonth.parse(a).atDay(1);
			LocalDate avgTo = YearMonth.parse(b).atEndOfMonth();
			money(payload, "monthlyAverageCashIn", "MONTHLY_AVERAGE_CASH_IN", "최근 1년 월평균 현금 유입", avgFrom, avgTo, metrics);
			money(payload, "monthlyAverageCashOut", "MONTHLY_AVERAGE_CASH_OUT", "최근 1년 월평균 현금 유출", avgFrom, avgTo, metrics);
			money(payload, "monthlyAverageNetCashFlow", "MONTHLY_AVERAGE_NET_CASH_FLOW", "최근 1년 월평균 순현금흐름", avgFrom, avgTo, metrics);
		}

		monthMoney(payload, "bestCashIn", "BEST_CASH_IN_MONTH", "현금 유입이 가장 많은 달", metrics);
		monthMoney(payload, "worstCashIn", "WORST_CASH_IN_MONTH", "현금 유입이 가장 적은 달", metrics);
		monthMoney(payload, "bestNetCashFlow", "BEST_NET_CASH_FLOW_MONTH", "순현금흐름이 가장 좋은 달", metrics);
		monthMoney(payload, "worstNetCashFlow", "WORST_NET_CASH_FLOW_MONTH", "순현금흐름이 가장 나쁜 달", metrics);

		money(payload, "currentCashBalance", "CURRENT_CASH_BALANCE", "현재 현금 잔액", from, to, metrics);
		count(payload, "unclassifiedTransactionCount",
				"UNCLASSIFIED_TRANSACTION_COUNT", "미분류 거래", from, to, metrics);
		count(payload, "unmatchedSettlementCount",
				"UNMATCHED_SETTLEMENT_COUNT", "미대사 정산", from, to, metrics);
		Object days = payload.get("dataCoverageDays");
		if (days instanceof Number n) {
			metrics.add(SummaryMetric.days("DATA_COVERAGE_DAYS", "데이터 보유 일수", n.longValue(), from, to));
		}
		return List.copyOf(metrics);
	}

	/**
	 * 이번 달과 최근 1년 월평균의 비교 (Spec 2026-09-26-ai-answer-polish 5).
	 *
	 * <p>차이는 {@code TwinReadTool} 이 이미 냈다. 여기서는 <b>부호를 라벨로 옮기고 값은
	 * 크기만 싣는다.</b> 부호째 주면 모델이 "1,000,000원 적어요" 처럼 부호 없이 옮겨
	 * 교차검증에서 폐기된다 — 문장이 말하는 방향과 값의 부호가 늘 같아지게 한다.
	 * 차이가 0이면 싣지 않는다.
	 */
	private static void yearAverageComparison(
			Map<String, Object> payload, YearMonth month, List<SummaryMetric> sink) {

		if (!(payload.get("averageFromMonth") instanceof String a)
				|| !(payload.get("averageToMonth") instanceof String b)) {
			return;
		}
		LocalDate avgFrom = YearMonth.parse(a).atDay(1);
		LocalDate avgTo = YearMonth.parse(b).atEndOfMonth();
		money(payload, "monthlyAverageNetCashFlow", "MONTHLY_AVERAGE_NET_CASH_FLOW",
				"최근 1년 월평균 순현금흐름", avgFrom, avgTo, sink);

		if (payload.get("netCashFlowVsAverage") instanceof Number n && n.longValue() != 0) {
			long gap = n.longValue();
			String inProgress = Boolean.TRUE.equals(payload.get("monthInProgress"))
					? "(이번 달은 아직 진행 중)" : "";
			sink.add(SummaryMetric.money("NET_CASH_FLOW_VS_YEAR_AVERAGE",
					"%d월 순현금흐름이 최근 1년 월평균보다 %s 남은 금액%s".formatted(
							month.getMonthValue(), gap > 0 ? "더" : "덜", inProgress),
					Math.absExact(gap), month.atDay(1), month.atEndOfMonth()));
		}
	}

	/**
	 * 특정 달의 금액. 라벨에 달을 적는다 — 프롬프트는 지표 기간을 보여주지 않으므로
	 * 라벨이 없으면 모델이 어느 달인지 알 수 없다.
	 */
	private static void monthMoney(
			Map<String, Object> payload, String key, String code, String label, List<SummaryMetric> sink) {

		if (payload.get(key) instanceof Number n && payload.get(key + "Month") instanceof String m) {
			YearMonth month = YearMonth.parse(m);
			sink.add(SummaryMetric.money(code,
					"%s(%d년 %d월)".formatted(label, month.getYear(), month.getMonthValue()),
					n.longValue(), month.atDay(1), month.atEndOfMonth()));
		}
	}

	private static void money(
			Map<String, Object> payload, String key, String code, String label,
			LocalDate from, LocalDate to, List<SummaryMetric> sink) {

		Object v = payload.get(key);
		if (v instanceof Number n) {
			sink.add(SummaryMetric.money(code, label, n.longValue(), from, to));
		}
	}

	private static void count(
			Map<String, Object> payload, String key, String code, String label,
			LocalDate from, LocalDate to, List<SummaryMetric> sink) {

		Object v = payload.get(key);
		if (v instanceof Number n) {
			sink.add(SummaryMetric.count(code, label, n.longValue(), from, to));
		}
	}

	/** 지표 하나의 값을 꺼낸다. 응답 조립과 테스트에서 쓴다. */
	public static BigDecimal valueOf(List<SummaryMetric> metrics, String code) {
		return metrics.stream()
				.filter(m -> m.code().equals(code))
				.map(SummaryMetric::value)
				.findFirst()
				.orElse(null);
	}
}
