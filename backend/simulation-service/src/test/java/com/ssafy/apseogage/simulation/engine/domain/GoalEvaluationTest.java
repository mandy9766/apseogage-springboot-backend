package com.ssafy.apseogage.simulation.engine.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * {@link GoalEvaluation} — BE-024, Spec 2026-09-11-dashboard-goal-metrics, prototype-v6.md §3.
 *
 * <p>{@code SimulationJobWorker} 는 이미 {@code resolveOperatingPolicy} 로
 * {@code scenario_version.operating_policy} 를 읽어 배선하고,
 * {@code SimulationJobWorkerTest}(운영 유형 불변성 테스트)가 그 배선 경로를 저장 계층까지 검증한다.
 * 이 클래스는 배선 부재 때문이 아니라, 배선과 무관하게 {@link MonthlyGoals}/{@link GoalEvaluation}
 * 레벨에서 "같은 MonthlyProjection에 KEEP_RESERVE와 MAX_REVENUE 목표를 각각 평가해도
 * months[]/risk 자체는 손대지 않는다"는 순수성을 더 빠르고 좁게 확인하기 위해 둔다.
 */
class GoalEvaluationTest {

	private static final LocalDate BASE = LocalDate.of(2026, 9, 1);
	private static final YearMonth BASE_MONTH = YearMonth.of(2026, 9);
	private static final long STORE_ID = 42L;
	private static final long TWIN_VERSION = 7L;

	private static final OperatingPolicy KEEP_RESERVE_30 = new OperatingPolicy(
			OperatingPolicy.ProfileType.KEEP_RESERVE, new BigDecimal("0.30"),
			"BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V6_20260908");

	private static final OperatingPolicy MAX_REVENUE = new OperatingPolicy(
			OperatingPolicy.ProfileType.MAX_REVENUE, null,
			"BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V6_20260908");

	private final SimulationEngine engine = new SimulationEngine();

	private static MonthlyProjectionInput input(Money opening, List<Money> monthlyGoals) {
		return new MonthlyProjectionInput(
				STORE_ID, TWIN_VERSION, BASE, BASE, opening, opening, Money.ZERO, Money.ZERO,
				Money.ZERO, monthlyGoals, BASE_MONTH.plusMonths(11).atEndOfMonth(), "HIGH", List.of(), List.of());
	}

	@Test
	@DisplayName("goalEvaluation.minimumGoalMargin 이 monthlyRisk.minimumGoalMargin 과 같다")
	void minimumGoalMarginEqualsMonthlyRiskValue() {
		Money wish = Money.of(1_000_000L);
		MonthlyGoals goals = MonthlyGoals.of(MAX_REVENUE, null, null, wish);
		MonthlyProjection projection = engine.runMonthly(input(Money.of(500_000L), goals.targetBalance()));

		GoalEvaluation evaluation = GoalEvaluation.evaluate(MAX_REVENUE, goals, projection, projection.risk());

		assertThat(evaluation.minimumGoalMargin()).isEqualTo(projection.risk().minimumGoalMargin());
	}

	@Test
	@DisplayName("shortfall = max(0, target-ending) 이고 목표를 넘긴 달은 0 이다")
	void shortfallIsMaxOfZeroAndDeficit() {
		Money wish = Money.of(1_000_000L);
		MonthlyGoals goals = MonthlyGoals.of(MAX_REVENUE, null, null, wish);
		// 잔액(500,000) < 목표(1,000,000) 인 모든 달 — 전부 미달.
		MonthlyProjection projection = engine.runMonthly(input(Money.of(500_000L), goals.targetBalance()));

		GoalEvaluation evaluation = GoalEvaluation.evaluate(MAX_REVENUE, goals, projection, projection.risk());

		assertThat(evaluation.monthly()).allMatch(m -> m.shortfall().equals(Money.of(500_000L)));
		assertThat(evaluation.shortfallMonthCount()).isEqualTo(12);
	}

