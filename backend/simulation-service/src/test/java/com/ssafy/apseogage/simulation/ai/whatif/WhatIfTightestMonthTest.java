package com.ssafy.apseogage.simulation.ai.whatif;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.summary.application.FigureExtractor;
import com.ssafy.apseogage.simulation.ai.summary.application.SummaryVerifier;
import com.ssafy.apseogage.simulation.ai.summary.domain.GeneratedSummary;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryTimepoint;
import com.ssafy.apseogage.simulation.ai.whatif.application.WhatIfAnswers;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 가정 계산의 "가장 빠듯한 달" 은 계획 시작 뒤에서 고른다 (Spec 2026-09-26-ai-answer-polish 4).
 *
 * <p>0926 리허설: "12월부터 월 120만원으로 알바 한 명 뽑으면?" 에 "2026년 9월이 가장 빠듯한 달" 이라고
 * 답했다. 9월은 계획 전이라 지금 그대로와 같은 달이다.
 */
class WhatIfTightestMonthTest {

	private static final List<String> MONTHS = List.of(
			"2026-09", "2026-10", "2026-11", "2026-12", "2027-01", "2027-02",
			"2027-03", "2027-04", "2027-05", "2027-06", "2027-07", "2027-08");
	// 9월이 12개월 중 가장 낮다 — 계획 전이라 두 선이 같다.
	private static final List<Long> BASELINE = List.of(
			30_819_966L, 32_000_000L, 33_000_000L, 34_000_000L, 35_000_000L, 36_000_000L,
			34_500_000L, 37_000_000L, 38_000_000L, 39_000_000L, 40_000_000L, 41_000_000L);
	// 12월부터 월 120만원이 빠진다. 계획 시작 뒤 가장 낮은 달은 2027년 3월이다.
	private static final List<Long> PLAN = List.of(
			30_819_966L, 32_000_000L, 33_000_000L, 32_800_000L, 32_600_000L, 32_400_000L,
			29_700_000L, 31_000_000L, 30_800_000L, 30_600_000L, 30_400_000L, 30_200_000L);

	private static Map<String, Object> payload(boolean withMonthly) {
		Map<String, Object> planRisk = new LinkedHashMap<>();
		planRisk.put("minimumBalance", 29_700_000L);
		planRisk.put("minimumMonth", "2027-03");
		planRisk.put("endingBalance", 30_200_000L);
		Map<String, Object> baselineRisk = new LinkedHashMap<>();
		baselineRisk.put("minimumBalance", 30_819_966L);
		baselineRisk.put("minimumMonth", "2026-09");
		baselineRisk.put("endingBalance", 41_000_000L);

		Map<String, Object> out = new LinkedHashMap<>();
		out.put("status", "COMPUTED");
		out.put("title", "알바 채용");
		out.put("recurring", true);
		out.put("amount", 1_200_000L);
		out.put("startMonth", "2026-12");
		out.put("twinVersion", 18L);
		out.put("baseMonth", "2026-09");
		out.put("lastMonth", "2027-08");
		if (withMonthly) {
			out.put("months", MONTHS);
			out.put("baseline", BASELINE);
			out.put("plan", PLAN);
		}
		out.put("reserve", 5_000_000L);
		out.put("planRisk", planRisk);
		out.put("baselineRisk", baselineRisk);
		return out;
	}

	private static SummaryMetric metric(WhatIfAnswers.Assembly a, String code) {
		return a.metrics().stream().filter(m -> m.code().equals(code)).findFirst().orElse(null);
	}

