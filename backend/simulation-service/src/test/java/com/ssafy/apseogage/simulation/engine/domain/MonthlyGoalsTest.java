package com.ssafy.apseogage.simulation.engine.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link MonthlyGoals} — BE-024, Spec 2026-09-11-dashboard-goal-metrics, BR-046.
 */
class MonthlyGoalsTest {

	private static final OperatingPolicy KEEP_RESERVE_30 = new OperatingPolicy(
			OperatingPolicy.ProfileType.KEEP_RESERVE, new BigDecimal("0.30"),
			"BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V6_20260908");

	private static final OperatingPolicy MAX_REVENUE = new OperatingPolicy(
			OperatingPolicy.ProfileType.MAX_REVENUE, null,
			"BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V6_20260908");

	@Test
	@DisplayName("KEEP_RESERVE 에서 targetBalance = max(wish, revenue×ratio) — wish 가 큰 달과 revenue×ratio 가 큰 달이 섞여도 각 달마다 정확하다")
	void keepReserveTakesMaxPerMonth() {
		List<Money> revenue = new ArrayList<>(Collections.nCopies(12, Money.of(1_000_000L)));
		revenue.set(0, Money.of(10_000_000L)); // 0.30 * 10,000,000 = 3,000,000 > wish(2,000,000)
		Money wish = Money.of(2_000_000L);

		MonthlyGoals goals = MonthlyGoals.of(KEEP_RESERVE_30, revenue, null, wish);

		assertThat(goals).isNotNull();
		// 0번째 달: revenue×ratio(3,000,000) > wish(2,000,000) → 3,000,000
		assertThat(goals.targetBalance().get(0)).isEqualTo(Money.of(3_000_000L));
		// 1번째 달: revenue×ratio(300,000) < wish(2,000,000) → wish 2,000,000
		assertThat(goals.targetBalance().get(1)).isEqualTo(Money.of(2_000_000L));
	}

	@Test
	@DisplayName("MAX_REVENUE 에서 targetBalance = wish 12칸이다 (비율 항 0)")
	void maxRevenueUsesWishOnly() {
		Money wish = Money.of(2_500_000L);
		MonthlyGoals goals = MonthlyGoals.of(MAX_REVENUE, null, null, wish);

		assertThat(goals).isNotNull();
		assertThat(goals.targetBalance()).hasSize(12);
		assertThat(goals.targetBalance()).allMatch(m -> m.equals(wish));
	}

	@Test
	@DisplayName("KEEP_RESERVE 인데 baselineRevenue 가 없으면 null 을 반환한다 — 0원으로 채우지 않는다")
	void keepReserveWithoutBaselineRevenueReturnsNull() {
		MonthlyGoals goals = MonthlyGoals.of(KEEP_RESERVE_30, null, null, Money.of(1_000_000L));
		assertThat(goals).isNull();
	}

	@Test
	@DisplayName("KEEP_RESERVE 인데 baselineRevenue 가 11칸이면 null 을 반환한다")
	void keepReserveWithElevenMonthsReturnsNull() {
		List<Money> revenue = new ArrayList<>(Collections.nCopies(11, Money.of(1_000_000L)));
		assertThat(MonthlyGoals.of(KEEP_RESERVE_30, revenue, null, Money.of(1_000_000L))).isNull();
	}

	@Test
	@DisplayName("KEEP_RESERVE 인데 baselineRevenue 가 13칸이면 null 을 반환한다")
	void keepReserveWithThirteenMonthsReturnsNull() {
		List<Money> revenue = new ArrayList<>(Collections.nCopies(13, Money.of(1_000_000L)));
		assertThat(MonthlyGoals.of(KEEP_RESERVE_30, revenue, null, Money.of(1_000_000L))).isNull();
	}

	private static final OperatingPolicy KEEP_RESERVE_30_V7 = new OperatingPolicy(
			OperatingPolicy.ProfileType.KEEP_RESERVE, new BigDecimal("0.30"),
			"BASELINE_NET_CASHFLOW", "MONTH_NET_CASHFLOW", "V7_20260921");

	private static final OperatingPolicy MAX_REVENUE_V7 = new OperatingPolicy(
			OperatingPolicy.ProfileType.MAX_REVENUE, null,
			"BASELINE_NET_CASHFLOW", "MONTH_NET_CASHFLOW", "V7_20260921");

	// ── V7 — BE-047, Spec 2026-09-21-keep-reserve-net-cashflow-goal ──────────

	@Test
	@DisplayName("V7 — 기준 순현금이 양수인 달은 target = 기준 × ratio 다")
	void v7PositiveMonthMultipliesByRatio() {
		List<Money> netCashflow = new ArrayList<>(Collections.nCopies(12, Money.of(5_000_000L)));

		MonthlyGoals goals = MonthlyGoals.of(KEEP_RESERVE_30_V7, null, netCashflow, Money.ZERO);

		assertThat(goals).isNotNull();
		assertThat(goals.targetBalance().get(0)).isEqualTo(Money.of(1_500_000L)); // 500만 × 0.30
	}

	/**
	 * <b>이 테스트가 부호 뒤집힘 버그를 막는다.</b> 음수에 비율을 곱하면 목표선이 더 아래로
	 * 내려가 "적자를 더 내도 된다"는 뜻이 된다 — 그래서 곱하지 않고 기준값 그대로 쓴다.
	 */
	@Test
	@DisplayName("V7 — 기준 순현금이 음수인 달은 비율을 곱하지 않고 기준값 그대로다")
	void v7NegativeMonthKeepsRawValue() {
		List<Money> netCashflow = new ArrayList<>(Collections.nCopies(12, Money.of(-2_000_000L)));

		MonthlyGoals goals = MonthlyGoals.of(KEEP_RESERVE_30_V7, null, netCashflow, Money.ZERO);

		assertThat(goals).isNotNull();
		assertThat(goals.targetBalance().get(0))
				.as("−200만 × 0.30 = −60만 이 아니라 −200만 그대로 — 적자를 더 내도 된다는 뜻이 되면 안 된다")
				.isEqualTo(Money.of(-2_000_000L));
	}

