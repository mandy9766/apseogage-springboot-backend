package com.ssafy.apseogage.simulation.ai.chat.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.chat.domain.ChatAnswer;
import com.ssafy.apseogage.simulation.ai.chat.presentation.ChatAnswerResponse;
import com.ssafy.apseogage.simulation.ai.summary.domain.MetricUnit;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityStatus;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.SourceType;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolBasis;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolResult;
import com.ssafy.apseogage.simulation.ai.whatif.domain.BalanceChart;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 상권 인사이트의 지표·그래프·이어서 물어보기 (Spec 2026-09-27-chat-agent-and-area-insights).
 *
 * <p>payload 는 Tool 이 실제로 담는 키다 ({@code CommercialAreaInsightToolsIntegrationTest} 가 Tool 쪽을 본다).
 */
class AreaInsightAnswersTest {

	private static final ToolBasis BASIS = new ToolBasis(14L, null);
	private static final OffsetDateTime AT = OffsetDateTime.of(2026, 9, 16, 10, 0, 0, 0, ZoneOffset.ofHours(9));

	private static Map<String, Object> evidence(String regionCode, String regionName, String from, String to) {
		Map<String, Object> p = new LinkedHashMap<>();
		p.put("adminDongCode", regionCode);
		p.put("adminDongName", regionName);
		p.put("ourDongCode", "11680640");
		p.put("ourDongName", "역삼1동");
		p.put("guName", "강남구");
		p.put("serviceIndustryCode", "CS100001");
		p.put("serviceIndustryName", "한식음식점");
		p.put("baseYearQuarter", "20262");
		p.put("periodFrom", from);
		p.put("periodTo", to);
		p.put("provider", "서울열린데이터광장");
		p.put("dataset", "서울시 상권분석서비스(추정매출-행정동)");
		p.put("datasetUrl", "https://data.seoul.go.kr/dataList/OA-22175/S/1/datasetView.do");
		p.put("sourceUpdatedAt", AT);
		p.put("retrievedAt", AT);
		p.put("freshness", "CURRENT");
		return p;
	}

	private static Map<String, Object> row(String name, long perStore, int stores) {
		Map<String, Object> r = new LinkedHashMap<>();
		r.put("adminDongName", name);
		r.put("perStoreMonthlySales", perStore);
		r.put("storeCount", stores);
		return r;
	}

	static Map<String, Object> ranking() {
		Map<String, Object> p = evidence("11680", "강남구", "2026-04-01", "2026-06-30");
		p.put("rows", List.of(row("역삼2동", 40_000_000L, 10), row("신사동", 30_000_000L, 10),
				row("역삼1동", 20_000_000L, 4)));
		p.put("position", 3);
		p.put("total", 3);
		p.put("ourPerStore", 20_000_000L);
		p.put("topPerStore", 40_000_000L);
		p.put("topDongName", "역삼2동");
		p.put("guAverage", 30_000_000L);
		return p;
	}

	static Map<String, Object> trend(String firstBasis) {
		Map<String, Object> p = evidence("11680640", "역삼1동", "2025-04-01", "2026-03-31");
		p.put("twinVersion", 15L);
		p.put("quarters", List.of(
				quarter("20252", "2025년 2분기", 11_000_000L, 30_000_000L, firstBasis),
				quarter("20261", "2026년 1분기", 14_000_000L, 27_000_000L, "POS")));
		p.put("areaChangeRate", new BigDecimal("27.3"));
		p.put("storeChangeRate", new BigDecimal("-10.0"));
		p.put("areaLast", 14_000_000L);
		p.put("storeLast", 27_000_000L);
		p.put("quarterCount", 2);
		return p;
	}

	private static Map<String, Object> quarter(String code, String label, long area, long store, String basis) {
		Map<String, Object> q = new LinkedHashMap<>();
		q.put("baseYearQuarter", code);
		q.put("label", label);
		q.put("areaPerStore", area);
		q.put("storeMonthly", store);
		q.put("storeBasis", basis);
		return q;
	}

	static Map<String, Object> expansion() {
		Map<String, Object> p = evidence("11", "서울특별시", "2026-04-01", "2026-06-30");
		Map<String, Object> a = row("성수1가1동", 50_000_000L, 3);
		a.put("label", "성동구 성수1가1동");
		Map<String, Object> b = row("합정동", 25_000_000L, 4);
		b.put("label", "마포구 합정동");
		p.put("candidates", List.of(a, b));
		p.put("ourPerStore", 20_000_000L);
		p.put("ourStoreCount", 4);
		p.put("medianStoreCount", 4);
		return p;
	}

	private static SummaryMetric metric(List<SummaryMetric> metrics, String code) {
		return metrics.stream().filter(m -> m.code().equals(code)).findFirst().orElseThrow();
	}