	@Test
	@DisplayName("목표보다 잔액이 큰 달은 shortfall=0 이고 shortfallMonthCount 에 포함되지 않는다")
	void aboveTargetMonthsAreNotShortfall() {
		Money wish = Money.of(500_000L);
		MonthlyGoals goals = MonthlyGoals.of(MAX_REVENUE, null, null, wish);
		MonthlyProjection projection = engine.runMonthly(input(Money.of(1_000_000L), goals.targetBalance()));

		GoalEvaluation evaluation = GoalEvaluation.evaluate(MAX_REVENUE, goals, projection, projection.risk());

		assertThat(evaluation.shortfallMonthCount()).isZero();
		assertThat(evaluation.monthly()).allMatch(m -> m.shortfall().equals(Money.ZERO));
		assertThat(evaluation.status()).isEqualTo(GoalEvaluation.Status.MET);
	}

	@Nested
	@DisplayName("V7 — BE-047, 순현금흐름 기준")
	class NetCashflowBasis {

		private final OperatingPolicy keepReserve30V7 = new OperatingPolicy(
				OperatingPolicy.ProfileType.KEEP_RESERVE, new BigDecimal("0.30"),
				"BASELINE_NET_CASHFLOW", "MONTH_NET_CASHFLOW", "V7_20260921");

		/**
		 * <b>V6/V7 의 핵심 차이를 한 테스트에서 대비한다.</b> 월말 누적 잔액이 목표를 훌쩍
		 * 넘겨도(통장이 두둑해도) 그 달의 순현금흐름 자체가 목표에 못 미치면 V7 은 미달로 잡는다 —
		 * V6 이라면 누적 잔액만 보고 항상 달성으로 잘못 판정했을 상황이다(2026-09-21 실측).
		 */
		@Test
		@DisplayName("월말 잔액은 목표를 넘어도 그 달 순현금흐름이 목표 미달이면 shortfall > 0 이다")
		void shortfallComparesNetCashflowNotEndingBalance() {
			List<Money> netCashflow = new ArrayList<>(Collections.nCopies(12, Money.of(5_000_000L)));
			MonthlyGoals goals = MonthlyGoals.of(keepReserve30V7, null, netCashflow, Money.ZERO);
			assertThat(goals).isNotNull();
			assertThat(goals.targetBalance().get(0)).isEqualTo(Money.of(1_500_000L)); // 500만 × 0.30

			// 개시 잔액 2억(누적 잔액은 목표를 훨씬 넘김) — 그런데 그 달 자체의 순현금흐름은
			// CashflowEntry 로 100만만 넣어 목표(150만)에 못 미치게 만든다.
			CashflowEntry inflow = new CashflowEntry(BASE.plusDays(1), Money.of(1_000_000L),
					CashflowEntry.Origin.EXPECTED, "e1", "BANK_ACCOUNT", null);
			MonthlyProjectionInput in = new MonthlyProjectionInput(
					STORE_ID, TWIN_VERSION, BASE, BASE, Money.of(200_000_000L), Money.of(200_000_000L),
					Money.ZERO, Money.ZERO, Money.ZERO, goals.targetBalance(),
					BASE_MONTH.plusMonths(11).atEndOfMonth(), "HIGH", List.of(), List.of(inflow));
			MonthlyProjection projection = engine.runMonthly(in);

			assertThat(projection.months().get(0).endingBalance())
					.as("월말 누적 잔액 자체는 목표(150만)를 훨씬 넘는다")
					.isEqualTo(Money.of(201_000_000L));

			GoalEvaluation evaluation = GoalEvaluation.evaluate(keepReserve30V7, goals, projection, projection.risk());

			assertThat(evaluation.targetMetric()).isEqualTo("MONTH_NET_CASHFLOW");
			assertThat(evaluation.monthly().get(0).netCashflow()).isEqualTo(Money.of(1_000_000L));
			assertThat(evaluation.monthly().get(0).shortfall())
					.as("누적 잔액이 아니라 그 달 순현금흐름(100만)과 목표(150만)를 비교한다")
					.isEqualTo(Money.of(500_000L));
			assertThat(evaluation.status()).isEqualTo(GoalEvaluation.Status.TARGET_SHORTFALL);
		}

