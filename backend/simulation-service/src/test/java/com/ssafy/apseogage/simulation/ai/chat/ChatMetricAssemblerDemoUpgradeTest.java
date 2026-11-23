package com.ssafy.apseogage.simulation.ai.chat;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.chat.application.ChatMetricAssembler;
import com.ssafy.apseogage.simulation.ai.chat.domain.AnswerSource;
import com.ssafy.apseogage.simulation.ai.summary.application.FigureExtractor;
import com.ssafy.apseogage.simulation.ai.summary.application.SummaryVerifier;
import com.ssafy.apseogage.simulation.ai.summary.domain.GeneratedSummary;
import com.ssafy.apseogage.simulation.ai.summary.domain.MetricUnit;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryTimepoint;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.SourceType;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolBasis;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolResult;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Spec 2026-09-26 C1·C2·C4 — 계획 위험·가장 빠듯한 달, 최근 알림, 매출 기준 구분.
 *
 * <p>지표를 만드는 것만으로는 부족하다. <b>그 지표를 인용한 문장이 교차검증을 통과해야</b>
 * 답변이 나간다 — 그래서 실제 {@link SummaryVerifier} 로 대표 문장을 검증한다.
 */
class ChatMetricAssemblerDemoUpgradeTest {

	private final ChatMetricAssembler assembler = new ChatMetricAssembler();
	private final SummaryVerifier verifier = new SummaryVerifier(new FigureExtractor());

	private static final ToolBasis BASIS = new ToolBasis(14L, 5L);

	private static ToolResult ok(ToolCode code, Map<String, Object> payload) {
		return ToolResult.succeeded(code, payload, BASIS, 12L);
	}

	private static OffsetDateTime kst(int year, int month, int day) {
		return OffsetDateTime.of(year, month, day, 0, 0, 0, 0, ZoneOffset.ofHours(9));
	}