	@Test
	@DisplayName("V7 — storeReserveWish 는 흐름 목표에 섞이지 않는다")
	void v7DoesNotMixStoreReserveWish() {
		List<Money> netCashflow = new ArrayList<>(Collections.nCopies(12, Money.of(1_000_000L)));
		Money hugeWish = Money.of(999_000_000L);

		MonthlyGoals goals = MonthlyGoals.of(KEEP_RESERVE_30_V7, null, netCashflow, hugeWish);

		assertThat(goals).isNotNull();
		assertThat(goals.targetBalance().get(0))
				.as("희망 잔액이 커도 목표는 순현금 × 비율일 뿐이다 — max() 로 섞이지 않는다")
				.isEqualTo(Money.of(300_000L));
	}

	@Test
	@DisplayName("V7 — MAX_REVENUE 는 targetBalance = 0 이다 (storeReserveWish 자리를 비운다)")
	void v7MaxRevenueTargetIsZero() {
		MonthlyGoals goals = MonthlyGoals.of(MAX_REVENUE_V7, null, null, Money.of(5_000_000L));

		assertThat(goals).isNotNull();
		assertThat(goals.targetBalance()).allMatch(m -> m.equals(Money.ZERO));
	}

	@Test
	@DisplayName("V7 — baselineNetCashflow 가 없으면 null 을 반환한다. V6 baselineRevenue 유무는 상관없다")
	void v7WithoutBaselineNetCashflowReturnsNull() {
		List<Money> revenue = new ArrayList<>(Collections.nCopies(12, Money.of(1_000_000L)));
		assertThat(MonthlyGoals.of(KEEP_RESERVE_30_V7, revenue, null, Money.ZERO)).isNull();
	}

	@Test
	@DisplayName("V6 정책은 baselineNetCashflow 가 있어도 무시하고 baselineRevenue 로 계산한다")
	void v6IgnoresBaselineNetCashflowEvenIfPresent() {
		List<Money> revenue = new ArrayList<>(Collections.nCopies(12, Money.of(1_000_000L)));
		List<Money> netCashflow = new ArrayList<>(Collections.nCopies(12, Money.of(999_000_000L)));
		Money wish = Money.of(2_000_000L);

		MonthlyGoals goals = MonthlyGoals.of(KEEP_RESERVE_30, revenue, netCashflow, wish);

		assertThat(goals).isNotNull();
		assertThat(goals.targetBalance().get(0))
				.as("V6 은 revenue×ratio(300,000) < wish(2,000,000) 이므로 wish — netCashflow 를 봤다면 다른 값이 나온다")
				.isEqualTo(wish);
	}

	@Test
	@DisplayName("targetBalance 가 12칸이 아니면 레코드 생성을 거부한다")
	void constructorRejectsWrongSize() {
		assertThatThrownBy(() -> new MonthlyGoals(KEEP_RESERVE_30, null, null, Money.ZERO,
				List.of(Money.of(1_000_000L))))
				.isInstanceOf(IllegalArgumentException.class);
	}

	// ── V8 (2026-09-24, BR-046) — MAX_REVENUE 도 같은 비율로 목표를 만든다 ──

	@Test
	@DisplayName("V8 — MAX_REVENUE 의 목표는 같은 비율의 KEEP_RESERVE 목표와 칸마다 같다 (음수 달은 기준값)")
	void v8MaxRevenueUsesSameGoalAsKeepReserve() {
		List<Money> net = new ArrayList<>(Collections.nCopies(12, Money.of(5_000_000L)));
		net.set(3, Money.of(-2_000_000L));
		OperatingPolicy keepV8 = new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE,
				new BigDecimal("0.30"), "BASELINE_NET_CASHFLOW", "MONTH_NET_CASHFLOW", "V8_20260924");
		OperatingPolicy revenueV8 = new OperatingPolicy(OperatingPolicy.ProfileType.MAX_REVENUE,
				new BigDecimal("0.30"), "BASELINE_NET_CASHFLOW", "MONTH_NET_CASHFLOW", "V8_20260924");

		MonthlyGoals keep = MonthlyGoals.of(keepV8, null, net, Money.of(9_000_000L));
		MonthlyGoals revenue = MonthlyGoals.of(revenueV8, null, net, Money.of(9_000_000L));

		assertThat(revenue.targetBalance()).isEqualTo(keep.targetBalance());
		assertThat(revenue.targetBalance().get(0)).isEqualTo(Money.of(1_500_000L));
		assertThat(revenue.targetBalance().get(3)).isEqualTo(Money.of(-2_000_000L));
	}

	@Test
	@DisplayName("V8 — MAX_REVENUE 도 분모(baselineNetCashflow)가 없으면 목표를 만들지 않는다 (0원 추정 금지)")
	void v8MaxRevenueWithoutDenominatorReturnsNull() {
		OperatingPolicy revenueV8 = new OperatingPolicy(OperatingPolicy.ProfileType.MAX_REVENUE,
				new BigDecimal("0.30"), "BASELINE_NET_CASHFLOW", "MONTH_NET_CASHFLOW", "V8_20260924");

		assertThat(MonthlyGoals.of(revenueV8, null, null, Money.ZERO)).isNull();
	}
}
