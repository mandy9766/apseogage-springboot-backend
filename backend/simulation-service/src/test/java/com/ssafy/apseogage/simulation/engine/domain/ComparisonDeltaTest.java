package com.ssafy.apseogage.simulation.engine.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link ComparisonDelta} — BE-025, Spec 2026-09-11-baseline-plan-comparison §테스트 기준 1~4, 17, 18.
 */
class ComparisonDeltaTest {

	private static final LocalDate BASE = LocalDate.of(2026, 9, 1);
	private static final YearMonth BASE_MONTH = YearMonth.of(2026, 9);
	private static final long STORE_ID = 42L;
	private static final long TWIN_VERSION = 7L;

	private final SimulationEngine engine = new SimulationEngine();

	private static CashflowEntry entry(LocalDate date, long won, String eventId) {
		return new CashflowEntry(date, Money.of(won), CashflowEntry.Origin.EXPECTED,
				eventId, "BANK_ACCOUNT", null);
	}

	private static MonthlyProjectionInput input(List<CashflowEntry> entries) {
		return new MonthlyProjectionInput(STORE_ID, TWIN_VERSION, BASE, BASE, Money.of(1_000_000L),
				Money.of(1_000_000L), Money.ZERO, Money.ZERO, Money.of(100_000L), null,
				BASE_MONTH.plusMonths(11).atEndOfMonth(), "HIGH", List.of(), entries);
	}

	@Test
	@DisplayName("월별 netCashFlow 차이는 plan-baseline 과 원 단위로 같고, 연간 차이는 월별 차이 12개의 합이다")
	void monthlyAndAnnualNetCashFlowDeltaMatch() {
		MonthlyProjection baseline = engine.runMonthly(input(List.of()));
		MonthlyProjection plan = engine.runMonthly(
				input(List.of(entry(BASE.plusDays(1), -300_000L, "card-1"))));

		ComparisonDelta delta = ComparisonDelta.of(baseline, plan);

		assertThat(delta.months()).hasSize(12);
		Money annualFromMonths = Money.ZERO;
		for (int i = 0; i < 12; i++) {
			ComparisonDelta.MonthDelta month = delta.months().get(i);
			Money expected = plan.months().get(i).netCashFlow().minus(baseline.months().get(i).netCashFlow());
			assertThat(month.netCashFlow()).isEqualTo(expected);
			annualFromMonths = annualFromMonths.plus(month.netCashFlow());
		}
		assertThat(delta.annualNetCashFlowDelta()).isEqualTo(annualFromMonths);
		assertThat(delta.annualNetCashFlowDelta()).isEqualTo(Money.of(-300_000L));
	}

	@Test
	@DisplayName("연간 차이를 endingBalance 차이의 합으로 만들지 않는다 — 한 달 지출은 그 뒤로도 누적돼 같은 지출을 여러 번 세게 된다")
	void annualDeltaIsNotSumOfEndingBalanceDeltas() {
		MonthlyProjection baseline = engine.runMonthly(input(List.of()));
		// 한 달(9월)에만 지출이 있는 카드 — endingBalance 차이는 9월부터 8월까지 계속 -300,000 이다.
		MonthlyProjection plan = engine.runMonthly(
				input(List.of(entry(BASE.plusDays(1), -300_000L, "card-1"))));

		ComparisonDelta delta = ComparisonDelta.of(baseline, plan);

		Money sumOfEndingBalanceDeltas = Money.ZERO;
		for (ComparisonDelta.MonthDelta month : delta.months()) {
			sumOfEndingBalanceDeltas = sumOfEndingBalanceDeltas.plus(month.endingBalance());
		}

		assertThat(delta.annualNetCashFlowDelta())
				.as("netCashFlow 차이 합은 그 달의 실제 영향(-300,000)만 반영한다")
				.isEqualTo(Money.of(-300_000L));
		assertThat(sumOfEndingBalanceDeltas)
				.as("endingBalance 차이의 합은 누적값을 12번 더해 다른 값이 된다 — 두 값이 갈리는 것으로 §핵심설계 2 를 고정한다")
				.isNotEqualTo(delta.annualNetCashFlowDelta());
	}

	@Test
	@DisplayName("cashIn·cashOut·endingBalance 차이는 별도 필드로 나오고 netCashFlow 와 섞이지 않는다 (NFR-035)")
	void cashInCashOutEndingBalanceAreSeparateFields() {
		MonthlyProjection baseline = engine.runMonthly(input(List.of()));
		MonthlyProjection plan = engine.runMonthly(input(
				List.of(entry(BASE.plusDays(1), 500_000L, "in"), entry(BASE.plusDays(1), -200_000L, "out"))));

		ComparisonDelta delta = ComparisonDelta.of(baseline, plan);
		ComparisonDelta.MonthDelta first = delta.months().get(0);

		assertThat(first.cashIn()).isEqualTo(Money.of(500_000L));
		assertThat(first.cashOut()).isEqualTo(Money.of(200_000L));
		assertThat(first.netCashFlow()).isEqualTo(Money.of(300_000L));
		assertThat(first.netCashFlow()).isNotEqualTo(first.cashIn());
		assertThat(first.netCashFlow()).isNotEqualTo(first.cashOut());
	}

	@Test
	@DisplayName("같은 Snapshot 불변성 — 한 Run의 BASELINE·SCENARIO는 같은 twinVersion·baseMonth·engineVersion 을 갖는다")
	void sameSnapshotInvariant() {
		MonthlyProjection baseline = engine.runMonthly(input(List.of()));
		MonthlyProjection plan = engine.runMonthly(input(List.of(entry(BASE.plusDays(1), -100_000L, "c1"))));

		ComparisonDelta delta = ComparisonDelta.of(baseline, plan);

		assertThat(delta.twinVersion()).isEqualTo(baseline.twinVersion()).isEqualTo(plan.twinVersion());
		assertThat(delta.baseMonth()).isEqualTo(baseline.baseMonth()).isEqualTo(plan.baseMonth());
		assertThat(delta.engineVersion()).isEqualTo(baseline.engineVersion()).isEqualTo(plan.engineVersion());
	}

	@Test
	@DisplayName("두 계열의 twinVersion 이 다르면 IllegalStateException — 계산 경로 결함으로 옮긴다(§예외상황 3)")
	void differentTwinVersionThrowsIllegalState() {
		MonthlyProjection baseline = engine.runMonthly(input(List.of()));
		MonthlyProjectionInput otherTwinInput = new MonthlyProjectionInput(STORE_ID, TWIN_VERSION + 1, BASE, BASE,
				Money.of(1_000_000L), Money.of(1_000_000L), Money.ZERO, Money.ZERO, Money.of(100_000L), null,
				BASE_MONTH.plusMonths(11).atEndOfMonth(), "HIGH", List.of(), List.of());
		MonthlyProjection plan = engine.runMonthly(otherTwinInput);

		assertThatThrownBy(() -> ComparisonDelta.of(baseline, plan))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	@DisplayName("기준월(months[0])에 걸친 카드 — 차이가 있어도 IllegalState 가 아니라 정상 차이로 계산된다")
	void firstMonthDeltaComputesNormally() {
		MonthlyProjection baseline = engine.runMonthly(input(List.of()));
		MonthlyProjection plan = engine.runMonthly(input(List.of(entry(BASE.plusDays(1), 200_000L, "c1"))));

		ComparisonDelta delta = ComparisonDelta.of(baseline, plan);

		assertThat(delta.months().get(0).cashIn()).isEqualTo(Money.of(200_000L));
	}
}