	private static SummaryMetric metric(ChatMetricAssembler.Assembled a, String code) {
		return a.metrics().stream().filter(m -> m.code().equals(code)).findFirst()
				.orElseThrow(() -> new AssertionError(code + " 가 없다"));
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("C1 계획 결과 — 위험 판정과 가장 빠듯한 달")
	class Plan {

		/** {@code SimulationResultReadTool} 이 담는 모양 그대로 — 시각은 OffsetDateTime 이다. */
		private Map<String, Object> payload(String verdict, int months) {
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("resultId", "res_01JAV8Q3M7XKPZ9WY2RTBCDEFG");
			row.put("riskVerdict", verdict);
			row.put("minimumBalance", 1_200_000L);
			row.put("maximumShortfall", 0L);
			row.put("safetyMargin", 200_000L);
			row.put("endingBalance", 30_000_000L);
			List<Map<String, Object>> timeline = new ArrayList<>();
			for (int i = 0; i < months; i++) {
				LocalDate start = LocalDate.of(2026, 10, 1).plusMonths(i);
				Map<String, Object> month = new LinkedHashMap<>();
				month.put("periodStart", kst(start.getYear(), start.getMonthValue(), 1));
				month.put("periodEnd", kst(start.getYear(), start.getMonthValue(), start.lengthOfMonth()));
				// 2027-03 이 가장 낮다. 2027-06 도 같은 값이지만 이른 달이 먼저다.
				long closing = start.equals(LocalDate.of(2027, 3, 1)) || start.equals(LocalDate.of(2027, 6, 1))
						? 21_034_500L : 25_000_000L + i * 100_000L;
				month.put("closingBalance", closing);
				timeline.add(month);
			}
			row.put("monthlyTimeline", timeline);
			row.put("firstCashGapAt", null);
			return row;
		}

		@Test
		@DisplayName("위험 판정을 라벨에 싣는다 — 값은 순서 번호다")
		void verdictIsLabelled() {
			ChatMetricAssembler.Assembled a = assembler.assemble(
					List.of(ok(ToolCode.SIMULATION_RESULT_READ, payload("RESERVE_BREACH", 12))));

			SummaryMetric verdict = metric(a, ChatMetricAssembler.PLAN_RISK_VERDICT);
			assertThat(verdict.label()).isEqualTo("계획 위험 판정: 최소 유지 잔액 미달");
			assertThat(verdict.value()).isEqualByComparingTo("1");
			assertThat(verdict.unit()).isEqualTo(MetricUnit.COUNT);
		}

		@Test
		@DisplayName("모르는 판정 값이면 판정 지표를 만들지 않는다 — 추측하지 않는다")
		void unknownVerdictIsDropped() {
			ChatMetricAssembler.Assembled a = assembler.assemble(
					List.of(ok(ToolCode.SIMULATION_RESULT_READ, payload("MAYBE", 12))));

			assertThat(a.metrics()).extracting(SummaryMetric::code)
					.doesNotContain(ChatMetricAssembler.PLAN_RISK_VERDICT);
		}

		@Test
		@DisplayName("가장 빠듯한 달은 월말 잔액 최소, 동률이면 이른 달 — 기간은 그 달이다")
		void tightestMonth() {
			ChatMetricAssembler.Assembled a = assembler.assemble(
					List.of(ok(ToolCode.SIMULATION_RESULT_READ, payload("SAFE", 12))));

			SummaryMetric tightest = metric(a, "PLAN_TIGHTEST_MONTH_END_BALANCE");
			assertThat(tightest.value()).isEqualByComparingTo(BigDecimal.valueOf(21_034_500L));
			assertThat(tightest.from()).isEqualTo(LocalDate.of(2027, 3, 1));
			assertThat(tightest.to()).isEqualTo(LocalDate.of(2027, 3, 31));
			assertThat(tightest.label()).contains("2027-03");
		}

		@Test
		@DisplayName("월말 잔액은 달마다 코드가 다르고 12개까지만 싣는다")
		void monthEndBalancesLimited() {
			ChatMetricAssembler.Assembled a = assembler.assemble(
					List.of(ok(ToolCode.SIMULATION_RESULT_READ, payload("SAFE", 14))));

			assertThat(a.metrics()).extracting(SummaryMetric::code)
					.filteredOn(c -> c.startsWith("PLAN_MONTH_END_BALANCE_"))
					.hasSize(12)
					.contains("PLAN_MONTH_END_BALANCE_2026_10", "PLAN_MONTH_END_BALANCE_2027_09")
					.doesNotContain("PLAN_MONTH_END_BALANCE_2027_10");
			assertThat(metric(a, "PLAN_MONTH_END_BALANCE_2027_03").from())
					.isEqualTo(LocalDate.of(2027, 3, 1));
		}

		@Test
		@DisplayName("'2027년 3월이 가장 빠듯해요 (월말 21,034,500원)' 이 교차검증을 통과한다")
		void verifierAcceptsTightestMonthSentence() {
			ChatMetricAssembler.Assembled a = assembler.assemble(
					List.of(ok(ToolCode.SIMULATION_RESULT_READ, payload("RESERVE_BREACH", 12))));

			GeneratedSummary draft = new GeneratedSummary(
					"지금 계획대로면 2027년 3월이 가장 빠듯해요 (월말 21,034,500원).",
					List.of("위험 판정은 최소 유지 잔액 미달이에요."), List.of());

			assertThat(verifier.verify(draft, a.metrics(), a.timepoints()).passed()).isTrue();
		}

		@Test
		@DisplayName("다른 금액을 말하면 여전히 폐기된다 — 지표를 늘렸다고 검증이 느슨해지지 않는다")
		void verifierStillRejectsWrongAmount() {
			ChatMetricAssembler.Assembled a = assembler.assemble(
					List.of(ok(ToolCode.SIMULATION_RESULT_READ, payload("SAFE", 12))));

			GeneratedSummary draft = new GeneratedSummary(
					"2027년 3월이 가장 빠듯해요 (월말 2,100만원).", List.of(), List.of());

			assertThat(verifier.verify(draft, a.metrics(), a.timepoints()).passed()).isFalse();
		}

		@Test
		@DisplayName("이전 분석 결과면 출처·한계에 기준 날짜를 밝히고 숫자는 그대로 쓴다 (Spec 2026-09-26-chat-accuracy-and-tone 2)")
		void earlierAnalysisIsLabelled() {
			Map<String, Object> current = payload("SAFE", 12);
			Map<String, Object> earlier = payload("SAFE", 12);
			earlier.put("previousAnalysis", true);
			// 09:00 이전 UTC 시각 — KST 로 읽어야 9월 20일이다.
			earlier.put("analyzedAt", OffsetDateTime.of(2026, 9, 19, 16, 0, 0, 0, ZoneOffset.UTC));
			earlier.put("scenarioVersion", 3L);

			ChatMetricAssembler.Assembled a = assembler.assemble(List.of(ok(ToolCode.SIMULATION_RESULT_READ, earlier)));
			ChatMetricAssembler.Assembled same = assembler.assemble(List.of(ok(ToolCode.SIMULATION_RESULT_READ, current)));

			assertThat(a.sources()).singleElement().satisfies(s -> {
				assertThat(s.label()).isEqualTo("이전 분석(9월 20일) 기준 계획 결과");
				assertThat(s.version()).as("결과의 계획 버전").isEqualTo(3L);
			});
			assertThat(a.limitations())
					.containsExactly("이전 분석(9월 20일) 기준 계획 결과예요. 최근 자료로 다시 계산하면 달라질 수 있어요.");
			assertThat(metric(a, "PLAN_TIGHTEST_MONTH_END_BALANCE").value())
					.isEqualByComparingTo(BigDecimal.valueOf(21_034_500L));
			assertThat(a.metrics()).as("숫자는 현재 결과와 같은 방식으로 그대로 옮긴다")
					.isEqualTo(same.metrics());

			assertThat(same.sources().get(0).label()).isEqualTo("계획 계산 결과");
			assertThat(same.limitations()).isEmpty();
		}

		@Test
		@DisplayName("현재 Twin 으로 다시 계산한 결과면 출처·한계에 기준 날짜와 저장 안 함을 밝히고 숫자는 그대로 쓴다")
		void recomputedPlanIsLabelled() {
			Map<String, Object> current = payload("SAFE", 12);
			Map<String, Object> recomputed = payload("SAFE", 12);
			recomputed.put("recomputed", true);
			recomputed.put("resultId", null);
			recomputed.put("analyzedAt", LocalDate.of(2026, 9, 24));

			ChatMetricAssembler.Assembled a = assembler.assemble(List.of(ok(ToolCode.SIMULATION_RESULT_READ, recomputed)));
			ChatMetricAssembler.Assembled same = assembler.assemble(List.of(ok(ToolCode.SIMULATION_RESULT_READ, current)));

			assertThat(a.sources()).singleElement().satisfies(s -> {
				assertThat(s.label()).isEqualTo("최근 분석(9월 24일) 기준으로 다시 계산한 계획 결과 (저장 안 함)");
				assertThat(s.referenceId()).as("저장한 결과가 없다 — 결과 화면 링크를 만들지 않는다").isNull();
			});
			assertThat(a.limitations())
					.containsExactly("목표 계획의 카드를 최근 분석 기준으로 다시 계산했어요. 저장된 결과는 바뀌지 않아요.");
			assertThat(a.metrics()).as("숫자는 저장 결과와 같은 방식으로 그대로 옮긴다").isEqualTo(same.metrics());
		}
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("C2 최근 알림")
	class Alerts {

		/** {@code AlertReadTool} 이 담는 모양. */
		private Map<String, Object> payload() {
			Map<String, Object> sales = new LinkedHashMap<>();
			sales.put("type", "SALES_DROP");
			sales.put("severity", "WARNING");
			sales.put("title", "매출이 평소보다 줄었어요");
			sales.put("createdAt", OffsetDateTime.of(2026, 9, 25, 23, 30, 0, 0, ZoneOffset.UTC));
			sales.put("previousValue", Map.of("amount", 1_250_000L));
			sales.put("currentValue", Map.of("amount", 850_000L));
			sales.put("changeRate", new BigDecimal("-0.32000000"));
			sales.put("baseline", "최근 4주 같은 요일 평균");

			Map<String, Object> material = new LinkedHashMap<>();
			material.put("type", "MATERIAL_COST_RATIO_SPIKE");
			material.put("severity", "WARNING");
			material.put("title", "재료비 비중이 높아졌어요");
			material.put("createdAt", OffsetDateTime.of(2026, 9, 1, 1, 0, 0, 0, ZoneOffset.ofHours(9)));

			return Map.of("alerts", List.of(sales, material));
		}

		@Test
		@DisplayName("알림마다 번호 붙은 코드 — 비교 기준·현재 값·변화율, 비교 기준 설명은 라벨에")
		void mapsAlertMetrics() {
			ChatMetricAssembler.Assembled a = assembler.assemble(List.of(ok(ToolCode.ALERT_READ, payload())));

			assertThat(metric(a, "ALERT_1_PREVIOUS_VALUE").value()).isEqualByComparingTo("1250000");
			assertThat(metric(a, "ALERT_1_PREVIOUS_VALUE").label()).contains("최근 4주 같은 요일 평균");
			assertThat(metric(a, "ALERT_1_CURRENT_VALUE").value()).isEqualByComparingTo("850000");
			// 방향은 라벨, 크기는 값 — "32.0% 줄었어요" 가 +32.0 으로 추출되므로.
			assertThat(metric(a, "ALERT_1_CHANGE_RATE").value()).isEqualByComparingTo("32.0");
			assertThat(metric(a, "ALERT_1_CHANGE_RATE").label()).contains("줄어든");
			assertThat(a.metrics()).extracting(SummaryMetric::code)
					.noneMatch(c -> c.startsWith("ALERT_2_"));
		}

		@Test
		@DisplayName("알림 날짜는 KST 로 읽은 확정 시점이다 — UTC 23:30 은 다음 날이다")
		void alertDatesAreTimepoints() {
			ChatMetricAssembler.Assembled a = assembler.assemble(List.of(ok(ToolCode.ALERT_READ, payload())));

			assertThat(a.timepoints()).extracting(SummaryTimepoint::code, SummaryTimepoint::date)
					.containsExactly(
							org.assertj.core.groups.Tuple.tuple("ALERT_1_CREATED_AT", LocalDate.of(2026, 9, 26)),
							org.assertj.core.groups.Tuple.tuple("ALERT_2_CREATED_AT", LocalDate.of(2026, 9, 1)));
		}

		@Test
		@DisplayName("출처는 내 가게(STORE) · 최근 알림 · 지표가 그 출처를 가리킨다")
		void sourceIsStoreAlerts() {
			ChatMetricAssembler.Assembled a = assembler.assemble(List.of(ok(ToolCode.ALERT_READ, payload())));

			AnswerSource source = a.sources().get(0);
			assertThat(source.type()).isEqualTo(SourceType.STORE);
			assertThat(source.resourceType()).isEqualTo("ALERT");
			assertThat(a.sourceIdsByMetric().get("ALERT_1_CHANGE_RATE")).containsExactly(source.sourceId());
		}

		@Test
		@DisplayName("'9월 26일 알림 — 평소 1,250,000원에서 850,000원으로 32.0% 줄었어요' 가 검증을 통과한다")
		void verifierAcceptsAlertSentence() {
			ChatMetricAssembler.Assembled a = assembler.assemble(List.of(ok(ToolCode.ALERT_READ, payload())));

			GeneratedSummary draft = new GeneratedSummary(
					"9월 26일에 매출이 평소보다 줄었다는 알림이 있었어요.",
					List.of("최근 4주 같은 요일 평균 1,250,000원과 비교해 850,000원으로 32.0% 줄었어요."),
					List.of());

			assertThat(verifier.verify(draft, a.metrics(), a.timepoints()).passed()).isTrue();
		}

		@Test
		@DisplayName("날짜를 읽을 수 있는 알림이 없으면 출처도 수치도 없다")
		void noDatedAlertsNoSource() {
			ChatMetricAssembler.Assembled a = assembler.assemble(List.of(ok(ToolCode.ALERT_READ,
					Map.of("alerts", List.of(Map.of("title", "날짜 없음"))))));

			assertThat(a.sources()).isEmpty();
			assertThat(a.metrics()).isEmpty();
		}
	}

	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("C4 매출 — 입금 기준과 POS 기준을 나눈다")
	class SalesBasis {

		private Map<String, Object> payload(Long posSales) {
			Map<String, Object> month = new LinkedHashMap<>();
			month.put("month", "2026-08");
			month.put("sales", 32_400_000L);
			month.put("posSales", posSales);
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("from", "2026-08-01");
			row.put("to", "2026-08-31");
			row.put("currentCashBalance", 8_700_000L);
			row.put("monthly", List.of(month));
			return row;
		}

		@Test
		@DisplayName("SALES_* 라벨은 '매출(입금 기준)', POS 가 있으면 POS_SALES_* 가 따로 선다")
		void labelsAndPos() {
			ChatMetricAssembler.Assembled a = assembler.assemble(
					List.of(ok(ToolCode.STORE_FINANCIAL_READ, payload(33_100_000L))));

			assertThat(metric(a, "SALES_2026_08").label()).isEqualTo("2026-08 매출(입금 기준)");
			assertThat(metric(a, "POS_SALES_2026_08").label()).isEqualTo("2026-08 매출(POS 기준)");
			assertThat(metric(a, "POS_SALES_2026_08").value()).isEqualByComparingTo("33100000");
		}

		@Test
		@DisplayName("POS 자료가 없으면 POS 지표를 만들지 않는다 — 0원으로 채우지 않는다")
		void noPosNoMetric() {
			ChatMetricAssembler.Assembled a = assembler.assemble(
					List.of(ok(ToolCode.STORE_FINANCIAL_READ, payload(null))));

			assertThat(a.metrics()).extracting(SummaryMetric::code).doesNotContain("POS_SALES_2026_08");
		}
	}
}
