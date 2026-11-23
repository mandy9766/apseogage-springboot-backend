package com.ssafy.apseogage.simulation.ai.chat;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.chat.application.ChatMetricAssembler;
import com.ssafy.apseogage.simulation.ai.summary.application.FigureExtractor;
import com.ssafy.apseogage.simulation.ai.summary.application.SummaryVerifier;
import com.ssafy.apseogage.simulation.ai.summary.domain.GeneratedSummary;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolBasis;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolResult;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 순위 지표·평균 대비 지표 (Spec 2026-09-26-chat-accuracy-and-tone 1·3).
 *
 * <p>0926 20:15 운영: "올해 장사가 제일 잘 된 달?" 에 "2026년 1월(23,725,515원)" — 실제 2026년 최대는
 * 7월 25,987,766원(입금 기준)이다. 서버가 월별 수치만 주고 최대 달을 모델이 골랐다. 이제 서버가 고른다.
 */
class ChatMetricAssemblerRankingTest {

	private final ChatMetricAssembler assembler = new ChatMetricAssembler();
	private final SummaryVerifier verifier = new SummaryVerifier(new FigureExtractor());

	/** 운영 business 7 의 2026년 입금 기준 매출 모양 — 1월 23,725,515원, 7월 25,987,766원이 최대. */
	private static final long[] SALES_2026 = {
			23_725_515L, 21_000_000L, 22_500_000L, 22_800_000L, 23_100_000L, 24_000_000L,
			25_987_766L, 24_500_000L, 30_000_000L};

	private static Map<String, Object> row(String month, long sales, Long posSales, long net) {
		Map<String, Object> row = new LinkedHashMap<>();
		row.put("month", month);
		row.put("cashIn", sales + 1_000_000L);
		row.put("cashOut", sales + 1_000_000L - net);
		row.put("netCashFlow", net);
		row.put("sales", sales);
		row.put("posSales", posSales);
		return row;
	}