	@Test
	@DisplayName("가장 빠듯한 달은 계획 시작 뒤에서 고르고, 같은 달 지금 그대로와 차이를 함께 준다")
	void picksTightestMonthAfterStartWithBaselineDiff() {
		WhatIfAnswers.Assembly a = WhatIfAnswers.assemble(payload(true), "src_1");

		LocalDate march = LocalDate.of(2027, 3, 1);
		assertThat(metric(a, "WHAT_IF_PLAN_MIN_BALANCE")).satisfies(m -> {
			assertThat(m.value()).isEqualByComparingTo(BigDecimal.valueOf(29_700_000L));
			assertThat(m.label()).isEqualTo("이 계획을 시작한 뒤 가장 빠듯한 달(2027년 3월) 월말 잔액");
			assertThat(m.from()).isEqualTo(march);
			assertThat(m.to()).isEqualTo(LocalDate.of(2027, 3, 31));
		});
		assertThat(metric(a, "WHAT_IF_BASELINE_SAME_MONTH_BALANCE")).satisfies(m -> {
			assertThat(m.value()).isEqualByComparingTo(BigDecimal.valueOf(34_500_000L));
			assertThat(m.label()).isEqualTo("지금 그대로면 같은 달(2027년 3월) 월말 잔액");
		});
		// 34,500,000 - 29,700,000 = 4,800,000. 부호는 라벨에 있다.
		assertThat(metric(a, "WHAT_IF_TIGHTEST_MONTH_GAP")).satisfies(m -> {
			assertThat(m.value()).isEqualByComparingTo(BigDecimal.valueOf(4_800_000L));
			assertThat(m.label()).isEqualTo("가장 빠듯한 달(2027년 3월)에 지금 그대로보다 적은 돈");
		});
		assertThat(a.timepoints()).filteredOn(t -> t.code().equals("WHAT_IF_PLAN_MIN_MONTH"))
				.extracting(SummaryTimepoint::date).containsExactly(march);
		// 최소 유지 잔액 대비도 같은 달 기준이다. 29,700,000 - 5,000,000.
		assertThat(metric(a, "WHAT_IF_RESERVE_MARGIN").value())
				.isEqualByComparingTo(BigDecimal.valueOf(24_700_000L));
	}

	@Test
	@DisplayName("계획 시작 전 달이 12개월 최저여도 그 달을 고르지 않는다")
	@SuppressWarnings("unchecked")
	void ignoresMonthsBeforeStart() {
		Map<String, Object> p = payload(true);
		// Engine 의 12개월 최저가 계획 전 9월이라고 하자 (리허설 상황).
		((Map<String, Object>) p.get("planRisk")).put("minimumBalance", 30_819_966L);
		((Map<String, Object>) p.get("planRisk")).put("minimumMonth", "2026-09");

		WhatIfAnswers.Assembly a = WhatIfAnswers.assemble(p, "src_1");

		assertThat(metric(a, "WHAT_IF_PLAN_MIN_BALANCE").from()).isEqualTo(LocalDate.of(2027, 3, 1));
		assertThat(a.timepoints()).filteredOn(t -> t.code().equals("WHAT_IF_PLAN_MIN_MONTH"))
				.extracting(SummaryTimepoint::date).containsExactly(LocalDate.of(2027, 3, 1));
	}

	@Test
	@DisplayName("월별 값이 없으면 Engine 의 12개월 최저를 쓰고 같은 달 비교는 내지 않는다")
	void fallsBackToEngineMinimum() {
		WhatIfAnswers.Assembly a = WhatIfAnswers.assemble(payload(false), "src_1");

		assertThat(metric(a, "WHAT_IF_PLAN_MIN_BALANCE").value()).isEqualByComparingTo(BigDecimal.valueOf(29_700_000L));
		assertThat(metric(a, "WHAT_IF_BASELINE_SAME_MONTH_BALANCE")).isNull();
		assertThat(metric(a, "WHAT_IF_TIGHTEST_MONTH_GAP")).isNull();
	}

	@Test
	@DisplayName("지표대로 쓴 문장('지금 그대로보다 N원 적어요')이 교차검증을 통과한다")
	void verifierAcceptsTheSentence() {
		WhatIfAnswers.Assembly a = WhatIfAnswers.assemble(payload(true), "src_1");
		GeneratedSummary draft = new GeneratedSummary(
				"이 계획대로면 2027년 3월이 가장 빠듯하고 월말 잔액은 29,700,000원이에요.",
				List.of("같은 달 지금 그대로보다 4,800,000원 적어요."), List.of());

		assertThat(new SummaryVerifier(new FigureExtractor())
				.verify(draft, a.metrics(), a.timepoints()).passed()).isTrue();
	}
}