		@Test
		@DisplayName("Cash Gap 판정은 V7 에서도 월말 잔액 기준 그대로다 — 순현금흐름과 무관하다")
		void hardConstraintStaysEndingBalanceBasedEvenInV7() {
			List<Money> netCashflow = new ArrayList<>(Collections.nCopies(12, Money.of(1_000_000L)));
			MonthlyGoals goals = MonthlyGoals.of(keepReserve30V7, null, netCashflow, Money.ZERO);
			MonthlyProjection projection = engine.runMonthly(input(Money.of(-500_000L), goals.targetBalance()));

			GoalEvaluation evaluation = GoalEvaluation.evaluate(keepReserve30V7, goals, projection, projection.risk());

			assertThat(projection.risk().firstCashGapMonth()).isNotNull();
			assertThat(evaluation.hardConstraintsSatisfied()).isFalse();
		}

		@Test
		@DisplayName("targetMetric 이 없으면(NOT_EVALUABLE) null 이다")
		void targetMetricNullWhenNotEvaluable() {
			MonthlyGoals goals = MonthlyGoals.of(keepReserve30V7, null, null, Money.ZERO);
			assertThat(goals).isNull();

			MonthlyProjection projection = engine.runMonthly(input(Money.of(1_000_000L), null));
			GoalEvaluation evaluation = GoalEvaluation.evaluate(keepReserve30V7, goals, projection, projection.risk());

			assertThat(evaluation.status()).isEqualTo(GoalEvaluation.Status.NOT_EVALUABLE);
			assertThat(evaluation.targetMetric()).isNull();
		}
	}

	@Nested
	@DisplayName("실패 흐름")
	class Rejections {

		@Test
		@DisplayName("baselineRevenue 가 없으면 minimumGoalMargin 이 null 이고 status=NOT_EVALUABLE 이다 — 0 이 아니다")
		void noBaselineRevenueMeansNotEvaluable() {
			MonthlyGoals goals = MonthlyGoals.of(KEEP_RESERVE_30, null, null, Money.of(1_000_000L));
			assertThat(goals).isNull();

			MonthlyProjection projection = engine.runMonthly(input(Money.of(1_000_000L), null));
			GoalEvaluation evaluation = GoalEvaluation.evaluate(KEEP_RESERVE_30, goals, projection, projection.risk());

			assertThat(evaluation.status()).isEqualTo(GoalEvaluation.Status.NOT_EVALUABLE);
			assertThat(evaluation.minimumGoalMargin()).isNull();
			assertThat(evaluation.limitations()).isNotEmpty();
		}

		@Test
		@DisplayName("baselineRevenue 가 11칸이면 목표를 만들지 않는다")
		void elevenMonthsRejected() {
			List<Money> revenue = new ArrayList<>(Collections.nCopies(11, Money.of(1_000_000L)));
			assertThat(MonthlyGoals.of(KEEP_RESERVE_30, revenue, null, Money.of(1_000_000L))).isNull();
		}

		@Test
		@DisplayName("baselineRevenue 가 13칸이면 목표를 만들지 않는다")
		void thirteenMonthsRejected() {
			List<Money> revenue = new ArrayList<>(Collections.nCopies(13, Money.of(1_000_000L)));
			assertThat(MonthlyGoals.of(KEEP_RESERVE_30, revenue, null, Money.of(1_000_000L))).isNull();
		}

