package com.ssafy.apseogage.simulation.ai.chat;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.chat.application.ChatMetricAssembler;
import com.ssafy.apseogage.simulation.ai.chat.domain.AnswerSource;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryTimepoint;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityReason;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.SourceType;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolBasis;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolResult;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Tool payload → 확정 수치 조립.
 *
 * <p><b>이 클래스가 제1원칙의 실행 지점이다.</b> 여기서 나온 값만 LLM 이 인용할 수 있고,
 * 나중에 교차검증이 대조하는 것도 같은 값이다. 조립이 조용히 비면 답변도 조용히 빈다.
 *
 * <p>전용 테스트가 없어 {@code ChatAnswerServiceTest} 를 통한 간접 커버리지뿐이었고,
 * 그 테스트는 {@code STORE_FINANCIAL_READ} payload 하나만 쓴다. 그 공백에서 실제 결함이
 * 나왔다 — {@code SCENARIO_READ} 의 payload 키를 잘못 읽어 출처 라벨과 참조가 <b>항상
 * {@code null}</b> 이었다 ({@link Scenario} 참조).
 */
class ChatMetricAssemblerTest {

	private final ChatMetricAssembler assembler = new ChatMetricAssembler();

	private static final ToolBasis BASIS = new ToolBasis(14L, 5L);