	@Test
	@DisplayName("순위 — 지표 5종과 막대 그래프(우리 동 강조)")
	void ranking_metricsAndChart() {
		List<SummaryMetric> metrics = AreaInsightAnswers.metrics(ToolCode.COMMERCIAL_AREA_RANKING, ranking());

		assertThat(metrics).extracting(SummaryMetric::code).containsExactly("AREA_RANK_POSITION", "AREA_RANK_TOTAL",
				"AREA_RANK_OUR_PER_STORE", "AREA_RANK_TOP_PER_STORE", "AREA_RANK_GU_AVERAGE");
		assertThat(metric(metrics, "AREA_RANK_POSITION").unit()).isEqualTo(MetricUnit.COUNT);
		assertThat(metric(metrics, "AREA_RANK_POSITION").value()).isEqualByComparingTo("3");
		assertThat(metric(metrics, "AREA_RANK_TOP_PER_STORE").label()).contains("역삼2동");
		assertThat(metric(metrics, "AREA_RANK_GU_AVERAGE").value()).isEqualByComparingTo("30000000");

		BalanceChart chart = AreaInsightAnswers.chart(ToolCode.COMMERCIAL_AREA_RANKING, ranking());
		assertThat(chart.kind()).isEqualTo("AREA_RANKING");
		assertThat(chart.months()).containsExactly("역삼2동", "신사동", "역삼1동");
		assertThat(chart.series()).singleElement().satisfies(s -> {
			assertThat(s.key()).isEqualTo("AREA_PER_STORE_SALES");
			assertThat(s.values()).containsExactly(40_000_000L, 30_000_000L, 20_000_000L);
		});
		assertThat(chart.highlight()).isEqualTo(2);
		assertThat(chart.reserve()).isNull();
	}

	@Test
	@DisplayName("추세 — 변화율은 크기만 값에, 방향은 라벨에. 두 선, 강조 없음")
	void trend_metricsAndChart() {
		List<SummaryMetric> metrics = AreaInsightAnswers.metrics(ToolCode.COMMERCIAL_AREA_TREND, trend("POS"));

		assertThat(metric(metrics, "AREA_TREND_AREA_CHANGE").value()).isEqualByComparingTo("27.3");
		assertThat(metric(metrics, "AREA_TREND_AREA_CHANGE").label()).contains("늘어난 비율");
		assertThat(metric(metrics, "AREA_TREND_STORE_CHANGE").value()).isEqualByComparingTo("10.0");
		assertThat(metric(metrics, "AREA_TREND_STORE_CHANGE").label()).contains("줄어든 비율");
		assertThat(metric(metrics, "AREA_TREND_STORE_LAST").label()).contains("2026년 1분기").contains("POS 기준");
		assertThat(metric(metrics, "AREA_TREND_QUARTERS").value()).isEqualByComparingTo("2");
		assertThat(AreaInsightAnswers.limitations(ToolCode.COMMERCIAL_AREA_TREND, trend("POS"))).isEmpty();
		assertThat(AreaInsightAnswers.limitations(ToolCode.COMMERCIAL_AREA_TREND, trend("DEPOSIT")))
				.containsExactly(AreaInsightAnswers.MIXED_STORE_BASIS);

		BalanceChart chart = AreaInsightAnswers.chart(ToolCode.COMMERCIAL_AREA_TREND, trend("POS"));
		assertThat(chart.kind()).isEqualTo("AREA_TREND");
		assertThat(chart.months()).containsExactly("2025년 2분기", "2026년 1분기");
		assertThat(chart.series()).extracting(BalanceChart.Series::key)
				.containsExactly("AREA_PER_STORE_SALES", "STORE_MONTHLY_SALES");
		assertThat(chart.series().get(1).values()).containsExactly(30_000_000L, 27_000_000L);
		assertThat(chart.highlight()).isNull();
	}

	@Test
	@DisplayName("2호점 — 후보별 지표·한계, 마지막 칸이 우리 동네(강조)")
	void expansion_metricsAndChart() {
		List<SummaryMetric> metrics = AreaInsightAnswers.metrics(ToolCode.COMMERCIAL_AREA_EXPANSION, expansion());

		assertThat(metrics).extracting(SummaryMetric::code).containsExactly(
				"AREA_EXPANSION_1_PER_STORE", "AREA_EXPANSION_1_STORE_COUNT",
				"AREA_EXPANSION_2_PER_STORE", "AREA_EXPANSION_2_STORE_COUNT",
				"AREA_EXPANSION_OUR_PER_STORE", "AREA_EXPANSION_MEDIAN_STORE_COUNT");
		assertThat(metric(metrics, "AREA_EXPANSION_1_PER_STORE").label()).contains("성동구 성수1가1동");
		assertThat(AreaInsightAnswers.limitations(ToolCode.COMMERCIAL_AREA_EXPANSION, expansion()))
				.containsExactly("매출과 경쟁 점포 수만 본 순위예요. 임대료·유동인구는 반영하지 않았어요.");

		BalanceChart chart = AreaInsightAnswers.chart(ToolCode.COMMERCIAL_AREA_EXPANSION, expansion());
		assertThat(chart.kind()).isEqualTo("AREA_EXPANSION");
		assertThat(chart.months()).containsExactly("성동구 성수1가1동", "마포구 합정동", "우리 동네 역삼1동");
		assertThat(chart.series()).extracting(BalanceChart.Series::key)
				.containsExactly("AREA_PER_STORE_SALES", "AREA_STORE_COUNT");
		assertThat(chart.series().get(1).values()).containsExactly(3L, 4L, 4L);
		assertThat(chart.highlight()).isEqualTo(2);
	}