		@Test
		@DisplayName("reserveRatio 가 0.09·0.71 이면 OperatingPolicy 생성 자체가 거부된다")
		void ratioOutOfRangeRejected() {
			assertThatThrownBy(() -> new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE,
					new BigDecimal("0.09"), "BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V6_20260908"))
					.isInstanceOf(IllegalArgumentException.class);
			assertThatThrownBy(() -> new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE,
					new BigDecimal("0.71"), "BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V6_20260908"))
					.isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		@DisplayName("KEEP_RESERVE 인데 reserveRatio 가 null, MAX_REVENUE 인데 null 이 아니면 거부한다")
		void ratioNullnessMismatchRejected() {
			assertThatThrownBy(() -> new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE,
					null, "BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V6_20260908"))
					.isInstanceOf(IllegalArgumentException.class);
			assertThatThrownBy(() -> new OperatingPolicy(OperatingPolicy.ProfileType.MAX_REVENUE,
					new BigDecimal("0.30"), "BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V6_20260908"))
					.isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		@DisplayName("인용 minimumGoalMargin 이 monthly[] 재계산 값과 다르면 생성이 실패한다")
		void mismatchedCitedMarginRejected() {
			GoalEvaluation.MonthlyGoal row = new GoalEvaluation.MonthlyGoal(
					BASE_MONTH, Money.of(1_000_000L), null, Money.of(500_000L), Money.of(500_000L),
					Money.of(500_000L), Money.of(500_000L), Money.ZERO);

			assertThatThrownBy(() -> new GoalEvaluation(List.of(row), 0, Money.ZERO,
					Money.of(-999_999L), // 실제 재계산 값(0)과 다른 값을 인용
					null, null, null, GoalEvaluation.Status.MET, "MONTHLY", List.of(),
					OperatingPolicy.TARGET_METRIC_MONTH_END_CASH_BALANCE))
					.isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		@DisplayName("OperatingPolicy 가 null(BASELINE)이면 goalEvaluation 이 null 이다 — 빈 객체를 만들지 않는다")
		void nullPolicyMeansNullEvaluation() {
			MonthlyProjection projection = engine.runMonthly(input(Money.of(1_000_000L), null));
			GoalEvaluation evaluation = GoalEvaluation.evaluate(null, null, projection, projection.risk());
			assertThat(evaluation).isNull();
		}
	}

	@Nested
	@DisplayName("Edge Case")
	class EdgeCases {

		@Test
		@DisplayName("순현금흐름 음수 ≠ Cash Gap — 월말 잔액이 양수면 firstCashGapMonth 는 null 이다")
		void negativeNetCashFlowIsNotCashGap() {
			Money wish = Money.of(1_000_000L);
			MonthlyGoals goals = MonthlyGoals.of(MAX_REVENUE, null, null, wish);
			CashflowEntry outflow = new CashflowEntry(BASE.plusDays(1), Money.of(-2_000_000L),
					CashflowEntry.Origin.EXPECTED, "e1", "BANK_ACCOUNT", null);
			MonthlyProjectionInput in = new MonthlyProjectionInput(
					STORE_ID, TWIN_VERSION, BASE, BASE, Money.of(5_000_000L), Money.of(5_000_000L),
					Money.ZERO, Money.ZERO, Money.ZERO, goals.targetBalance(),
					BASE_MONTH.plusMonths(11).atEndOfMonth(), "HIGH", List.of(), List.of(outflow));

			MonthlyProjection projection = engine.runMonthly(in);
			assertThat(projection.months().get(0).endingBalance()).isEqualTo(Money.of(3_000_000L));
			assertThat(projection.risk().firstCashGapMonth()).isNull();
			assertThat(TwelveMonthSummary.of(projection).negativeNetCashFlowMonthCount()).isEqualTo(1);
		}

		@Test
		@DisplayName("목표 미달 ≠ Cash Gap — endingBalance>0 이고 <targetBalance 인 달은 TARGET_SHORTFALL 이며 firstCashGapMonth 는 null 이다")
		void targetShortfallIsNotCashGap() {
			Money wish = Money.of(2_000_000L);
			MonthlyGoals goals = MonthlyGoals.of(MAX_REVENUE, null, null, wish);
			MonthlyProjection projection = engine.runMonthly(input(Money.of(1_000_000L), goals.targetBalance()));

			GoalEvaluation evaluation = GoalEvaluation.evaluate(MAX_REVENUE, goals, projection, projection.risk());

			assertThat(projection.risk().firstCashGapMonth()).isNull();
			assertThat(evaluation.status()).isEqualTo(GoalEvaluation.Status.TARGET_SHORTFALL);
		}

		@Test
		@DisplayName("targetBalance 와 endingBalance 가 정확히 같은 달은 shortfall=0 이고 미달이 아니다")
		void exactMatchIsNotShortfall() {
			Money wish = Money.of(1_000_000L);
			MonthlyGoals goals = MonthlyGoals.of(MAX_REVENUE, null, null, wish);
			MonthlyProjection projection = engine.runMonthly(input(Money.of(1_000_000L), goals.targetBalance()));

			GoalEvaluation evaluation = GoalEvaluation.evaluate(MAX_REVENUE, goals, projection, projection.risk());

			assertThat(evaluation.monthly()).allMatch(m -> m.shortfall().equals(Money.ZERO));
			assertThat(evaluation.shortfallMonthCount()).isZero();
		}

