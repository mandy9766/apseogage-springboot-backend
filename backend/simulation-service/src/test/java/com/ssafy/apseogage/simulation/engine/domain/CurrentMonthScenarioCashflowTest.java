package com.ssafy.apseogage.simulation.engine.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.Test;

class CurrentMonthScenarioCashflowTest {
	@Test
	void staleSnapshotDoesNotTurnPriorMonthCardsIntoCurrentMonthCosts() {
		LocalDate base = LocalDate.of(2026, 10, 2);
		LocalDate asOf = LocalDate.of(2026, 9, 20);
		var entries = List.of(
				new CashflowEntry(LocalDate.of(2026, 9, 1), Money.of(-12_000_000), CashflowEntry.Origin.SCENARIO),
				new CashflowEntry(LocalDate.of(2026, 10, 1), Money.of(-1_000_000), CashflowEntry.Origin.SCENARIO));
		var result = new SimulationEngine().runDaily(new DailyLedgerInput(1, 1, base, asOf,
				Money.of(10_000_000), Money.ZERO, "HIGH", List.of(), entries));
		assertThat(result.days().getFirst().endingBalance()).isEqualTo(Money.of(9_000_000));
	}

	@Test
	void explicitPriorDatesAndTwinForecastsKeepTheirExistingLowerBound() {
		LocalDate base = LocalDate.of(2026, 9, 20);
		var entries = List.of(
				new CashflowEntry(base.withDayOfMonth(5), Money.of(-12_000_000), CashflowEntry.Origin.SCENARIO),
				new CashflowEntry(base.withDayOfMonth(1), Money.of(-2_000_000), CashflowEntry.Origin.EXPECTED),
				new CashflowEntry(base.withDayOfMonth(1), Money.of(-3_000_000), CashflowEntry.Origin.PLANNED));
		var result = new SimulationEngine().runDaily(new DailyLedgerInput(1, 1, base, base,
				Money.of(10_000_000), Money.ZERO, "HIGH", List.of(), entries));
		assertThat(result.days().getFirst().endingBalance()).isEqualTo(Money.of(10_000_000));
		assertThat(result.days().getFirst().events()).isEmpty();
	}

	@Test
	void currentMonthScenarioCostAppliesOnceWithoutReplayingPriorActuals() {
		LocalDate base = LocalDate.of(2026, 9, 20);
		List<CashflowEntry> entries = List.of(
				new CashflowEntry(base.withDayOfMonth(1), Money.of(-12_000_000), CashflowEntry.Origin.SCENARIO,
						"scenario-cost", "CARD", "equipment"),
				new CashflowEntry(base.withDayOfMonth(1), Money.of(5_000_000), CashflowEntry.Origin.OBSERVED),
				new CashflowEntry(base.minusMonths(1).withDayOfMonth(1), Money.of(-9_000_000), CashflowEntry.Origin.SCENARIO),
				new CashflowEntry(base.plusMonths(1).withDayOfMonth(1), Money.of(-1_000_000), CashflowEntry.Origin.SCENARIO));
		var engine = new SimulationEngine();
		var daily = engine.runDaily(new DailyLedgerInput(1, 1, base, base, Money.of(10_000_000),
				Money.ZERO, "HIGH", List.of(), entries));
		var monthly = engine.runMonthly(new MonthlyProjectionInput(1, 1, base, base, Money.of(10_000_000),
				Money.of(5_000_000), Money.of(5_000_000), Money.ZERO, Money.ZERO, null,
				YearMonth.from(base).plusMonths(11).atEndOfMonth(), "HIGH", List.of(), entries));
		assertThat(daily.days().getFirst().cashOut()).isEqualTo(Money.of(12_000_000));
		assertThat(daily.days().getFirst().endingBalance()).isEqualTo(Money.of(-2_000_000));
		assertThat(daily.days().getFirst().events()).singleElement().satisfies(event -> {
			assertThat(event.date()).isEqualTo(base);
			assertThat(event.eventId()).isEqualTo("scenario-cost");
		});
		assertThat(monthly.months().getFirst().endingBalance()).isEqualTo(Money.of(-2_000_000));
		assertThat(monthly.months().get(1).endingBalance()).isEqualTo(Money.of(-3_000_000));
	}
}