	private ChatMetricAssembler.Assembled assemble(String from, String to, String asOf, List<Map<String, Object>> rows) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("from", from);
		payload.put("to", to);
		payload.put("twinVersion", 4L);
		payload.put("asOf", asOf);
		payload.put("monthly", new ArrayList<>(rows));
		return assembler.assemble(List.of(ToolResult.succeeded(
				ToolCode.STORE_FINANCIAL_READ, payload, new ToolBasis(4L, null), 12L)));
	}

	/** 2026년 1~9월, 9월은 26일까지(진행 중). POS 매출 없음 — 입금 기준. */
	private ChatMetricAssembler.Assembled year2026(boolean withPos) {
		List<Map<String, Object>> rows = new ArrayList<>();
		for (int i = 0; i < SALES_2026.length; i++) {
			// POS 는 입금보다 1,000원 많게 둔다 — 어느 기준을 골랐는지 값으로 가린다.
			rows.add(row(YearMonth.of(2026, i + 1).toString(), SALES_2026[i],
					withPos ? SALES_2026[i] + 1_000L : null, 1_000_000L + i * 10_000L));
		}
		return assemble("2026-01-01", "2026-09-26", "2026-09-26T09:00:00+09:00", rows);
	}

	private static Optional<SummaryMetric> find(ChatMetricAssembler.Assembled a, String code) {
		return a.metrics().stream().filter(m -> m.code().equals(code)).findFirst();
	}

	private static SummaryMetric metric(ChatMetricAssembler.Assembled a, String code) {
		return find(a, code).orElseThrow(() -> new AssertionError(code + " 가 없다"));
	}

	@Test
	@DisplayName("2026년 1~9월 — 매출이 가장 많은 달은 7월이다. 진행 중인 9월(더 큼)은 넣지 않는다")
	void bestMonthIsJulyAndInProgressMonthExcluded() {
		ChatMetricAssembler.Assembled a = year2026(false);

		SummaryMetric best = metric(a, "SALES_BEST_MONTH");
		assertThat(best.value()).isEqualByComparingTo(BigDecimal.valueOf(25_987_766L));
		assertThat(best.label()).isEqualTo("조회 기간 중 매출(입금 기준)이 가장 많은 달(2026년 7월)");
		assertThat(best.from()).isEqualTo(LocalDate.of(2026, 7, 1));
		assertThat(best.to()).isEqualTo(LocalDate.of(2026, 7, 31));

		SummaryMetric worst = metric(a, "SALES_WORST_MONTH");
		assertThat(worst.value()).isEqualByComparingTo(BigDecimal.valueOf(21_000_000L));
		assertThat(worst.label()).contains("가장 적은 달(2026년 2월)");

		// 순현금흐름은 달마다 1만원씩 늘린다 — 끝난 달 중 최대는 8월, 최소는 1월.
		assertThat(metric(a, "NET_CASH_FLOW_BEST_MONTH").label())
				.isEqualTo("조회 기간 중 순현금흐름이 가장 많은 달(2026년 8월)");
		assertThat(metric(a, "NET_CASH_FLOW_WORST_MONTH").from()).isEqualTo(LocalDate.of(2026, 1, 1));
	}

	@Test
	@DisplayName("순위 지표를 인용한 답(2026년 7월)은 교차검증을 통과한다")
	void verifierAcceptsRankedMonth() {
		ChatMetricAssembler.Assembled a = year2026(false);

		assertThat(verifier.verify(new GeneratedSummary(
				"2026년 7월이 장사가 가장 잘 된 달이에요. 그달 매출(입금 기준)은 25,987,766원이에요.",
				List.of(), List.of(), List.of()), a.metrics(), a.timepoints()).passed()).isTrue();
	}

	@Test
	@DisplayName("모든 끝난 달에 POS 매출이 있으면 POS 기준으로 고른다")
	void posBasisWhenEveryCompleteMonthHasPos() {
		ChatMetricAssembler.Assembled a = year2026(true);

		SummaryMetric best = metric(a, "SALES_BEST_MONTH");
		assertThat(best.value()).isEqualByComparingTo(BigDecimal.valueOf(25_988_766L));
		assertThat(best.label()).isEqualTo("조회 기간 중 매출(POS 기준)이 가장 많은 달(2026년 7월)");
	}

	@Test
	@DisplayName("POS 매출이 빠진 끝난 달이 있으면 입금 기준으로 고른다 — 두 기준을 섞지 않는다")
	void depositBasisWhenPosIsPartial() {
		List<Map<String, Object>> rows = List.of(
				row("2026-06", 24_000_000L, 30_000_000L, 1L),
				row("2026-07", 25_987_766L, null, 2L),
				row("2026-08", 24_500_000L, 24_600_000L, 3L));

		ChatMetricAssembler.Assembled a = assemble("2026-06-01", "2026-08-31", "2026-09-26T09:00:00+09:00", rows);

		assertThat(metric(a, "SALES_BEST_MONTH").label()).contains("매출(입금 기준)").contains("2026년 7월");
	}

	@Test
	@DisplayName("같은 값이면 이른 달이다")
	void tieGoesToEarlierMonth() {
		List<Map<String, Object>> rows = List.of(
				row("2026-05", 20_000_000L, null, 500_000L),
				row("2026-06", 25_000_000L, null, 500_000L),
				row("2026-07", 25_000_000L, null, 500_000L));

		ChatMetricAssembler.Assembled a = assemble("2026-05-01", "2026-07-31", "2026-09-26T09:00:00+09:00", rows);

		assertThat(metric(a, "SALES_BEST_MONTH").from()).isEqualTo(LocalDate.of(2026, 6, 1));
		assertThat(metric(a, "NET_CASH_FLOW_BEST_MONTH").from()).isEqualTo(LocalDate.of(2026, 5, 1));
		assertThat(metric(a, "NET_CASH_FLOW_WORST_MONTH").from()).isEqualTo(LocalDate.of(2026, 5, 1));
	}

	@Test
	@DisplayName("끝난 달이 2개 미만이면 순위 지표가 없다")
	void noRankingWithFewerThanTwoCompleteMonths() {
		List<Map<String, Object>> rows = List.of(
				row("2026-08", 24_500_000L, null, 1L),
				row("2026-09", 30_000_000L, null, 2L));

		ChatMetricAssembler.Assembled a = assemble("2026-08-01", "2026-09-26", "2026-09-26T09:00:00+09:00", rows);

		assertThat(a.metrics()).extracting(SummaryMetric::code)
				.doesNotContain("SALES_BEST_MONTH", "SALES_WORST_MONTH", "NET_CASH_FLOW_BEST_MONTH");
	}

	@Test
	@DisplayName("기준 시점을 모르면 끝난 달을 알 수 없어 순위·평균 지표를 만들지 않는다")
	void noAsOfNoRanking() {
		ChatMetricAssembler.Assembled a = assemble("2026-01-01", "2026-08-31", null, List.of(
				row("2026-06", 1L, null, 1L), row("2026-07", 2L, null, 2L), row("2026-08", 3L, null, 3L)));

		assertThat(a.metrics()).extracting(SummaryMetric::code)
				.doesNotContain("SALES_BEST_MONTH", "NET_CASH_FLOW_MONTHLY_AVERAGE");
	}

	// ── 평균 대비 (판단 질문) ────────────────────────────────────

	@Test
	@DisplayName("진행 중인 9월 순현금흐름 vs 앞 끝난 달 평균 — 차이는 크기, 방향과 진행 중은 라벨")
	void inProgressMonthVsAverage() {
		// 1~8월 순현금흐름 1,000,000 … 1,070,000 (평균 1,035,000), 9월 1,080,000.
		ChatMetricAssembler.Assembled a = year2026(false);

		SummaryMetric average = metric(a, "NET_CASH_FLOW_MONTHLY_AVERAGE");
		assertThat(average.value()).isEqualByComparingTo(BigDecimal.valueOf(1_035_000L));
		assertThat(average.label()).isEqualTo("최근 8개월 월평균 순현금흐름");
		assertThat(average.from()).isEqualTo(LocalDate.of(2026, 1, 1));
		assertThat(average.to()).isEqualTo(LocalDate.of(2026, 8, 31));

		SummaryMetric gap = metric(a, "NET_CASH_FLOW_VS_MONTHLY_AVERAGE");
		assertThat(gap.value()).isEqualByComparingTo(BigDecimal.valueOf(45_000L));
		assertThat(gap.label()).isEqualTo("9월(진행 중) 순현금흐름이 최근 8개월 월평균보다 더 남은 금액");
		assertThat(gap.from()).isEqualTo(LocalDate.of(2026, 9, 1));
		assertThat(gap.to()).isEqualTo(LocalDate.of(2026, 9, 26));

		assertThat(verifier.verify(new GeneratedSummary(
				"9월은 아직 진행 중이지만 최근 8개월 월평균보다 45,000원 더 남았어요.",
				List.of(), List.of(), List.of()), a.metrics(), a.timepoints()).passed()).isTrue();
	}

	@Test
	@DisplayName("끝난 달 12개 이상이면 최근 1년(12개)만 평균 내고, 끝난 마지막 달은 '진행 중' 이 아니다")
	void yearAverageForCompleteTarget() {
		List<Map<String, Object>> rows = new ArrayList<>();
		YearMonth start = YearMonth.of(2025, 7);
		for (int i = 0; i < 14; i++) {
			// 2025-07 은 평균에서 빠져야 한다 — 큰 값으로 둬서 섞이면 드러나게 한다.
			long net = i == 0 ? 99_000_000L : 1_000_000L;
			rows.add(row(start.plusMonths(i).toString(), 20_000_000L, null, i == 13 ? 400_000L : net));
		}

		ChatMetricAssembler.Assembled a = assemble("2025-07-01", "2026-08-31", "2026-09-26T09:00:00+09:00", rows);

		assertThat(metric(a, "NET_CASH_FLOW_MONTHLY_AVERAGE").value()).isEqualByComparingTo(BigDecimal.valueOf(1_000_000L));
		SummaryMetric gap = metric(a, "NET_CASH_FLOW_VS_MONTHLY_AVERAGE");
		assertThat(gap.label()).isEqualTo("8월 순현금흐름이 최근 1년 월평균보다 덜 남은 금액");
		assertThat(gap.value()).isEqualByComparingTo(BigDecimal.valueOf(600_000L));
	}

	@Test
	@DisplayName("평균 낼 끝난 달이 3개 미만이면 평균 대비 지표가 없다")
	void noGapWithFewerThanThreeCompleteMonths() {
		List<Map<String, Object>> rows = List.of(
				row("2026-07", 1L, null, 1_000_000L),
				row("2026-08", 1L, null, 1_000_000L),
				row("2026-09", 1L, null, 500_000L));

		ChatMetricAssembler.Assembled a = assemble("2026-07-01", "2026-09-26", "2026-09-26T09:00:00+09:00", rows);

		assertThat(a.metrics()).extracting(SummaryMetric::code)
				.doesNotContain("NET_CASH_FLOW_MONTHLY_AVERAGE", "NET_CASH_FLOW_VS_MONTHLY_AVERAGE");
	}
}
