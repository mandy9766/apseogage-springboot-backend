package com.ssafy.apseogage.simulation.ai.commercialarea;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.PostgresTestSupport;
import com.ssafy.apseogage.simulation.ai.commercialarea.application.CommercialAreaProfileService;
import com.ssafy.apseogage.simulation.ai.commercialarea.domain.CommercialAreaDataset;
import com.ssafy.apseogage.simulation.ai.commercialarea.domain.CommercialAreaStat;
import com.ssafy.apseogage.simulation.ai.commercialarea.domain.YearQuarter;
import com.ssafy.apseogage.simulation.ai.commercialarea.infrastructure.JdbcCommercialAreaRepository;
import com.ssafy.apseogage.simulation.ai.toolgateway.application.ToolExecutor;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityReason;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityStatus;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ReadOnlyTool;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolBasis;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCallRequest;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolResult;
import com.ssafy.apseogage.simulation.ai.toolgateway.infrastructure.CommercialAreaExpansionTool;
import com.ssafy.apseogage.simulation.ai.toolgateway.infrastructure.CommercialAreaRankingTool;
import com.ssafy.apseogage.simulation.ai.toolgateway.infrastructure.CommercialAreaTrendTool;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

/**
 * 상권 인사이트 3종 — 순위·추세·2호점 (Spec 2026-09-27-chat-agent-and-area-insights).
 *
 * <p>실제 SQL(구·서울 접두어 조회, 최근 분기 이력)과 Tool 이 확정하는 순위·평균·중앙값·변화율·Top 5 를 함께 본다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class CommercialAreaInsightToolsIntegrationTest {

	private static final long USER_ID = 7L;
	private static final long BUSINESS_ID = 77L;
	private static final long STORE_ID = 42L;
	private static final String KOREAN_FOOD = "CS100001";
	private static final String YEOKSAM1 = "11680640";

	private static final OffsetDateTime NOW = OffsetDateTime.of(2026, 9, 16, 10, 0, 0, 0, ZoneOffset.ofHours(9));
	private static final Clock CLOCK = Clock.fixed(NOW.toInstant(), ZoneId.of("Asia/Seoul"));

	private static final CommercialAreaDataset DATASET = new CommercialAreaDataset(
			"서울열린데이터광장", "서울시 상권분석서비스(추정매출-행정동)",
			"https://data.seoul.go.kr/dataList/OA-22175/S/1/datasetView.do", "공공누리 1유형");

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private JdbcCommercialAreaRepository repository;

	@Autowired
	private CommercialAreaProfileService profileService;

	@Autowired
	private ToolExecutor toolExecutor;

	@BeforeEach
	@AfterEach
	void clean() {
		jdbc.sql("DELETE FROM simulation.business_commercial_profile").update();
		jdbc.sql("DELETE FROM simulation.commercial_area_stat").update();
		jdbc.sql("DELETE FROM simulation.commercial_area_dataset").update();
	}

	/** 점포당 월평균이 {@code perStore} 가 되도록 분기 총매출을 만든다. */
	private static CommercialAreaStat stat(String dong, String name, String quarter, long perStore, Integer stores) {
		long total = stores == null ? perStore * 30 : perStore * stores * 3;
		return new CommercialAreaStat(dong, name, KOREAN_FOOD, "한식음식점", YearQuarter.parse(quarter), total, 1_000L,
				stores, stores == null ? null : YearQuarter.parse(quarter), NOW.minusMonths(1), DATASET);
	}

	private void load(List<CommercialAreaStat> stats) {
		long datasetId = repository.upsertDataset(DATASET, NOW);
		repository.upsertStats(datasetId, stats, NOW);
	}

	private static AiRequestContext context() {
		return new AiRequestContext(USER_ID, BUSINESS_ID, STORE_ID, null, ToolBasis.ofTwin(14L), true,
				Map.of(CapabilityCode.COMMERCIAL_AREA_READ, CapabilityStatus.AVAILABLE));
	}

	/**
	 * 2026년 2분기 서울 한식 — 강남구 3개 동(점포 수 없는 논현1동 제외) + 다른 구.
	 *
	 * <p>점포 수 정렬: 2,3,3,3,4,4,4,4,5,5,5,10,10,30 (14개) → 아래쪽 중앙값 = 4.
	 */
	private void loadLatestQuarter() {
		load(List.of(
				stat(YEOKSAM1, "역삼1동", "20261", 19_000_000L, 4),
				stat(YEOKSAM1, "역삼1동", "20262", 20_000_000L, 4),
				stat("11680650", "역삼2동", "20262", 40_000_000L, 10),
				stat("11680510", "신사동", "20262", 30_000_000L, 10),
				stat("11680521", "논현1동", "20262", 99_000_000L, null),
				stat("11440660", "서교동", "20262", 200_000_000L, 2),
				stat("11440680", "합정동", "20262", 25_000_000L, 4),
				stat("11440690", "망원1동", "20262", 35_000_000L, 5),
				stat("11200650", "성수1가1동", "20262", 50_000_000L, 3),
				stat("11110615", "종로1가동", "20262", 90_000_000L, 30),
				stat("11650531", "방배1동", "20262", 14_000_000L, 5),
				stat("11710562", "잠실2동", "20262", 12_000_000L, 4),
				stat("11740520", "암사1동", "20262", 10_000_000L, 3),
				stat("11740530", "암사2동", "20262", 45_000_000L, 5),
				stat("11530520", "구로1동", "20262", 15_000_000L, 3),
				stat("11620525", "보라매동", "20262", 18_000_000L, 4)));
		profileService.confirm(BUSINESS_ID, USER_ID, YEOKSAM1, KOREAN_FOOD);
	}

	@Test
	@DisplayName("순위 — 같은 구·최신 분기 동을 점포당 월평균 내림차순, 우리 순위·총수·1위·구 평균")
	void ranking() {
		loadLatestQuarter();

		Map<String, Object> p = new CommercialAreaRankingTool(repository, CLOCK, 3).read(context(), Map.of());

		assertThat(p.get("baseYearQuarter")).isEqualTo("20262");
		assertThat(p.get("adminDongCode")).as("근거 지역은 구").isEqualTo("11680");
		assertThat(p.get("adminDongName")).isEqualTo("강남구");
		assertThat(p.get("ourDongName")).isEqualTo("역삼1동");
		@SuppressWarnings("unchecked")
		List<Map<String, Object>> rows = (List<Map<String, Object>>) p.get("rows");
		assertThat(rows).extracting(r -> r.get("adminDongName"))
				.as("점포 수 없는 논현1동·다른 구는 빠진다")
				.containsExactly("역삼2동", "신사동", "역삼1동");
		assertThat(p.get("position")).isEqualTo(3);
		assertThat(p.get("total")).isEqualTo(3);
		assertThat(p.get("ourPerStore")).isEqualTo(20_000_000L);
		assertThat(p.get("topPerStore")).isEqualTo(40_000_000L);
		assertThat(p.get("topDongName")).isEqualTo("역삼2동");
		assertThat(p.get("guAverage")).as("(40+30+20)/3 백만").isEqualTo(30_000_000L);
	}

	@Test
	@DisplayName("2호점 — 우리 동 제외·점포 3 이상·중앙값 이하, 점포당 매출 내림차순 Top 5")
	void expansion() {
		loadLatestQuarter();

		Map<String, Object> p = new CommercialAreaExpansionTool(repository, CLOCK, 3).read(context(), Map.of());

		assertThat(p.get("medianStoreCount")).isEqualTo(4);
		assertThat(p.get("adminDongName")).isEqualTo("서울특별시");
		@SuppressWarnings("unchecked")
		List<Map<String, Object>> candidates = (List<Map<String, Object>>) p.get("candidates");
		// 우리 동(4곳, 2천만원)은 조건에 맞지만 뺀다. 서교동(2곳)·망원1동·암사2동(5곳)·종로(30곳)는 조건 밖.
		// 6곳 중 가장 낮은 암사1동(1천만원)이 Top 5 에서 빠진다.
		assertThat(candidates).extracting(c -> c.get("label")).containsExactly(
				"성동구 성수1가1동", "마포구 합정동", "관악구 보라매동", "구로구 구로1동", "송파구 잠실2동");
		assertThat(candidates).extracting(c -> c.get("perStoreMonthlySales"))
				.containsExactly(50_000_000L, 25_000_000L, 18_000_000L, 15_000_000L, 12_000_000L);
		assertThat(candidates).extracting(c -> c.get("storeCount")).containsExactly(3, 4, 4, 3, 4);
		assertThat(p.get("ourPerStore")).isEqualTo(20_000_000L);
		assertThat(p.get("ourStoreCount")).isEqualTo(4);
	}

	@Test
	@DisplayName("추세 — 동네·가게 값이 모두 있는 완결 분기만, 12개월 이하로 나눠 조회, 첫→마지막 변화율")
	void trend() {
		List<CommercialAreaStat> stats = new ArrayList<>();
		stats.add(stat(YEOKSAM1, "역삼1동", "20244", 9_000_000L, 10));
		String[] quarters = {"20251", "20252", "20253", "20254", "20261", "20262"};
		for (int i = 0; i < quarters.length; i++) {
			stats.add(stat(YEOKSAM1, "역삼1동", quarters[i], 10_000_000L + i * 1_000_000L, 10));
		}
		load(stats);
		profileService.confirm(BUSINESS_ID, USER_ID, YEOKSAM1, KOREAN_FOOD);

		FakeFinancial financial = new FakeFinancial();
		// 2025Q1 자료 없음 → 빠짐.
		financial.month("2025-04", 30_000_000L, 1L).month("2025-05", 30_000_000L, 1L).month("2025-06", 30_000_000L, 1L);
		// 2025Q3 한 달 POS 없음 → 입금 기준.
		financial.month("2025-07", 31_000_000L, 31_000_000L).month("2025-08", null, 32_000_000L)
				.month("2025-09", 33_000_000L, 33_000_000L);
		financial.month("2025-10", 32_000_000L, 1L).month("2025-11", 32_000_000L, 1L).month("2025-12", 32_000_000L, 1L);
		financial.month("2026-01", 33_000_000L, 1L).month("2026-02", 33_000_000L, 1L).month("2026-03", 33_000_000L, 1L);
		// 2026Q2 한 달 매출 0 → 완결 아님.
		financial.month("2026-04", 34_000_000L, 1L).month("2026-05", null, 0L).month("2026-06", 34_000_000L, 1L);

		Map<String, Object> p = new CommercialAreaTrendTool(repository, CLOCK, 3, financial).read(context(), Map.of());

		assertThat(financial.calls).as("18개월을 12개월 이하로 나눈다")
				.containsExactly("2025-01-01~2025-12-31", "2026-01-01~2026-06-30");
		@SuppressWarnings("unchecked")
		List<Map<String, Object>> rows = (List<Map<String, Object>>) p.get("quarters");
		assertThat(rows).extracting(r -> r.get("label"))
				.containsExactly("2025년 2분기", "2025년 3분기", "2025년 4분기", "2026년 1분기");
		assertThat(rows).extracting(r -> r.get("storeBasis")).containsExactly("POS", "DEPOSIT", "POS", "POS");
		assertThat(rows).extracting(r -> r.get("storeMonthly"))
				.containsExactly(30_000_000L, 32_000_000L, 32_000_000L, 33_000_000L);
		assertThat(rows).extracting(r -> r.get("areaPerStore"))
				.containsExactly(11_000_000L, 12_000_000L, 13_000_000L, 14_000_000L);
		assertThat(p.get("areaChangeRate")).as("(14-11)/11").isEqualTo(new BigDecimal("27.3"));
		assertThat(p.get("storeChangeRate")).as("(33-30)/30").isEqualTo(new BigDecimal("10.0"));
		assertThat(p.get("areaLast")).isEqualTo(14_000_000L);
		assertThat(p.get("storeLast")).isEqualTo(33_000_000L);
		assertThat(p.get("quarterCount")).isEqualTo(4);
		assertThat(p.get("periodFrom")).isEqualTo("2025-04-01");
		assertThat(p.get("periodTo")).isEqualTo("2026-03-31");
		assertThat(p.get("twinVersion")).isEqualTo(14L);
	}

	@Test
	@DisplayName("추세 — 완결 분기가 2개 미만이면 빈 결과다")
	void trendNeedsTwoQuarters() {
		load(List.of(stat(YEOKSAM1, "역삼1동", "20261", 10_000_000L, 10),
				stat(YEOKSAM1, "역삼1동", "20262", 11_000_000L, 10)));
		profileService.confirm(BUSINESS_ID, USER_ID, YEOKSAM1, KOREAN_FOOD);
		FakeFinancial financial = new FakeFinancial()
				.month("2026-01", 1L, 1L).month("2026-02", 1L, 1L).month("2026-03", 1L, 1L);

		assertThat(new CommercialAreaTrendTool(repository, CLOCK, 3, financial).read(context(), Map.of())).isEmpty();
	}

	@Test
	@DisplayName("프로필이 없으면 세 Tool 모두 NO_DATA_AVAILABLE — 미연동이 아니다")
	void noProfileIsNoData() {
		load(List.of(stat(YEOKSAM1, "역삼1동", "20262", 20_000_000L, 4)));

		List<ToolResult> results = toolExecutor.execute(context(), List.of(
				ToolCallRequest.of(ToolCode.COMMERCIAL_AREA_RANKING),
				ToolCallRequest.of(ToolCode.COMMERCIAL_AREA_TREND),
				ToolCallRequest.of(ToolCode.COMMERCIAL_AREA_EXPANSION)));

		assertThat(results).hasSize(3).allSatisfy(r -> {
			assertThat(r.usable()).isTrue();
			assertThat(r.warning().code()).isEqualTo(CapabilityReason.NO_DATA_AVAILABLE);
		});
	}

	/** {@code FIN-I02} 를 흉내 낸다 — 요청 구간 안의 달만 돌려주고 호출 구간을 기록한다. */
	private static final class FakeFinancial implements ReadOnlyTool {

		private final Map<String, Map<String, Object>> months = new LinkedHashMap<>();
		private final List<String> calls = new ArrayList<>();

		FakeFinancial month(String month, Long posSales, Long sales) {
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("month", month);
			row.put("posSales", posSales);
			row.put("sales", sales);
			months.put(month, row);
			return this;
		}

		@Override
		public ToolCode code() {
			return ToolCode.STORE_FINANCIAL_READ;
		}

		@Override
		public Map<String, Object> read(AiRequestContext context, Map<String, String> params) {
			String from = params.get("from");
			String to = params.get("to");
			calls.add(from + "~" + to);
			List<Map<String, Object>> rows = months.values().stream()
					.filter(r -> ((String) r.get("month")).compareTo(from.substring(0, 7)) >= 0
							&& ((String) r.get("month")).compareTo(to.substring(0, 7)) <= 0)
					.toList();
			Map<String, Object> payload = new LinkedHashMap<>();
			payload.put("from", from);
			payload.put("to", to);
			payload.put("twinVersion", 14L);
			payload.put("asOf", "2026-09-15T00:00:00+09:00");
			payload.put("monthly", rows);
			return payload;
		}
	}
}
