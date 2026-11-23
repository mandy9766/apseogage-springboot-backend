package com.ssafy.apseogage.simulation.engine.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * {@link TwelveMonthSummary} — BE-024, Spec 2026-09-11-dashboard-goal-metrics.
 */
class TwelveMonthSummaryTest {

	private static final LocalDate BASE = LocalDate.of(2026, 9, 1);
	private static final YearMonth BASE_MONTH = YearMonth.of(2026, 9);
	private static final long STORE_ID = 42L;
	private static final long TWIN_VERSION = 7L;

	private final SimulationEngine engine = new SimulationEngine();

	private static CashflowEntry entry(LocalDate date, long won, String eventId) {
		return new CashflowEntry(date, Money.of(won), CashflowEntry.Origin.EXPECTED,
				eventId, "BANK_ACCOUNT", null);
	}

	private static MonthlyProjectionInput input(Money opening, List<CashflowEntry> entries) {
		return new MonthlyProjectionInput(
				STORE_ID, TWIN_VERSION, BASE, BASE, opening, opening, Money.ZERO, Money.ZERO,
				Money.ZERO, null, BASE_MONTH.plusMonths(11).atEndOfMonth(), "HIGH", List.of(), entries);
	}

	@Test
	@DisplayName("annualNetCashFlow 가 12개월 Σ(cashIn-cashOut) 과 원 단위로 같다")
	void annualNetCashFlowMatchesSumOfMonthlyNetCashFlow() {
		MonthlyProjection projection = engine.runMonthly(input(Money.of(1_000_000L),
				List.of(entry(BASE, 500_000L, "e1"), entry(BASE.plusMonths(2), -200_000L, "e2"))));

		Money expected = projection.months().stream()
				.map(MonthlyProjection.Month::netCashFlow)
				.reduce(Money.ZERO, Money::plus);

		TwelveMonthSummary summary = TwelveMonthSummary.of(projection);
		assertThat(summary.annualNetCashFlow()).isEqualTo(expected);
	}

	@Test
	@DisplayName("nextThreeMonthsNetCashFlow 는 months[1..3] 합계이고 기준월(months[0])을 포함하지 않는다")
	void nextThreeMonthsExcludesBaseMonth() {
		MonthlyProjection projection = engine.runMonthly(input(Money.of(1_000_000L), List.of(
				entry(BASE, 9_000_000L, "e0"),          // 기준월 — 제외돼야 값이 달라진다
				entry(BASE.plusMonths(1), 100_000L, "e1"),
				entry(BASE.plusMonths(2), 200_000L, "e2"),
				entry(BASE.plusMonths(3), 300_000L, "e3"))));

		TwelveMonthSummary summary = TwelveMonthSummary.of(projection);
		assertThat(summary.nextThreeMonthsNetCashFlow()).isEqualTo(Money.of(600_000L));
	}

	@Nested
	@DisplayName("averageMonthlyNetCashFlow — HALF_UP")
	class AverageRounding {

		@Test
		@DisplayName("음수 케이스 -1,000,006 / 12 = -83,334 (HALF_UP)")
		void negativeHalfUpRounding() {
			// 기준월에 -1,000,006 을 몰아 annualNetCashFlow = -1,000,006 이 되게 만든다.
			MonthlyProjectionInput in = input(Money.of(2_000_000L),
					List.of(entry(BASE, -1_000_006L, "e1")));
			MonthlyProjection projection = engine.runMonthly(in);
			// 잔여 11개월은 흐름이 없어 순현금흐름 0 — annualNetCashFlow = -1,000,006.
			assertThat(projection.months().get(0).netCashFlow()).isEqualTo(Money.of(-1_000_006L));

			TwelveMonthSummary summary = TwelveMonthSummary.of(projection);
			assertThat(summary.annualNetCashFlow()).isEqualTo(Money.of(-1_000_006L));
			assertThat(summary.averageMonthlyNetCashFlow()).isEqualTo(Money.of(-83_334L));
		}

		@Test
		@DisplayName(".5 올림 경계 — 6 / 12 = 0.5 는 HALF_UP 으로 1 로 올라간다")
		void halfBoundaryRoundsUp() {
			MonthlyProjectionInput in = input(Money.of(1_000_000L), List.of(entry(BASE, 6L, "e1")));
			MonthlyProjection projection = engine.runMonthly(in);

			TwelveMonthSummary summary = TwelveMonthSummary.of(projection);
			assertThat(summary.averageMonthlyNetCashFlow()).isEqualTo(Money.of(1L));
		}

		@Test
		@DisplayName("annualNetCashFlow=0 이면 averageMonthlyNetCashFlow=0 이다")
		void zeroAnnualMeansZeroAverage() {
			MonthlyProjection projection = engine.runMonthly(input(Money.ZERO, List.of()));
			TwelveMonthSummary summary = TwelveMonthSummary.of(projection);
			assertThat(summary.annualNetCashFlow()).isEqualTo(Money.ZERO);
			assertThat(summary.averageMonthlyNetCashFlow()).isEqualTo(Money.ZERO);
		}
	}

	@Test
	@DisplayName("negativeNetCashFlowMonthCount 는 netCashFlow < 0 인 월만 센다 — 0 인 월은 세지 않는다")
	void negativeMonthCountExcludesExactlyZero() {
		MonthlyProjectionInput in = input(Money.of(1_000_000L), List.of(
				entry(BASE.plusMonths(1), -100_000L, "e1"),  // 음수
				entry(BASE.plusMonths(2), 0L, "e2"),          // 0 원 흐름 자체는 그대로 두되
				entry(BASE.plusMonths(3), -200_000L, "e3")));  // 음수

		MonthlyProjection projection = engine.runMonthly(in);
		TwelveMonthSummary summary = TwelveMonthSummary.of(projection);
		assertThat(summary.negativeNetCashFlowMonthCount()).isEqualTo(2);
	}

	@Test
	@DisplayName("months 가 12칸이 아니면 거부한다")
	void rejectsWrongMonthCount() {
		MonthlyProjection wrongSize = new MonthlyProjection(
				SimulationEngine.ENGINE_VERSION, STORE_ID, TWIN_VERSION, BASE_MONTH,
				List.of(new MonthlyProjection.Month(BASE_MONTH, Money.ZERO, Money.ZERO, Money.ZERO, Money.ZERO, "HIGH")),
				new MonthlyRisk(Money.ZERO, BASE_MONTH, null, null, 0, Money.ZERO, null, null, null,
						new MonthlyRiskBasis(BASE_MONTH, BASE_MONTH, "MONTHLY", List.of())),
				new CurrentMonthBasis(BASE_MONTH, Money.ZERO, BASE, Money.ZERO, Money.ZERO, Money.ZERO, Money.ZERO),
				List.of());

		assertThatThrownBy(() -> TwelveMonthSummary.of(wrongSize))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("lowestNetCashFlowMonth 가 동률이면 가장 이른 달을 선택한다")
	void lowestMonthPicksEarliestOnTie() {
		MonthlyProjectionInput in = input(Money.of(1_000_000L), List.of(
				entry(BASE.plusMonths(2), -500_000L, "e1"),
				entry(BASE.plusMonths(5), -500_000L, "e2")));

		MonthlyProjection projection = engine.runMonthly(in);
		TwelveMonthSummary summary = TwelveMonthSummary.of(projection);
		assertThat(summary.lowestNetCashFlowMonth()).isEqualTo(BASE_MONTH.plusMonths(2));
	}
}
