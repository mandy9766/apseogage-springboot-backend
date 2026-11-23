package com.ssafy.apseogage.simulation.ai.chat;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.chat.application.ChatMetricAssembler;
import com.ssafy.apseogage.simulation.ai.summary.application.FigureExtractor;
import com.ssafy.apseogage.simulation.ai.summary.application.SummaryVerifier;
import com.ssafy.apseogage.simulation.ai.summary.domain.GeneratedSummary;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryTimepoint;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolBasis;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolResult;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 챗봇 월별 지표의 기간·라벨 (Spec 2026-09-26-ai-answer-polish 1).
 *
 * <p>0926 리허설: "어제 매출 왜 줄었어?" 에 하루치 546,000원이 "2026-09 매출(POS 기준) ·
 * 2026-09-01 ~ 2026-09-30" 으로 나갔다. 같은 Twin 의 9월 POS 는 20,316,500원이다.
 * Financial 은 조회 구간 안의 거래만 모으므로 지표의 기간은 조회 구간과 그 달의 교집합이어야 한다.
 */
class ChatMetricAssemblerPeriodTest {

	private final ChatMetricAssembler assembler = new ChatMetricAssembler();
	private final SummaryVerifier verifier = new SummaryVerifier(new FigureExtractor());

	/** 한 달의 모든 항목을 채운 행. */
	private static Map<String, Object> row(String month, long posSales) {
		Map<String, Object> row = new LinkedHashMap<>();
		row.put("month", month);
		row.put("cashIn", 700_000L);
		row.put("cashOut", 300_000L);
		row.put("netCashFlow", 400_000L);
		row.put("sales", 650_000L);
		row.put("posSales", posSales);
		row.put("materialCost", 200_000L);
		row.put("laborCost", 50_000L);
		row.put("rent", 30_000L);
		row.put("materialCostRatio", 30.8);
		return row;
	}

