package com.ssafy.apseogage.simulation.optimization.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.engine.domain.CashflowEntry;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyProjectionInput;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** {@link CardMonthScorer} — (카드 × 허용월) 단독 점수 (BE-033 Spec §구현범위 2). */
class CardMonthScorerTest {

	private static final LocalDate BASE = LocalDate.of(2026, 9, 1);
	private static final YearMonth BASE_MONTH = YearMonth.of(2026, 9);
	private static final long STORE_ID = 1L;
	private static final long TWIN_VERSION = 1L;

	private static MonthlyProjectionInput baselineInput(Money opening, List<CashflowEntry> entries) {
		return new MonthlyProjectionInput(
				STORE_ID, TWIN_VERSION, BASE, BASE, opening, opening, Money.ZERO, Money.ZERO,
				Money.of(500_000L), null, BASE_MONTH.plusMonths(11).atEndOfMonth(), "HIGH", List.of(), entries);
	}

	private static CashflowEntry entry(LocalDate date, long won) {
		return new CashflowEntry(date, Money.of(won), CashflowEntry.Origin.SCENARIO, null, null, null);
	}

	private static OperatingPolicy keepReserve() {
		return new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE, new BigDecimal("0.30"),
				"BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V6_20260908");
	}

	private static OperatingPolicy keepReserveV7() {
		return new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE, new BigDecimal("0.30"),
				"BASELINE_NET_CASHFLOW", "MONTH_NET_CASHFLOW", "V7_20260921");
	}

	private static List<Money> flatRevenue(long won) {
		return Collections.nCopies(12, Money.of(won));
	}

	@Test
	@DisplayName("baselineRevenue 가 있으면 목표 미달·최저 잔액을 실제 Engine 으로 계산한다")
	void scoresWithEngineWhenBaselineRevenuePresent() {
		MonthlyProjectionInput baseline = baselineInput(Money.of(10_000_000L), List.of());
		List<CashflowEntry> candidate = List.of(entry(YearMonth.of(2026, 10).atDay(1), -2_000_000L));

		CardMonthScore score = CardMonthScorer.score(
				baseline, candidate, keepReserve(), flatRevenue(10_000_000L), null, Money.of(1_000_000L));

		assertThat(score.evaluable()).isTrue();
		assertThat(score.minimumCashBuffer()).isNotNull();
		assertThat(score.hasCashGap()).isFalse();
	}

	@Test
	@DisplayName("배치로 잔액이 0원 아래로 내려가면 hasCashGap=true 다")
	void detectsCashGapFromCandidatePlacement() {
		MonthlyProjectionInput baseline = baselineInput(Money.of(1_000_000L), List.of());
		List<CashflowEntry> candidate = List.of(entry(YearMonth.of(2026, 9).atDay(15), -5_000_000L));

		CardMonthScore score = CardMonthScorer.score(
				baseline, candidate, keepReserve(), flatRevenue(10_000_000L), null, Money.of(1_000_000L));

		assertThat(score.hasCashGap()).isTrue();
		assertThat(score.minimumCashBuffer().isNegative()).isTrue();
	}

	@Test
	@DisplayName("baselineRevenue 가 없으면(OQ-031/036) 0으로 대체하지 않고 evaluable=false 다")
	void notEvaluableWithoutBaselineRevenue() {
		MonthlyProjectionInput baseline = baselineInput(Money.of(10_000_000L), List.of());
		List<CashflowEntry> candidate = List.of(entry(YearMonth.of(2026, 10).atDay(1), -1_000_000L));

		CardMonthScore score = CardMonthScorer.score(
				baseline, candidate, keepReserve(), null, null, Money.of(1_000_000L));

		assertThat(score.evaluable()).isFalse();
		assertThat(score.shortfallTotal()).isNull();
		// baselineRevenue 없이도 잔액 자체는 계산 가능해야 한다 — hasCashGap 판정은 유지된다.
		assertThat(score.minimumCashBuffer()).isNotNull();
	}

	@Test
	@DisplayName("V7 — baselineNetCashflow 로 목표 미달을 실제 Engine 으로 계산한다")
	void v7ScoresWithNetCashflowBasis() {
		MonthlyProjectionInput baseline = baselineInput(Money.of(10_000_000L), List.of());
		List<CashflowEntry> candidate = List.of(entry(YearMonth.of(2026, 10).atDay(1), -2_000_000L));

		CardMonthScore score = CardMonthScorer.score(
				baseline, candidate, keepReserveV7(), null, flatRevenue(10_000_000L), Money.of(1_000_000L));

		assertThat(score.evaluable()).isTrue();
		assertThat(score.minimumCashBuffer()).isNotNull();
	}

	@Test
	@DisplayName("V7 — baselineNetCashflow 가 없으면 evaluable=false 다. baselineRevenue 유무는 상관없다")
	void v7NotEvaluableWithoutBaselineNetCashflow() {
		MonthlyProjectionInput baseline = baselineInput(Money.of(10_000_000L), List.of());
		List<CashflowEntry> candidate = List.of(entry(YearMonth.of(2026, 10).atDay(1), -1_000_000L));

		CardMonthScore score = CardMonthScorer.score(
				baseline, candidate, keepReserveV7(), flatRevenue(10_000_000L), null, Money.of(1_000_000L));

		assertThat(score.evaluable()).isFalse();
		assertThat(score.shortfallTotal()).isNull();
	}

	@Test
	@DisplayName("같은 입력을 두 번 계산하면 완전히 같은 점수가 나온다 (결정론)")
	void isDeterministic() {
		MonthlyProjectionInput baseline = baselineInput(Money.of(5_000_000L), List.of());
		List<CashflowEntry> candidate = List.of(entry(YearMonth.of(2026, 11).atDay(1), -1_500_000L));

		CardMonthScore first = CardMonthScorer.score(
				baseline, candidate, keepReserve(), flatRevenue(8_000_000L), null, Money.of(2_000_000L));
		CardMonthScore second = CardMonthScorer.score(
				baseline, candidate, keepReserve(), flatRevenue(8_000_000L), null, Money.of(2_000_000L));

		assertThat(first).isEqualTo(second);
	}

	// ── placementMonthMargin (Spec 2026-09-24 §3, FR-OPT-003 ①) ──

	@Test
	@DisplayName("V6 배치 월 여유액 = 그 달 월말 잔액 − 목표 (목표 = max(희망 잔액, 매출×비율))")
	void placementMonthMarginV6IsEndingBalanceMinusTarget() {
		MonthlyProjectionInput baseline = baselineInput(Money.of(10_000_000L), List.of());
		YearMonth oct = YearMonth.of(2026, 10);

		CardMonthScore score = CardMonthScorer.score(baseline, List.of(entry(oct.atDay(1), -2_000_000L)),
				keepReserve(), flatRevenue(10_000_000L), null, Money.of(1_000_000L), oct);

		// 10월 말 잔액 800만 − 목표 max(100만, 1,000만×0.3=300만) = 500만
		assertThat(score.placementMonthMargin()).isEqualTo(Money.of(5_000_000L));
	}

	@Test
	@DisplayName("V7 배치 월 여유액 = 그 달 계획 순현금 − 목표 (기준 순현금 0 이면 목표 0)")
	void placementMonthMarginV7IsNetCashflowMinusTarget() {
		MonthlyProjectionInput baseline = baselineInput(Money.of(10_000_000L), List.of());
		YearMonth oct = YearMonth.of(2026, 10);

		CardMonthScore score = CardMonthScorer.score(baseline, List.of(entry(oct.atDay(1), -2_000_000L)),
				keepReserveV7(), null, Collections.nCopies(12, Money.ZERO), Money.ZERO, oct);

		assertThat(score.placementMonthMargin()).isEqualTo(Money.of(-2_000_000L));
	}

	@Test
	@DisplayName("배치 월을 주지 않으면(후보 전체 평가) 배치 월 여유액은 null 이다")
	void placementMonthMarginIsNullWithoutMonth() {
		MonthlyProjectionInput baseline = baselineInput(Money.of(10_000_000L), List.of());
		List<CashflowEntry> candidate = List.of(entry(YearMonth.of(2026, 10).atDay(1), -2_000_000L));

		assertThat(CardMonthScorer.score(baseline, candidate, keepReserve(), flatRevenue(10_000_000L), null,
				Money.ZERO).placementMonthMargin()).isNull();
		assertThat(CardMonthScorer.score(baseline, candidate, keepReserve(), null, null, Money.ZERO,
				YearMonth.of(2026, 10)).placementMonthMargin())
				.as("목표를 못 그으면(V6 분모 없음) 여유액을 지어내지 않는다")
				.isNull();
	}
}