		@Test
		@DisplayName("12개월 전부 목표 미달이면 shortfallMonthCount=12 이고 minimumGoalMargin 이 음수다")
		void allTwelveMonthsShortfall() {
			Money wish = Money.of(2_000_000L);
			MonthlyGoals goals = MonthlyGoals.of(MAX_REVENUE, null, null, wish);
			MonthlyProjection projection = engine.runMonthly(input(Money.of(500_000L), goals.targetBalance()));

			GoalEvaluation evaluation = GoalEvaluation.evaluate(MAX_REVENUE, goals, projection, projection.risk());

			assertThat(evaluation.shortfallMonthCount()).isEqualTo(12);
			assertThat(evaluation.minimumGoalMargin().isNegative()).isTrue();
		}
	}

	@Nested
	@DisplayName("검증 불가 — OQ-036")
	class Unproducible {

		@Test
		@DisplayName("totalRevenue·totalOperatingResult 는 항상 null 이다 — 0 으로 채우지 않는다")
		void unproducibleFieldsStayNull() {
			Money wish = Money.of(1_000_000L);
			MonthlyGoals goals = MonthlyGoals.of(MAX_REVENUE, null, null, wish);
			MonthlyProjection projection = engine.runMonthly(input(Money.of(1_000_000L), goals.targetBalance()));

			GoalEvaluation evaluation = GoalEvaluation.evaluate(MAX_REVENUE, goals, projection, projection.risk());

			assertThat(evaluation.totalRevenue()).isNull();
			assertThat(evaluation.totalOperatingResult()).isNull();
		}
	}

	@Nested
	@DisplayName("hardConstraintsSatisfied — BE-034, Cash Gap 하나만 Hard Constraint (OQ-042 2안)")
	class HardConstraint {

		@Test
		@DisplayName("Cash Gap 이 없으면(월말 잔액 전부 0원 이상) hardConstraintsSatisfied=true 이다 — 목표 미달과 무관하다")
		void trueWhenNoCashGapEvenIfTargetShortfall() {
			// wish(2,000,000) > opening(1,000,000) 이라 매달 목표 미달이지만 잔액 자체는 양수다.
			Money wish = Money.of(2_000_000L);
			MonthlyGoals goals = MonthlyGoals.of(MAX_REVENUE, null, null, wish);
			MonthlyProjection projection = engine.runMonthly(input(Money.of(1_000_000L), goals.targetBalance()));

			GoalEvaluation evaluation = GoalEvaluation.evaluate(MAX_REVENUE, goals, projection, projection.risk());

			assertThat(projection.risk().firstCashGapMonth()).isNull();
			assertThat(evaluation.status()).isEqualTo(GoalEvaluation.Status.TARGET_SHORTFALL);
			assertThat(evaluation.hardConstraintsSatisfied()).isTrue();
		}

		@Test
		@DisplayName("Cash Gap 이 있으면(월말 잔액 < 0원) hardConstraintsSatisfied=false 이다")
		void falseWhenCashGapPresent() {
			Money wish = Money.of(1_000_000L);
			MonthlyGoals goals = MonthlyGoals.of(MAX_REVENUE, null, null, wish);
			MonthlyProjection projection = engine.runMonthly(input(Money.of(-500_000L), goals.targetBalance()));

			GoalEvaluation evaluation = GoalEvaluation.evaluate(MAX_REVENUE, goals, projection, projection.risk());

			assertThat(projection.risk().firstCashGapMonth()).isNotNull();
			assertThat(evaluation.hardConstraintsSatisfied()).isFalse();
		}

		@Test
		@DisplayName("goals=null(NOT_EVALUABLE)이면 hardConstraintsSatisfied 도 null 이다 — false 로 가장하지 않는다")
		void nullWhenNotEvaluable() {
			MonthlyProjection projection = engine.runMonthly(input(Money.of(1_000_000L), null));

			GoalEvaluation evaluation = GoalEvaluation.evaluate(MAX_REVENUE, null, projection, projection.risk());

			assertThat(evaluation.status()).isEqualTo(GoalEvaluation.Status.NOT_EVALUABLE);
			assertThat(evaluation.hardConstraintsSatisfied()).isNull();
		}
	}
}