	private static ToolResult ok(ToolCode code, Map<String, Object> payload) {
		return ToolResult.succeeded(code, payload, BASIS, 12L);
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("SCENARIO_READ — 계획 자체가 근거일 때")
	class Scenario {

		/** {@code ScenarioReadTool} 이 실제로 담는 키. 이것과 어긋나면 조용히 null 이 된다. */
		private Map<String, Object> payload() {
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("scenarioId", "scn_winter-1");
			row.put("name", "겨울 확장 계획");
			row.put("status", "SAVED");
			row.put("scenarioVersion", 5L);
			row.put("operationMode", "GROWTH");
			return row;
		}

		@Test
		@DisplayName("계획 이름을 출처 라벨로 쓴다 — 기본값으로 떨어지지 않는다")
		void usesScenarioName() {
			ChatMetricAssembler.Assembled result =
					assembler.assemble(List.of(ok(ToolCode.SCENARIO_READ, payload())));

			assertThat(result.sources()).singleElement()
					.extracting(AnswerSource::label)
					.isEqualTo("겨울 확장 계획");
		}

		@Test
		@DisplayName("공개 계획 ID 를 referenceId 로 쓴다 — 화면의 '원본 보기'가 여기 달린다")
		void usesPublicId() {
			ChatMetricAssembler.Assembled result =
					assembler.assemble(List.of(ok(ToolCode.SCENARIO_READ, payload())));

			assertThat(result.sources()).singleElement()
					.extracting(AnswerSource::referenceId)
					.isEqualTo("scn_winter-1");
		}

		@Test
		@DisplayName("resourceType 이 SCENARIO 다 — 결과 화면이 아니라 계획 화면으로 보낸다")
		void resourceTypeIsScenario() {
			ChatMetricAssembler.Assembled result =
					assembler.assemble(List.of(ok(ToolCode.SCENARIO_READ, payload())));

			assertThat(result.sources()).singleElement()
					.extracting(AnswerSource::resourceType)
					.isEqualTo("SCENARIO");
		}

		@Test
		@DisplayName("인용할 숫자가 없다 — 출처로만 남는다")
		void carriesNoMetrics() {
			ChatMetricAssembler.Assembled result =
					assembler.assemble(List.of(ok(ToolCode.SCENARIO_READ, payload())));

			assertThat(result.metrics()).isEmpty();
			assertThat(result.isEmpty()).isTrue();
			assertThat(result.sources()).hasSize(1);
		}

		@Test
		@DisplayName("이름이 없으면 기본 라벨을 쓴다")
		void fallsBackWhenNameMissing() {
			Map<String, Object> row = payload();
			row.remove("name");

			ChatMetricAssembler.Assembled result =
					assembler.assemble(List.of(ok(ToolCode.SCENARIO_READ, row)));

			assertThat(result.sources()).singleElement()
					.extracting(AnswerSource::label)
					.isEqualTo("저장 계획");
		}
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("SIMULATION_RESULT_READ — 계산 결과")
	class SimulationResult {

		private Map<String, Object> payload() {
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("resultId", "res_2026-09");
			row.put("minimumBalance", 1_200_000L);
			row.put("maximumShortfall", 3_400_000L);
			row.put("safetyMargin", -800_000L);
			row.put("endingBalance", 5_600_000L);
			row.put("firstCashGapAt", "2026-11-14");
			row.put("cashGapRecoveryAt", null);
			row.put("monthlyTimeline", List.of(
					Map.of("periodStart", "2026-09-01", "periodEnd", "2026-09-30"),
					Map.of("periodStart", "2027-08-01", "periodEnd", "2027-08-31")));
			return row;
		}

		@Test
		@DisplayName("네 지표를 SCREAMING_SNAKE 코드로 옮긴다")
		void mapsFourMetrics() {
			ChatMetricAssembler.Assembled result =
					assembler.assemble(List.of(ok(ToolCode.SIMULATION_RESULT_READ, payload())));

			assertThat(result.metrics()).extracting(SummaryMetric::code)
					.containsExactlyInAnyOrder(
							"MINIMUM_BALANCE", "MAXIMUM_SHORTFALL", "SAFETY_MARGIN", "ENDING_BALANCE");
		}

		@Test
		@DisplayName("음수 안전마진을 그대로 옮긴다 — 0으로 깎지 않는다")
		void keepsNegativeSafetyMargin() {
			ChatMetricAssembler.Assembled result =
					assembler.assemble(List.of(ok(ToolCode.SIMULATION_RESULT_READ, payload())));

			assertThat(result.metrics())
					.filteredOn(m -> m.code().equals("SAFETY_MARGIN"))
					.singleElement()
					.extracting(SummaryMetric::value)
					.isEqualTo(BigDecimal.valueOf(-800_000L));
		}

		@Test
		@DisplayName("기간은 월별 타임라인의 양 끝이다")
		void periodSpansTimeline() {
			ChatMetricAssembler.Assembled result =
					assembler.assemble(List.of(ok(ToolCode.SIMULATION_RESULT_READ, payload())));

			assertThat(result.metrics()).allSatisfy(m -> {
				assertThat(m.from()).isEqualTo(LocalDate.of(2026, 9, 1));
				assertThat(m.to()).isEqualTo(LocalDate.of(2027, 8, 31));
			});
		}

		@Test
		@DisplayName("타임라인이 없으면 지표를 만들지 않는다 — 기간 없는 수치를 내보내지 않는다")
		void noTimelineNoMetrics() {
			Map<String, Object> row = payload();
			row.put("monthlyTimeline", List.of());

			ChatMetricAssembler.Assembled result =
					assembler.assemble(List.of(ok(ToolCode.SIMULATION_RESULT_READ, row)));

			assertThat(result.metrics()).isEmpty();
		}

		@Test
		@DisplayName("확정 시점을 담는다 — null 시점도 담는다 (FR-SIM-009)")
		void carriesTimepointsIncludingNull() {
			ChatMetricAssembler.Assembled result =
					assembler.assemble(List.of(ok(ToolCode.SIMULATION_RESULT_READ, payload())));

			assertThat(result.timepoints()).extracting(SummaryTimepoint::code)
					.containsExactly("FIRST_CASH_GAP_AT", "CASH_GAP_RECOVERY_AT");

			// "부족이 발생하지 않는다" 와 "조회하지 않았다" 는 다르다.
			// 담아 두면 AI 가 없는 날짜를 말했을 때 근거 없음이 잡힌다.
			assertThat(result.timepoints())
					.filteredOn(t -> t.code().equals("CASH_GAP_RECOVERY_AT"))
					.singleElement()
					.extracting(SummaryTimepoint::date)
					.isNull();
		}

		@Test
		@DisplayName("payload 에 없는 시점 키는 만들지 않는다")
		void absentKeyNotAdded() {
			ChatMetricAssembler.Assembled result =
					assembler.assemble(List.of(ok(ToolCode.SIMULATION_RESULT_READ, payload())));

			assertThat(result.timepoints()).extracting(SummaryTimepoint::code)
					.doesNotContain("FIRST_RESERVE_BREACH_AT", "RESERVE_RECOVERY_AT");
		}

		@Test
		@DisplayName("출처의 resourceType 이 SIMULATION_RESULT 다")
		void sourceIsSimulationResult() {
			ChatMetricAssembler.Assembled result =
					assembler.assemble(List.of(ok(ToolCode.SIMULATION_RESULT_READ, payload())));

			assertThat(result.sources()).singleElement().satisfies(s -> {
				assertThat(s.resourceType()).isEqualTo("SIMULATION_RESULT");
				assertThat(s.referenceId()).isEqualTo("res_2026-09");
				assertThat(s.type()).isEqualTo(SourceType.PLAN);
			});
		}
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("매핑되지 않은 Tool 과 쓸 수 없는 결과")
	class Skipped {

		@Test
		@DisplayName("증적 없는 외부 상권 payload 는 수치도 출처도 만들지 않는다")
		void commercialAreaWithoutEvidenceProducesNothing() {
			// BR-045 는 제공 기관·지역·기간·갱신 시점의 표시를 의무로 둔다. 숫자만 있고
			// 증적이 없으면 사용자는 어느 동네·어느 시점 자료인지 모른 채 자기 가게와
			// 비교하게 된다 — 그럴 바에 내보내지 않는다.
			ChatMetricAssembler.Assembled result = assembler.assemble(List.of(
					ok(ToolCode.COMMERCIAL_AREA_READ, Map.of("metric", "FOOT_TRAFFIC", "value", 1234))));

			assertThat(result.metrics()).isEmpty();
			assertThat(result.sources()).isEmpty();
			assertThat(result.limitations())
					.as("근거를 못 쓴 답변에 백분위 한계를 붙일 이유가 없다")
					.isEmpty();
		}

		@Test
		@DisplayName("건너뛴 결과가 뒤 출처의 번호를 밀지 않는다")
		void sourceIdsStayContiguous() {
			ChatMetricAssembler.Assembled result = assembler.assemble(List.of(
					ok(ToolCode.COMMERCIAL_AREA_READ, Map.of("metric", "FOOT_TRAFFIC")),
					ok(ToolCode.SCENARIO_READ, Map.of("scenarioId", "scn_1", "name", "계획"))));

			// src_2 가 되면 프런트의 sourceIds 참조가 어긋난다.
			assertThat(result.sources()).singleElement()
					.extracting(AnswerSource::sourceId)
					.isEqualTo("src_1");
		}

		@Test
		@DisplayName("쓸 수 없는 결과는 건너뛴다 — 사유는 warnings 로 따로 간다")
		void unusableSkipped() {
			ChatMetricAssembler.Assembled result = assembler.assemble(List.of(
					ToolResult.unavailable(
							ToolCode.STORE_FINANCIAL_READ, CapabilityReason.NO_DATA_AVAILABLE, BASIS)));

			assertThat(result.metrics()).isEmpty();
			assertThat(result.sources()).isEmpty();
		}

		@Test
		@DisplayName("payload 가 비면 출처도 만들지 않는다")
		void emptyPayloadSkipped() {
			ChatMetricAssembler.Assembled result =
					assembler.assemble(List.of(ok(ToolCode.SCENARIO_READ, Map.of())));

			assertThat(result.sources()).isEmpty();
		}
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("STORE_FINANCIAL_READ — 날짜 해석과 0건 규칙")
	class Store {

		private Map<String, Object> payload(Object from, Object to) {
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("from", from);
			row.put("to", to);
			row.put("currentCashBalance", 8_700_000L);
			row.put("unclassifiedTransactionCount", 0L);
			row.put("unmatchedSettlementCount", 2L);
			row.put("monthly", List.of(new LinkedHashMap<>(Map.of(
					"month", "2026-08",
					"sales", 32_400_000L,
					"materialCostRatio", 25.5))));
			return row;
		}

		@Test
		@DisplayName("ISO 문자열 기간을 읽는다")
		void parsesIsoDates() {
			ChatMetricAssembler.Assembled result = assembler.assemble(
					List.of(ok(ToolCode.STORE_FINANCIAL_READ, payload("2026-06-01", "2026-08-31"))));

			assertThat(result.metrics())
					.filteredOn(m -> m.code().equals("CURRENT_CASH_BALANCE"))
					.singleElement()
					.satisfies(m -> {
						// 잔액은 기간 지표가 아니라 시점 지표다. 종료일로 좁힌다.
						assertThat(m.from()).isEqualTo(LocalDate.of(2026, 8, 31));
						assertThat(m.to()).isEqualTo(LocalDate.of(2026, 8, 31));
					});
		}

		@Test
		@DisplayName("OffsetDateTime 을 KST 로 읽는다 — UTC 로 읽으면 하루 앞으로 밀린다")
		void interpretsInstantAsKst() {
			// 2026-09-01 00:30 KST = 2026-08-31 15:30 UTC.
			// UTC 로 읽으면 8월 31일이 되어 AI 가 맞게 말한 날짜가 폐기된다.
			OffsetDateTime utc = OffsetDateTime.of(2026, 8, 31, 15, 30, 0, 0, ZoneOffset.UTC);

			ChatMetricAssembler.Assembled result = assembler.assemble(
					List.of(ok(ToolCode.STORE_FINANCIAL_READ, payload("2026-06-01", utc))));

			assertThat(result.metrics())
					.filteredOn(m -> m.code().equals("CURRENT_CASH_BALANCE"))
					.singleElement()
					.extracting(SummaryMetric::to)
					.isEqualTo(LocalDate.of(2026, 9, 1));
		}

		@Test
		@DisplayName("기간을 읽을 수 없으면 지표를 만들지 않는다")
		void unparsableDatesProduceNothing() {
			ChatMetricAssembler.Assembled result = assembler.assemble(
					List.of(ok(ToolCode.STORE_FINANCIAL_READ, payload("어제", "오늘"))));

			assertThat(result.metrics()).isEmpty();
		}

		@Test
		@DisplayName("미분류 0건은 지표로 만들지 않는다 — 굳이 언급하면 답변이 산만해진다")
		void zeroCountsOmitted() {
			ChatMetricAssembler.Assembled result = assembler.assemble(
					List.of(ok(ToolCode.STORE_FINANCIAL_READ, payload("2026-06-01", "2026-08-31"))));

			assertThat(result.metrics()).extracting(SummaryMetric::code)
					.doesNotContain("UNCLASSIFIED_COUNT")
					.contains("UNMATCHED_COUNT");
		}

		@Test
		@DisplayName("월별 지표 코드에 YYYY_MM 이 붙는다 — 같은 코드가 두 값을 갖지 않는다")
		void monthlyCodesCarryMonth() {
			ChatMetricAssembler.Assembled result = assembler.assemble(
					List.of(ok(ToolCode.STORE_FINANCIAL_READ, payload("2026-06-01", "2026-08-31"))));

			assertThat(result.metrics()).extracting(SummaryMetric::code)
					.contains("SALES_2026_08", "MATERIAL_COST_RATIO_2026_08");
		}

		@Test
		@DisplayName("해석할 수 없는 month 는 그 달만 버린다")
		void badMonthDropsOnlyThatMonth() {
			Map<String, Object> row = payload("2026-06-01", "2026-08-31");
			row.put("monthly", List.of(
					new LinkedHashMap<>(Map.of("month", "2026-13", "sales", 1L)),
					new LinkedHashMap<>(Map.of("month", "2026-08", "sales", 32_400_000L))));

			ChatMetricAssembler.Assembled result =
					assembler.assemble(List.of(ok(ToolCode.STORE_FINANCIAL_READ, row)));

			assertThat(result.metrics()).extracting(SummaryMetric::code)
					.contains("SALES_2026_08")
					.doesNotContain("SALES_2026_13");
		}

		@Test
		@DisplayName("Twin 버전을 출처 식별자로 쓴다")
		void sourceCarriesTwinVersion() {
			ChatMetricAssembler.Assembled result = assembler.assemble(
					List.of(ok(ToolCode.STORE_FINANCIAL_READ, payload("2026-06-01", "2026-08-31"))));

			assertThat(result.sources()).singleElement().satisfies(s -> {
				assertThat(s.type()).isEqualTo(SourceType.STORE);
				assertThat(s.resourceType()).isEqualTo("FINANCIAL_TWIN");
				assertThat(s.version()).isEqualTo(14L);
			});
		}
	}

	// ────────────────────────────────────────────────────────────

	@Test
	@DisplayName("여러 출처가 순서대로 번호를 받는다")
	void multipleSourcesNumbered() {
		Map<String, Object> store = new LinkedHashMap<>();
		store.put("from", "2026-08-01");
		store.put("to", "2026-08-31");
		store.put("currentCashBalance", 1L);

		ChatMetricAssembler.Assembled result = assembler.assemble(List.of(
				ok(ToolCode.STORE_FINANCIAL_READ, store),
				ok(ToolCode.SCENARIO_READ, Map.of("scenarioId", "scn_1", "name", "계획"))));

		assertThat(result.sources()).extracting(AnswerSource::sourceId)
				.containsExactly("src_1", "src_2");
	}
}