	@Test
	@DisplayName("조립 — 추세는 상권 출처와 내 가게 출처를 나눠 가리킨다")
	void assembler_trendSplitsSources() {
		ChatMetricAssembler.Assembled assembled = new ChatMetricAssembler().assemble(
				List.of(ToolResult.succeeded(ToolCode.COMMERCIAL_AREA_TREND, trend("POS"), BASIS, 5L)));

		assertThat(assembled.sources()).extracting(s -> s.type())
				.containsExactly(SourceType.EXTERNAL, SourceType.STORE);
		assertThat(assembled.sources().get(1).version()).isEqualTo(15L);
		assertThat(assembled.sourceIdsByMetric().get("AREA_TREND_STORE_LAST")).containsExactly("src_2");
		assertThat(assembled.sourceIdsByMetric().get("AREA_TREND_AREA_LAST")).containsExactly("src_1");
	}

	@Test
	@DisplayName("조립 — 2호점 한계를 Backend 사실로 싣는다")
	void assembler_expansionLimitation() {
		ChatMetricAssembler.Assembled assembled = new ChatMetricAssembler().assemble(
				List.of(ToolResult.succeeded(ToolCode.COMMERCIAL_AREA_EXPANSION, expansion(), BASIS, 5L)));

		assertThat(assembled.limitations()).contains(AreaInsightAnswers.EXPANSION_BASIS);
		assertThat(assembled.sources()).singleElement().satisfies(s -> {
			assertThat(s.type()).isEqualTo(SourceType.EXTERNAL);
			assertThat(s.external().regionName()).isEqualTo("서울특별시");
		});
	}

	@Test
	@DisplayName("응답 — 그래프에 highlight 가 실린다. 가정 계산 그래프는 null")
	void response_highlight() {
		ChatAnswer base = ChatAnswer.unavailable(List.of(), List.of(), BASIS, List.of());
		ChatAnswer withArea = AreaInsightAnswers.attach(base,
				List.of(ToolResult.succeeded(ToolCode.COMMERCIAL_AREA_RANKING, ranking(), BASIS, 5L)));

		ChatAnswerResponse.Chart chart = ChatAnswerResponse.from(withArea, 1L).chart();
		assertThat(chart.kind()).isEqualTo("AREA_RANKING");
		assertThat(chart.highlight()).isEqualTo(2);
		assertThat(ChatAnswerResponse.from(withArea, 1L).collect()).isNull();

		ChatAnswer whatIf = base.withWhatIf(new BalanceChart(BalanceChart.MONTHLY_BALANCE, List.of("2026-10"),
				List.of(new BalanceChart.Series("PLAN", "이 계획", List.of(1L))), null), List.of());
		assertThat(ChatAnswerResponse.from(whatIf, 1L).chart().highlight()).isNull();
		assertThat(AreaInsightAnswers.attach(whatIf,
				List.of(ToolResult.succeeded(ToolCode.COMMERCIAL_AREA_RANKING, ranking(), BASIS, 5L))).chart().kind())
				.as("이미 그래프가 있으면 바꾸지 않는다").isEqualTo("MONTHLY_BALANCE");
	}

	@Test
	@DisplayName("이어서 물어보기 — 순위·추세·2호점 중 방금 답하지 않은 것")
	void followUps() {
		Map<CapabilityCode, CapabilityStatus> all = Map.of(
				CapabilityCode.STORE_FINANCIAL_READ, CapabilityStatus.AVAILABLE,
				CapabilityCode.COMMERCIAL_AREA_READ, CapabilityStatus.AVAILABLE);

		assertThat(FollowUpFilter.withTemplates(
				List.of(ToolResult.succeeded(ToolCode.COMMERCIAL_AREA_RANKING, ranking(), BASIS, 5L)), all, List.of()))
				.containsExactly("동네 한식 시장이랑 우리 가게 추세 비교해줘", "2호점 내면 어디가 좋아?");
		assertThat(FollowUpFilter.withTemplates(
				List.of(ToolResult.succeeded(ToolCode.COMMERCIAL_AREA_EXPANSION, expansion(), BASIS, 5L)), all, List.of()))
				.containsExactly("강남구에서 우리 동네는 몇 등이야?", "동네 한식 시장이랑 우리 가게 추세 비교해줘");
		// 내 가게 금융을 쓸 수 없으면 추세 질문을 권하지 않는다.
		assertThat(FollowUpFilter.withTemplates(
				List.of(ToolResult.succeeded(ToolCode.COMMERCIAL_AREA_RANKING, ranking(), BASIS, 5L)),
				Map.of(CapabilityCode.COMMERCIAL_AREA_READ, CapabilityStatus.AVAILABLE), List.of()))
				.containsExactly("2호점 내면 어디가 좋아?");
	}
}
