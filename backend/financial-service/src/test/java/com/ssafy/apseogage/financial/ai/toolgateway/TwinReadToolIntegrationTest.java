package com.ssafy.apseogage.financial.ai.toolgateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.ai.toolgateway.application.ToolExecutor;
import com.ssafy.apseogage.financial.ai.toolgateway.application.ToolRegistry;
import com.ssafy.apseogage.financial.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.financial.ai.toolgateway.domain.CapabilityCode;
import com.ssafy.apseogage.financial.ai.toolgateway.domain.CapabilityReason;
import com.ssafy.apseogage.financial.ai.toolgateway.domain.CapabilityStatus;
import com.ssafy.apseogage.financial.ai.toolgateway.domain.ToolBasis;
import com.ssafy.apseogage.financial.ai.toolgateway.domain.ToolCallRequest;
import com.ssafy.apseogage.financial.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.financial.ai.toolgateway.domain.ToolResult;
import com.ssafy.apseogage.financial.ai.toolgateway.infrastructure.TwinReadTool;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.twin.domain.BaselineInput;
import com.ssafy.apseogage.financial.twin.domain.BaselineProjection;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.EnumMap;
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
 * {@code TwinReadTool} 통합 검증 (AI-15, FR-AI-022).
 *
 * <p>{@code financial_twin_*} 에 쓰는 코드가 아직 없다 (BE-016~018, 김민서). 픽스처를 직접 적재한다.
 *
 * <p>여기서 확인하는 것은 조회가 되는지가 아니라 <b>안 되어야 할 때 안 되는지</b>다 —
 * 사업장 격리, 확정 실적만 집계, 월 경계, 미래 월 거절.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class TwinReadToolIntegrationTest {

	private static final long BUSINESS_ID = 77L;
	private static final long OTHER_BUSINESS_ID = 99L;
	private static final long STORE_ID = 42L;
	private static final long OTHER_STORE_ID = 43L;
	private static final long USER_ID = 7L;
	private static final long TWIN_ID = 300L;
	private static final long TWIN_VERSION_ID = 400L;
	private static final long VERSION_NO = 18L;

	/** 기준 시각 = 2026-09-01. 요청 월 2026-08 이 확정 구간이다. */
	private static final OffsetDateTime AS_OF =
			OffsetDateTime.of(2026, 9, 1, 9, 0, 0, 0, ZoneOffset.ofHours(9));

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private tools.jackson.databind.ObjectMapper mapper;

	@Autowired
	private TwinReadTool tool;

	@Autowired
	private ToolExecutor toolExecutor;

	@Autowired
	private ToolRegistry registry;

	@BeforeEach
	void loadFixtures() {
		clean();
		insertTwin();
		insertVersion(3, 0);

		// 2026-08 확정 실적
		insertFlow(500L, "IN", "SALES", 32_400_000L, "OBSERVED", true, day(8, 15));
		insertFlow(501L, "OUT", "MATERIAL_COST", 8_262_000L, "OBSERVED", true, day(8, 20));
		insertFlow(502L, "OUT", "PAYROLL", 6_000_000L, "OBSERVED", true, day(8, 25));

		// 집계에서 빠져야 하는 것들
		insertFlow(503L, "IN", "SALES", 99_000_000L, "EXPECTED", true, day(8, 28));
		insertFlow(504L, "OUT", "FIXED_OPEX", 88_000_000L, "OBSERVED", false, day(8, 28));
		insertFlow(505L, "IN", "INTERNAL_TRANSFER", 77_000_000L, "OBSERVED", true, day(8, 28));
		insertFlow(506L, "IN", "SALES", 66_000_000L, "OBSERVED", true, day(7, 31));
	}

	/**
	 * 뒷정리를 반드시 한다. Testcontainer 를 테스트 전체가 공유하므로 남긴 행이
	 * 다른 테스트의 삭제를 FK 위반으로 실패시킨다.
	 */
	@AfterEach
	void cleanUpFixtures() {
		clean();
	}

	private void clean() {
		jdbc.sql("DELETE FROM financial.financial_twin_cash_flow").update();
		jdbc.sql("DELETE FROM financial.diagnostic_snapshot").update();
		jdbc.sql("DELETE FROM financial.financial_twin_baseline").update();
		jdbc.sql("DELETE FROM financial.financial_twin_version").update();
		jdbc.sql("DELETE FROM financial.financial_twin").update();
		jdbc.sql("DELETE FROM financial.cash_flow_event").update();
	}

	private static OffsetDateTime day(int month, int dayOfMonth) {
		return OffsetDateTime.of(2026, month, dayOfMonth, 12, 0, 0, 0, ZoneOffset.ofHours(9));
	}

	private AiRequestContext context() {
		return context(BUSINESS_ID, STORE_ID);
	}

	private AiRequestContext context(long businessId, long storeId) {
		Map<CapabilityCode, CapabilityStatus> capabilities = new EnumMap<>(CapabilityCode.class);
		for (CapabilityCode code : CapabilityCode.values()) {
			capabilities.put(code, CapabilityStatus.AVAILABLE);
		}
		return new AiRequestContext(USER_ID, businessId, storeId, null,
				ToolBasis.ofTwin(VERSION_NO), false, capabilities);
	}

	private static Map<String, String> month(String value) {
		return Map.of("month", value);
	}

	@Nested
	@DisplayName("확정 실적만 집계한다 (Spec 설계 2)")
	class ObservedOnly {

		@Test
		@DisplayName("OBSERVED · 잔액영향 · 내부이동 제외 조건으로 유입·유출을 센다")
		void aggregatesObservedFlowsOnly() {
			Map<String, Object> payload = tool.read(context(), month("2026-08"));

			assertThat(payload)
					.containsEntry("month", "2026-08")
					.containsEntry("cashIn", 32_400_000L)
					.containsEntry("cashOut", 14_262_000L)
					.containsEntry("netCashFlow", 18_138_000L)
					.containsEntry("sales", 32_400_000L)
					.containsEntry("materialCost", 8_262_000L);
		}

		@Test
		@DisplayName("재료비 비중을 소수점 첫째 자리로 계산한다")
		void computesMaterialCostRatio() {
			assertThat(tool.read(context(), month("2026-08")))
					.containsEntry("materialCostRatio", 25.5);
		}

		@Test
		@DisplayName("분류된 매출이 없으면 sales 는 null 이다 — 0 이 아니다 (S15P21A308-447)")
		void nullWhenNoClassifiedSales() {
			// 0 을 내보내면 요약 조립기가 그것을 확정 수치로 싣고, AI 가 "매출은 0원입니다"
			// 라고 말해도 교차검증을 통과한다. 근거 없는 값이 아니라 근거 있는 틀린 값이라
			// 기존 안전장치가 잡지 못한다. 자동 수집 경로가 분류를 하지 않으므로
			// (세 Normalizer 가 모두 UNKNOWN) 이것이 지금의 기본 상태다.
			clean();
			insertTwin();
			insertVersion(0, 0);
			insertFlow(600L, "OUT", "MATERIAL_COST", 1_000_000L, "OBSERVED", true, day(8, 10));

			Map<String, Object> payload = tool.read(context(), month("2026-08"));

			assertThat(payload).containsEntry("sales", null);
			assertThat(payload).containsEntry("materialCostRatio", null);
			// 재료비는 분류된 행이 있으므로 값이 나간다.
			assertThat(payload).containsEntry("materialCost", 1_000_000L);
			// 방향 기준 집계는 분류와 무관하게 정상이다.
			assertThat(payload).containsEntry("cashOut", 1_000_000L);
		}

		@Test
		@DisplayName("분류된 매출이 있고 합이 0이면 0 을 그대로 낸다 — 진짜 0 을 숨기지 않는다")
		void zeroWhenClassifiedSalesSumToZero() {
			clean();
			insertTwin();
			insertVersion(0, 0);
			insertFlow(601L, "IN", "SALES", 0L, "OBSERVED", true, day(8, 10));
			insertFlow(602L, "OUT", "MATERIAL_COST", 1_000_000L, "OBSERVED", true, day(8, 11));

			Map<String, Object> payload = tool.read(context(), month("2026-08"));

			assertThat(payload).containsEntry("sales", 0L);
			// 매출이 0이면 비중은 여전히 만들지 않는다 — 0으로 나눌 수 없다.
			assertThat(payload).containsEntry("materialCostRatio", null);
		}

		@Test
		@DisplayName("금액은 모두 원 단위 정수다 (FR-NORM-003)")
		void amountsAreIntegers() {
			Map<String, Object> payload = tool.read(context(), month("2026-08"));

			assertThat(payload.get("cashIn")).isInstanceOf(Long.class);
			assertThat(payload.get("cashOut")).isInstanceOf(Long.class);
			assertThat(payload.get("netCashFlow")).isInstanceOf(Long.class);
			assertThat(payload.get("currentCashBalance")).isInstanceOf(Long.class);
		}
	}

	@Nested
	@DisplayName("월 경계는 KST 로 자른다 (Spec 설계 3)")
	class MonthBoundary {

		@Test
		@DisplayName("1일 00:30 KST 거래가 그 달에 포함된다")
		void includesFirstDayEarlyMorning() {
			clean();
			insertTwin();
			insertVersion(0, 0);
			insertFlow(700L, "IN", "SALES", 1_000_000L, "OBSERVED", true,
					OffsetDateTime.of(2026, 8, 1, 0, 30, 0, 0, ZoneOffset.ofHours(9)));

			assertThat(tool.read(context(), month("2026-08")))
					.containsEntry("cashIn", 1_000_000L);
		}

		@Test
		@DisplayName("다음 달 1일 00:30 KST 거래는 제외된다")
		void excludesNextMonthFirstDay() {
			clean();
			insertTwin();
			insertVersion(0, 0);
			insertFlow(701L, "IN", "SALES", 1_000_000L, "OBSERVED", true,
					OffsetDateTime.of(2026, 9, 1, 0, 30, 0, 0, ZoneOffset.ofHours(9)));

			assertThat(tool.read(context(), month("2026-08")))
					.containsEntry("cashIn", 0L);
		}

		@Test
		@DisplayName("앞 달 거래는 제외된다")
		void excludesPreviousMonth() {
			assertThat(tool.read(context(), month("2026-08")))
					.as("7월 31일 66,000,000원이 섞이면 안 된다")
					.containsEntry("cashIn", 32_400_000L);
		}
	}

	@Nested
	@DisplayName("격리와 거절")
	class IsolationAndRejection {

		@Test
		@DisplayName("다른 사업장 컨텍스트로는 읽히지 않는다 (NFR-007)")
		void isolatedByBusiness() {
			assertThat(tool.read(context(OTHER_BUSINESS_ID, STORE_ID), month("2026-08")))
					.isEmpty();
		}

		@Test
		@DisplayName("다른 매장 컨텍스트로는 읽히지 않는다")
		void isolatedByStore() {
			assertThat(tool.read(context(BUSINESS_ID, OTHER_STORE_ID), month("2026-08")))
					.isEmpty();
		}

		@Test
		@DisplayName("확정 Twin 이 없으면 빈 결과다 — 오류가 아니다")
		void emptyWhenNoTwin() {
			clean();
			assertThat(tool.read(context(), month("2026-08"))).isEmpty();
		}

		@Test
		@DisplayName("기준 시각보다 미래 월은 거절한다 (Spec 설계 4)")
		void rejectsFutureMonth() {
			assertThatThrownBy(() -> tool.read(context(), month("2026-10")))
					.isInstanceOf(BusinessException.class)
					.extracting(e -> ((BusinessException) e).errorCode())
					.isEqualTo(ErrorCode.VALIDATION_ERROR);
		}

		@Test
		@DisplayName("기준 시각과 같은 월은 허용한다")
		void acceptsBasisMonth() {
			assertThat(tool.read(context(), month("2026-09"))).isNotEmpty();
		}
	}

	@Nested
	@DisplayName("요약이 다루지 못한 범위를 노출한다 (Spec 설계 5)")
	class Coverage {

		@Test
		@DisplayName("미분류·미대사 건수를 payload 에 담는다")
		void exposesCoverage() {
			assertThat(tool.read(context(), month("2026-08")))
					.containsEntry("unclassifiedTransactionCount", 3)
					.containsEntry("unmatchedSettlementCount", 0);
		}

		@Test
		@DisplayName("기준 시점과 Twin 버전을 함께 돌려준다 (FR-AI-014)")
		void exposesBasis() {
			Map<String, Object> payload = tool.read(context(), month("2026-08"));

			assertThat(payload).containsEntry("twinVersion", VERSION_NO);
			assertThat(payload).containsKey("sourceSyncedAt");
			assertThat((OffsetDateTime) payload.get("asOf")).isEqualTo(AS_OF);
		}

		@Test
		@DisplayName("시각은 KST 오프셋(+09:00)으로 나간다 — 드라이버는 UTC 로 돌려준다")
		void timestampsUseKstOffset() {
			Map<String, Object> payload = tool.read(context(), month("2026-08"));

			// TIMESTAMPTZ 를 그대로 두면 +00:00 이 나가고 공통규약의 offset 표기와 어긋난다.
			assertThat(((OffsetDateTime) payload.get("asOf")).getOffset())
					.isEqualTo(ZoneOffset.ofHours(9));
			assertThat(((OffsetDateTime) payload.get("sourceSyncedAt")).getOffset())
					.isEqualTo(ZoneOffset.ofHours(9));
		}
	}

	@Nested
	@DisplayName("복제한 게이트가 financial 에서 제대로 배선됐다")
	class ClonedGatewayWiring {

		@Test
		@DisplayName("Registry 에 TWIN_SUMMARY_READ 가 붙는다")
		void registersTwinReadTool() {
			assertThat(registry.registered().keySet())
					.containsExactly(ToolCode.TWIN_SUMMARY_READ);
		}

		@Test
		@DisplayName("게이트를 거쳐 실행되면 SUCCEEDED 다")
		void executesThroughGateway() {
			List<ToolResult> results = toolExecutor.execute(context(),
					List.of(ToolCallRequest.of(ToolCode.TWIN_SUMMARY_READ, month("2026-08"))));

			assertThat(results).singleElement().satisfies(r -> {
				assertThat(r.usable()).isTrue();
				assertThat(r.capability()).isEqualTo(CapabilityCode.STORE_FINANCIAL_READ);
				assertThat(r.payload()).containsEntry("cashIn", 32_400_000L);
			});
		}

		@Test
		@DisplayName("LLM 이 제안한 businessId 는 버려지고 컨텍스트 범위로 실행된다")
		void dropsProposedScope() {
			Map<String, String> params = new java.util.LinkedHashMap<>();
			params.put("businessId", String.valueOf(OTHER_BUSINESS_ID));
			params.put("month", "2026-08");

			List<ToolResult> results = toolExecutor.execute(context(),
					List.of(ToolCallRequest.of(ToolCode.TWIN_SUMMARY_READ, params)));

			assertThat(results).singleElement().satisfies(r -> {
				assertThat(r.usable()).isTrue();
				assertThat(r.payload()).containsEntry("cashIn", 32_400_000L);
			});
		}

		@Test
		@DisplayName("month 형식이 틀리면 조회 전에 거절된다")
		void rejectsBadMonthBeforeQuery() {
			assertThatThrownBy(() -> toolExecutor.execute(context(),
					List.of(ToolCallRequest.of(ToolCode.TWIN_SUMMARY_READ, month("지난달")))))
					.isInstanceOf(BusinessException.class)
					.extracting(e -> ((BusinessException) e).errorCode())
					.isEqualTo(ErrorCode.VALIDATION_ERROR);
		}

		@Test
		@DisplayName("capability 가 비가용이면 호출하지 않는다")
		void skipsUnavailableCapability() {
			Map<CapabilityCode, CapabilityStatus> blocked = new EnumMap<>(CapabilityCode.class);
			blocked.put(CapabilityCode.STORE_FINANCIAL_READ, CapabilityStatus.UNAVAILABLE);
			AiRequestContext ctx = new AiRequestContext(USER_ID, BUSINESS_ID, STORE_ID, null,
					ToolBasis.ofTwin(VERSION_NO), false, blocked);

			assertThat(toolExecutor.execute(ctx,
					List.of(ToolCallRequest.of(ToolCode.TWIN_SUMMARY_READ, month("2026-08")))))
					.singleElement()
					.satisfies(r -> assertThat(r.warning().code())
							.isEqualTo(CapabilityReason.CAPABILITY_NOT_INTEGRATED));
		}

		@Test
		@DisplayName("확정 Twin 이 없으면 NO_DATA_AVAILABLE 경고가 붙는다")
		void warnsWhenNoData() {
			clean();

			assertThat(toolExecutor.execute(context(),
					List.of(ToolCallRequest.of(ToolCode.TWIN_SUMMARY_READ, month("2026-08")))))
					.singleElement()
					.satisfies(r -> {
						assertThat(r.usable()).isTrue();
						assertThat(r.warning().code())
								.isEqualTo(CapabilityReason.NO_DATA_AVAILABLE);
					});
		}
	}

	@Nested
	@DisplayName("최근 1년 요약은 동결 진단을 그대로 옮긴다 (OQ-065)")
	class Year {

		private final Map<String, String> year = Map.of("period", "YEAR");

		/**
		 * 분석 기간 2025-10 ~ 2026-09. 유입은 달마다 100,000원씩 늘고 유출은 900,000원이다.
		 * 마지막 달(2026-09)은 진행 중이라 INCOMPLETE 이지만 유입이 가장 크다.
		 */
		private void insertBaseline() throws Exception {
			var analyzed = new java.util.ArrayList<BaselineProjection.ActualMonth>();
			var completed = new java.util.ArrayList<BaselineProjection.ActualMonth>();
			for (int i = 0; i < 12; i++) {
				long in = 1_000_000L + 100_000L * i;
				analyzed.add(new BaselineProjection.ActualMonth(YearMonth.of(2025, 10).plusMonths(i).toString(),
						in, 900_000L, in - 900_000L, i == 11 ? BaselineInput.Coverage.INCOMPLETE : BaselineInput.Coverage.AVAILABLE));
				completed.add(new BaselineProjection.ActualMonth(YearMonth.of(2025, 9).plusMonths(i).toString(),
						in, 900_000L, in - 900_000L, BaselineInput.Coverage.AVAILABLE));
			}
			var diagnostic = new BaselineProjection.Diagnostic(AS_OF.toInstant(), AS_OF.toInstant(), 0, 0, 0,
					0L, 0L, 0L, 1_500_000L, 900_000L, 600_000L, 12, List.of(), 8_700_000L, BaselineInput.Coverage.AVAILABLE,
					null, null, null, analyzed, completed);
			var basis = new BaselineProjection.ForecastBasis(AS_OF.toInstant(), "2026-09", "test", "test",
					new BaselineProjection.TrainingPeriod(null, null), "test", List.of(), "test", "STORE",
					new BaselineProjection.DataQuality(BaselineInput.Coverage.AVAILABLE, false, BaselineInput.Coverage.AVAILABLE, BaselineInput.Coverage.AVAILABLE),
					List.of());
			var projection = new BaselineProjection(basis, null, List.of(), List.of(), List.of(), diagnostic);
			jdbc.sql("""
					INSERT INTO financial.financial_twin_baseline
					  (twin_version_id, schema_version, input_snapshot, forecast_snapshot, created_at, public_id)
					VALUES (:id, 1, '{}'::jsonb, CAST(:json AS JSONB), :asOf, 'bsl_test-year')
					""")
					.param("id", TWIN_VERSION_ID)
					.param("json", mapper.writeValueAsString(projection))
					.param("asOf", AS_OF)
					.update();
		}

		@Test
		@DisplayName("합계는 12개월의 합, 최고·최저 달은 완결 월 중에서 고른다")
		void aggregatesFrozenMonths() throws Exception {
			insertBaseline();

			Map<String, Object> payload = tool.read(context(), year);

			assertThat(payload)
					.containsEntry("period", "YEAR")
					.containsEntry("fromMonth", "2025-10")
					.containsEntry("month", "2026-09")
					.containsEntry("yearCashIn", 18_600_000L)
					.containsEntry("yearCashOut", 10_800_000L)
					.containsEntry("yearNetCashFlow", 7_800_000L)
					.containsEntry("monthlyAverageNetCashFlow", 600_000L)
					.containsEntry("averageFromMonth", "2025-09")
					.containsEntry("averageToMonth", "2026-08")
					// 진행 중인 9월(2,100,000원)이 아니라 완결 월 중 최고인 8월이다.
					.containsEntry("bestCashIn", 2_000_000L)
					.containsEntry("bestCashInMonth", "2026-08")
					.containsEntry("worstCashIn", 1_000_000L)
					.containsEntry("worstCashInMonth", "2025-10")
					.containsEntry("bestNetCashFlowMonth", "2026-08")
					.containsEntry("worstNetCashFlow", 100_000L)
					.containsEntry("currentCashBalance", 8_700_000L)
					.containsEntry("twinVersion", VERSION_NO);
		}

		@Test
		@DisplayName("월 요약은 1년 월평균과의 차이를 서버가 낸다 — 완결 월 (Spec 2026-09-26 5)")
		void monthComparesWithYearAverage() throws Exception {
			insertBaseline();

			Map<String, Object> payload = tool.read(context(), month("2026-08"));

			// 8월 순현금흐름 32,400,000 - 14,262,000 = 18,138,000, 월평균 600,000.
			assertThat(payload)
					.containsEntry("netCashFlow", 18_138_000L)
					.containsEntry("monthlyAverageNetCashFlow", 600_000L)
					.containsEntry("averageFromMonth", "2025-09")
					.containsEntry("averageToMonth", "2026-08")
					.containsEntry("netCashFlowVsAverage", 17_538_000L)
					.containsEntry("monthInProgress", false);
		}

		@Test
		@DisplayName("기준 시각의 달은 진행 중으로 표시하고 차이는 부호째 낸다")
		void inProgressMonthIsMarked() throws Exception {
			insertBaseline();

			Map<String, Object> payload = tool.read(context(), month("2026-09"));

			assertThat(payload)
					.containsEntry("netCashFlow", 0L)
					.containsEntry("netCashFlowVsAverage", -600_000L)
					.containsEntry("monthInProgress", true);
		}

		@Test
		@DisplayName("동결 진단이 없으면 월 요약은 비교 없이 그대로다")
		void monthWithoutBaselineHasNoComparison() {
			Map<String, Object> payload = tool.read(context(), month("2026-08"));

			assertThat(payload).containsEntry("netCashFlow", 18_138_000L)
					.doesNotContainKeys("monthlyAverageNetCashFlow", "netCashFlowVsAverage");
		}

		@Test
		@DisplayName("동결 진단이 없는 버전이면 빈 결과다 — TWIN_NOT_READY 로 이어진다")
		void noBaselineIsEmpty() {
			assertThat(tool.read(context(), year)).isEmpty();
		}

		@Test
		@DisplayName("다른 사업장 문맥으로는 읽히지 않는다 (NFR-007)")
		void isolatedByBusiness() throws Exception {
			insertBaseline();

			assertThat(tool.read(context(OTHER_BUSINESS_ID, STORE_ID), year)).isEmpty();
		}
	}

	// ────────────────────────────────────────────────────────────
	// 픽스처 적재
	// ────────────────────────────────────────────────────────────

	private void insertTwin() {
		jdbc.sql("""
				INSERT INTO financial.financial_twin
				  (financial_twin_id, business_id, store_id, created_at, updated_at)
				VALUES (:id, :businessId, :storeId, :now, :now)
				""")
				.param("id", TWIN_ID)
				.param("businessId", BUSINESS_ID)
				.param("storeId", STORE_ID)
				.param("now", AS_OF)
				.update();
	}

	private void insertVersion(int unclassified, int unmatched) {
		jdbc.sql("""
				INSERT INTO financial.financial_twin_version
				  (twin_version_id, financial_twin_id, version_no, as_of_at,
				   current_cash_balance, generation_reason, source_synced_at, created_at,
				   unclassified_transaction_count, unmatched_settlement_count,
				   confidence_level, data_coverage_days, public_id)
				VALUES (:id, :twinId, :versionNo, :asOf, :balance, 'SCHEDULED_SYNC',
				        :syncedAt, :asOf, :unclassified, :unmatched, 'HIGH', 92, :publicId)
				""")
				.param("publicId", "snp_test-" + TWIN_VERSION_ID)
				.param("id", TWIN_VERSION_ID)
				.param("twinId", TWIN_ID)
				.param("versionNo", VERSION_NO)
				.param("asOf", AS_OF)
				.param("balance", 8_700_000L)
				.param("syncedAt", AS_OF.minusMinutes(5))
				.param("unclassified", unclassified)
				.param("unmatched", unmatched)
				.update();
	}

	/**
	 * {@code financial_twin_cash_flow} 는 원본 이벤트를 FK 로 참조한다.
	 * Twin 은 확정 거래의 스냅샷이므로 원본이 반드시 있어야 한다 — 픽스처도 같이 만든다.
	 */
	private void insertSourceEvent(long id, String direction, String category, long amount,
			String flowStatus, boolean affectsBalance, OffsetDateTime occurredAt) {
		jdbc.sql("""
				INSERT INTO financial.cash_flow_event
				  (cash_flow_event_id, business_id, store_id, event_type, direction, amount,
				   flow_status, category, source_type, affects_cash_balance, is_excluded,
				   occurred_at, created_at, updated_at,
				   classification_source, user_confirmed, review_status, public_id, is_one_time)
				VALUES (:id, :businessId, :storeId, 'TRANSACTION', :direction, :amount,
				        :flowStatus, :category, 'BANK_TRANSACTION', :affectsBalance, FALSE,
				        :occurredAt, :now, :now,
				        -- FR-NORM-012 / BR-029 일회성 확정 지출은 반복 기준선에 넣지 않는다.
				        -- 이 픽스처의 거래는 반복 판정 대상이므로 FALSE 다.
				        'USER_INPUT', TRUE, 'CONFIRMED', :publicId, FALSE)
				""")
				.param("id", id)
				.param("businessId", BUSINESS_ID)
				.param("storeId", STORE_ID)
				.param("direction", direction)
				.param("amount", amount)
				.param("flowStatus", flowStatus)
				.param("category", category)
				.param("affectsBalance", affectsBalance)
				.param("occurredAt", occurredAt)
				.param("now", AS_OF)
				.param("publicId", "cfe_test-" + id)
				.update();
	}

	private void insertFlow(long id, String direction, String category, long amount,
			String flowStatus, boolean affectsBalance, OffsetDateTime occurredAt) {
		insertSourceEvent(id, direction, category, amount, flowStatus, affectsBalance, occurredAt);
		jdbc.sql("""
				INSERT INTO financial.financial_twin_cash_flow
				  (twin_cash_flow_id, twin_version_id, source_cash_flow_event_id,
				   event_type, direction, amount, flow_status, category,
				   occurred_at, affects_cash_balance, created_at)
				VALUES (:id, :versionId, :sourceId, 'TRANSACTION', :direction, :amount,
				        :flowStatus, :category, :occurredAt, :affectsBalance, :now)
				""")
				.param("id", id)
				.param("versionId", TWIN_VERSION_ID)
				.param("sourceId", id)
				.param("direction", direction)
				.param("amount", amount)
				.param("flowStatus", flowStatus)
				.param("category", category)
				.param("occurredAt", occurredAt)
				.param("affectsBalance", affectsBalance)
				.param("now", AS_OF)
				.update();
	}
}
