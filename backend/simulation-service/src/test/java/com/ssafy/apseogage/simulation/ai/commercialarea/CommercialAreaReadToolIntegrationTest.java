package com.ssafy.apseogage.simulation.ai.commercialarea;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.PostgresTestSupport;
import com.ssafy.apseogage.simulation.ai.commercialarea.application.CommercialAreaProfileService;
import com.ssafy.apseogage.simulation.ai.commercialarea.domain.BusinessCommercialProfile;
import com.ssafy.apseogage.simulation.ai.commercialarea.domain.CommercialAreaDataset;
import com.ssafy.apseogage.simulation.ai.commercialarea.domain.CommercialAreaStat;
import com.ssafy.apseogage.simulation.ai.commercialarea.domain.YearQuarter;
import com.ssafy.apseogage.simulation.ai.commercialarea.infrastructure.JdbcCommercialAreaRepository;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityReason;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityStatus;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolBasis;
import com.ssafy.apseogage.simulation.ai.toolgateway.infrastructure.CommercialAreaReadTool;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

/**
 * 외부 상권 조회의 통합 검증 (AI-010-2, {@code S15P21A308-392}).
 *
 * <p>여기서 확인하는 것은 SQL 이 도는지가 아니라 <b>안 되어야 할 때 안 되는가</b>다 —
 * 남의 사업장 프로필로 답하지 않는가, 자료가 없을 때 예외 대신 빈 결과인가,
 * 분모가 0일 때 나누지 않는가.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class CommercialAreaReadToolIntegrationTest {

	private static final long USER_ID = 7L;
	private static final long BUSINESS_ID = 77L;
	private static final long OTHER_BUSINESS_ID = 99L;
	private static final long STORE_ID = 42L;
	private static final long TWIN_VERSION = 14L;

	private static final String SEONGSU = "11440700";
	private static final String GANGNAM = "11680510";
	private static final String KOREAN_FOOD = "CS100001";

	private static final OffsetDateTime NOW =
			OffsetDateTime.of(2026, 9, 16, 10, 0, 0, 0, ZoneOffset.ofHours(9));

	private static final CommercialAreaDataset DATASET = new CommercialAreaDataset(
			"서울열린데이터광장",
			"서울시 상권분석서비스(추정매출-행정동)",
			"https://data.seoul.go.kr/dataList/OA-22175/S/1/datasetView.do",
			"공공누리 1유형");

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private JdbcCommercialAreaRepository repository;

	@Autowired
	private CommercialAreaProfileService profileService;

	@Autowired
	private CommercialAreaReadTool tool;

	/**
	 * <b>뒤에도 지운다.</b> 같은 Spring 컨텍스트·같은 컨테이너를 다른 테스트가 재사용하고,
	 * {@code ReadToolIntegrationTest} 는 같은 {@code businessId} 를 쓴다. 남겨 두면
	 * 그쪽의 "프로필이 없다" 시나리오가 이 테스트의 프로필로 답하게 된다.
	 */
	@BeforeEach
	@AfterEach
	void clean() {
		jdbc.sql("DELETE FROM simulation.business_commercial_profile").update();
		jdbc.sql("DELETE FROM simulation.commercial_area_stat").update();
		jdbc.sql("DELETE FROM simulation.commercial_area_dataset").update();
	}

	// ────────────────────────────────────────────────────────────

	private CommercialAreaStat stat(String dong, String dongName, String quarter,
			long totalSales, Integer storeCount) {

		return new CommercialAreaStat(dong, dongName, KOREAN_FOOD, "한식음식점",
				YearQuarter.parse(quarter), totalSales, 300_000L,
				storeCount, storeCount == null ? null : YearQuarter.parse(quarter),
				NOW.minusMonths(1), DATASET);
	}

	private void load(CommercialAreaStat... stats) {
		long datasetId = repository.upsertDataset(DATASET, NOW);
		repository.upsertStats(datasetId, List.of(stats), NOW);
	}

	private void confirmProfile(long businessId, String dong) {
		profileService.confirm(businessId, USER_ID, dong, KOREAN_FOOD);
	}

	private AiRequestContext context(long businessId) {
		// 게이트는 이 Tool 을 직접 부를 때 개입하지 않는다. 그래도 문맥은 계약대로 채운다 —
		// allowExternalSources=true 가 아니면 실제 경로에서는 여기까지 오지 않는다.
		return new AiRequestContext(USER_ID, businessId, STORE_ID, null,
				ToolBasis.ofTwin(TWIN_VERSION), true,
				Map.of(CapabilityCode.COMMERCIAL_AREA_READ, CapabilityStatus.AVAILABLE));
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("조회")
	class Read {

		@Test
		@DisplayName("프로필의 행정동·업종으로 최신 분기를 읽는다")
		void readsLatestQuarter() {
			load(stat(SEONGSU, "성수2가3동", "20261", 6_000_000_000L, 300),
					stat(SEONGSU, "성수2가3동", "20262", 9_000_000_000L, 300));
			confirmProfile(BUSINESS_ID, SEONGSU);

			Map<String, Object> payload = tool.read(context(BUSINESS_ID), Map.of());

			assertThat(payload.get("baseYearQuarter")).isEqualTo("20262");
			assertThat(payload.get("adminDongName")).isEqualTo("성수2가3동");
			assertThat(payload.get("totalSalesAmount")).isEqualTo(9_000_000_000L);
			// 9,000,000,000 / 300 점포 / 3개월
			assertThat(payload.get("averageMonthlySales")).isEqualTo(10_000_000L);
			assertThat(payload.get("provider")).isEqualTo("서울열린데이터광장");
			assertThat(payload.get("datasetUrl")).isEqualTo(DATASET.url());
		}

		@Test
		@DisplayName("프로필이 없으면 빈 Map 이다 — 예외가 아니다")
		void emptyWithoutProfile() {
			load(stat(SEONGSU, "성수2가3동", "20262", 9_000_000_000L, 300));

			assertThat(tool.read(context(BUSINESS_ID), Map.of()))
					.as("설정하지 않은 것은 장애가 아니다. 게이트가 NO_DATA_AVAILABLE 로 바꾼다")
					.isEmpty();
		}

		@Test
		@DisplayName("다른 사업장의 프로필로 답하지 않는다")
		void doesNotLeakAcrossBusinesses() {
			load(stat(SEONGSU, "성수2가3동", "20262", 9_000_000_000L, 300),
					stat(GANGNAM, "역삼1동", "20262", 30_000_000_000L, 300));
			confirmProfile(BUSINESS_ID, SEONGSU);
			confirmProfile(OTHER_BUSINESS_ID, GANGNAM);

			assertThat(tool.read(context(BUSINESS_ID), Map.of()).get("adminDongName"))
					.isEqualTo("성수2가3동");
			assertThat(tool.read(context(OTHER_BUSINESS_ID), Map.of()).get("adminDongName"))
					.isEqualTo("역삼1동");
		}

		@Test
		@DisplayName("점포수가 0이면 평균을 만들지 않는다 — 예외도 던지지 않는다")
		void noAverageWhenDenominatorIsZero() {
			load(stat(SEONGSU, "성수2가3동", "20262", 9_000_000_000L, 0));
			confirmProfile(BUSINESS_ID, SEONGSU);

			Map<String, Object> payload = tool.read(context(BUSINESS_ID), Map.of());

			assertThat(payload.get("averageMonthlySales")).isNull();
			assertThat(payload.get("totalSalesAmount"))
					.as("총매출은 답할 수 있다")
					.isEqualTo(9_000_000_000L);
		}

		@Test
		@DisplayName("자료가 오래되면 freshness=STALE 이고 DATA_STALE 경고를 낸다")
		void marksStaleData() {
			// 지금이 2026Q3 이고 자료가 2025Q4 면 3분기 차이다 (기본 기준).
			load(stat(SEONGSU, "성수2가3동", "20254", 9_000_000_000L, 300));
			confirmProfile(BUSINESS_ID, SEONGSU);

			Map<String, Object> payload = tool.read(context(BUSINESS_ID), Map.of());

			assertThat(payload.get("freshness")).isEqualTo("STALE");
			assertThat(tool.warningFor(payload)).contains(CapabilityReason.DATA_STALE);
		}

		@Test
		@DisplayName("최신 자료에는 경고를 붙이지 않는다")
		void noWarningForCurrentData() {
			YearQuarter current = YearQuarter.of(LocalDate.now(Clock.systemDefaultZone()));
			load(stat(SEONGSU, "성수2가3동", current.code(), 9_000_000_000L, 300));
			confirmProfile(BUSINESS_ID, SEONGSU);

			Map<String, Object> payload = tool.read(context(BUSINESS_ID), Map.of());

			assertThat(payload.get("freshness")).isEqualTo("CURRENT");
			assertThat(tool.warningFor(payload)).isEmpty();
		}
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("프로필 설정")
	class Profile {

		@Test
		@DisplayName("설정한 값이 그대로 조회된다")
		void roundTrips() {
			load(stat(SEONGSU, "성수2가3동", "20262", 9_000_000_000L, 300));
			confirmProfile(BUSINESS_ID, SEONGSU);

			assertThat(profileService.find(BUSINESS_ID)).get()
					.satisfies(p -> {
						assertThat(p.adminDongCode()).isEqualTo(SEONGSU);
						assertThat(p.serviceIndustryCode()).isEqualTo(KOREAN_FOOD);
						assertThat(p.confirmedByUserId()).isEqualTo(USER_ID);
					});
		}

		@Test
		@DisplayName("두 번 설정해도 행이 하나다")
		void upsertsInPlace() {
			load(stat(SEONGSU, "성수2가3동", "20262", 9_000_000_000L, 300),
					stat(GANGNAM, "역삼1동", "20262", 30_000_000_000L, 300));

			confirmProfile(BUSINESS_ID, SEONGSU);
			confirmProfile(BUSINESS_ID, GANGNAM);

			Integer rows = jdbc.sql(
					"SELECT COUNT(*) FROM simulation.business_commercial_profile "
							+ "WHERE business_id = :id")
					.param("id", BUSINESS_ID)
					.query(Integer.class)
					.single();

			assertThat(rows).isEqualTo(1);
			assertThat(profileService.find(BUSINESS_ID)).get()
					.extracting(BusinessCommercialProfile::adminDongCode)
					.isEqualTo(GANGNAM);
		}

		@Test
		@DisplayName("참조 자료에 없는 코드는 거절한다")
		void rejectsUnknownCode() {
			load(stat(SEONGSU, "성수2가3동", "20262", 9_000_000_000L, 300));

			assertThatThrownBy(() -> profileService.confirm(
					BUSINESS_ID, USER_ID, "99999999", KOREAN_FOOD))
					.as("넣어 두면 조회가 영구히 0건이고 사용자는 이유를 알 수 없다")
					.isInstanceOf(BusinessException.class);
		}
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("재적재")
	class Reload {

		@Test
		@DisplayName("같은 분기를 두 번 적재해도 행이 중복되지 않는다")
		void isIdempotent() {
			load(stat(SEONGSU, "성수2가3동", "20262", 9_000_000_000L, 300));
			load(stat(SEONGSU, "성수2가3동", "20262", 12_000_000_000L, 400));

			Integer rows = jdbc.sql(
					"SELECT COUNT(*) FROM simulation.commercial_area_stat")
					.query(Integer.class)
					.single();

			assertThat(rows).isEqualTo(1);
			assertThat(repository.findLatest(SEONGSU, KOREAN_FOOD)).get()
					.satisfies(s -> {
						assertThat(s.totalSalesAmount())
								.as("나중 적재가 이긴다")
								.isEqualTo(12_000_000_000L);
						assertThat(s.storeCount()).isEqualTo(400);
					});
		}

		@Test
		@DisplayName("점포수가 없는 행도 적재된다 — 총매출은 답할 수 있다")
		void keepsRowsWithoutStoreCount() {
			load(stat(SEONGSU, "성수2가3동", "20262", 9_000_000_000L, null));

			assertThat(repository.findLatest(SEONGSU, KOREAN_FOOD)).get()
					.satisfies(s -> {
						assertThat(s.storeCount()).isNull();
						assertThat(s.averageMonthlySales()).isNull();
					});
		}
	}
}