	@SafeVarargs
	private ChatMetricAssembler.Assembled assemble(String from, String to, Map<String, Object>... rows) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("from", from);
		payload.put("to", to);
		payload.put("twinVersion", 14L);
		payload.put("asOf", "2026-09-26T09:00:00+09:00");
		payload.put("monthly", new ArrayList<>(List.of(rows)));
		return assembler.assemble(List.of(ToolResult.succeeded(
				ToolCode.STORE_FINANCIAL_READ, payload, new ToolBasis(14L, null), 12L)));
	}

	private static SummaryMetric metric(ChatMetricAssembler.Assembled result, String code) {
		return result.metrics().stream().filter(m -> m.code().equals(code)).findFirst().orElseThrow();
	}

	@Test
	@DisplayName("하루만 조회했으면 모든 월별 지표의 라벨·기간이 그 날이다")
	void singleDay() {
		ChatMetricAssembler.Assembled result = assemble("2026-09-25", "2026-09-25", row("2026-09", 546_000L));

		LocalDate day = LocalDate.of(2026, 9, 25);
		assertThat(metric(result, "POS_SALES_2026_09")).satisfies(m -> {
			assertThat(m.label()).isEqualTo("9월 25일 매출(POS 기준)");
			assertThat(m.from()).isEqualTo(day);
			assertThat(m.to()).isEqualTo(day);
		});
		// 모든 월별 지표 계열이 같은 규칙을 따른다.
		Map<String, String> labels = Map.of(
				"SALES_2026_09", "9월 25일 매출(입금 기준)",
				"MATERIAL_COST_2026_09", "9월 25일 재료비",
				"LABOR_COST_2026_09", "9월 25일 인건비",
				"RENT_2026_09", "9월 25일 임대료",
				"CASH_IN_2026_09", "9월 25일 현금 유입",
				"CASH_OUT_2026_09", "9월 25일 현금 유출",
				"NET_CASH_FLOW_2026_09", "9월 25일 순현금흐름",
				"MATERIAL_COST_RATIO_2026_09", "9월 25일 재료비 비중");
		labels.forEach((code, label) -> assertThat(metric(result, code)).satisfies(m -> {
			assertThat(m.label()).isEqualTo(label);
			assertThat(m.from()).isEqualTo(day);
			assertThat(m.to()).isEqualTo(day);
		}));

		assertThat(result.timepoints())
				.as("하루면 시점 하나")
				.containsExactly(new SummaryTimepoint("STORE_PERIOD_START_2026_09", "2026-09 조회 구간 첫날", day));
	}

	@Test
	@DisplayName("달 일부를 조회했으면 라벨에 그 구간을 적는다")
	void partialRange() {
		ChatMetricAssembler.Assembled result = assemble("2026-09-01", "2026-09-26", row("2026-09", 20_316_500L));

		assertThat(metric(result, "POS_SALES_2026_09")).satisfies(m -> {
			assertThat(m.label()).isEqualTo("9월 1일~9월 26일 매출(POS 기준)");
			assertThat(m.from()).isEqualTo(LocalDate.of(2026, 9, 1));
			assertThat(m.to()).isEqualTo(LocalDate.of(2026, 9, 26));
		});
		assertThat(result.timepoints()).extracting(SummaryTimepoint::date)
				.containsExactly(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 26));
	}

	@Test
	@DisplayName("달 전체를 조회했을 때만 '2026-09' 라벨과 달 전체 기간을 쓴다")
	void wholeMonth() {
		ChatMetricAssembler.Assembled result = assemble("2026-08-01", "2026-08-31", row("2026-08", 19_000_000L));

		assertThat(metric(result, "POS_SALES_2026_08")).satisfies(m -> {
			assertThat(m.label()).isEqualTo("2026-08 매출(POS 기준)");
			assertThat(m.from()).isEqualTo(LocalDate.of(2026, 8, 1));
			assertThat(m.to()).isEqualTo(LocalDate.of(2026, 8, 31));
		});
		assertThat(result.timepoints()).isEmpty();
	}

	@Test
	@DisplayName("두 달에 걸친 조회는 달마다 교집합으로 자른다")
	void spansTwoMonths() {
		ChatMetricAssembler.Assembled result = assemble("2026-08-15", "2026-09-10",
				row("2026-08", 9_000_000L), row("2026-09", 7_000_000L));

		assertThat(metric(result, "POS_SALES_2026_08").label()).isEqualTo("8월 15일~8월 31일 매출(POS 기준)");
		assertThat(metric(result, "POS_SALES_2026_08").to()).isEqualTo(LocalDate.of(2026, 8, 31));
		assertThat(metric(result, "POS_SALES_2026_09").label()).isEqualTo("9월 1일~9월 10일 매출(POS 기준)");
		assertThat(metric(result, "POS_SALES_2026_09").from()).isEqualTo(LocalDate.of(2026, 9, 1));
	}

	@Test
	@DisplayName("라벨대로 날짜를 말한 문장이 교차검증을 통과한다")
	void verifierAcceptsSentencesCitingTheLabel() {
		ChatMetricAssembler.Assembled day = assemble("2026-09-25", "2026-09-25", row("2026-09", 546_000L));
		assertThat(verifier.verify(new GeneratedSummary(
				"9월 25일 매출(POS 기준)은 546,000원이에요.", List.of(), List.of()),
				day.metrics(), day.timepoints()).passed()).isTrue();

		ChatMetricAssembler.Assembled range = assemble("2026-09-01", "2026-09-26", row("2026-09", 20_316_500L));
		assertThat(verifier.verify(new GeneratedSummary(
				"9월 1일~9월 26일 매출(POS 기준)은 20,316,500원이에요.", List.of(), List.of()),
				range.metrics(), range.timepoints()).passed()).isTrue();
	}

	@Test
	@DisplayName("조회하지 않은 날을 말하면 여전히 잡힌다")
	void verifierStillRejectsOtherDays() {
		ChatMetricAssembler.Assembled day = assemble("2026-09-25", "2026-09-25", row("2026-09", 546_000L));

		assertThat(verifier.verify(new GeneratedSummary(
				"9월 24일 매출(POS 기준)은 546,000원이에요.", List.of(), List.of()),
				day.metrics(), day.timepoints()).passed()).isFalse();
	}
}
