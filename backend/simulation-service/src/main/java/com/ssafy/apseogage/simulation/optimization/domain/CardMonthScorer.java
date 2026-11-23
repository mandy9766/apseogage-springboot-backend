package com.ssafy.apseogage.simulation.optimization.domain;

import com.ssafy.apseogage.simulation.engine.domain.CashflowEntry;
import com.ssafy.apseogage.simulation.engine.domain.GoalEvaluation;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyGoals;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyProjection;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyProjectionInput;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import com.ssafy.apseogage.simulation.engine.domain.SimulationEngine;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * (카드 × 허용월) 단독 점수를 실제 {@link SimulationEngine}으로 계산한다
 * (BE-033 Spec §구현범위 2). 열거 순서({@link RankSumEnumerator})를 정하는 데만 쓰고, 후보를
 * 제거하는 데 쓰지 않는다.
 *
 * <p>이 카드 하나의 전개 결과({@link CardEffectExpander#expand})만 baseline Twin 입력에
 * 얹어 12개월을 다시 계산한다. 다른 카드들의 고정 효과는 이미 {@code baselineInput.entries()}에
 * 반영돼 있다고 가정한다 — 이 클래스가 그걸 만들지 않는다.
 *
 * <p><b>{@code MAX_REVENUE}의 계획 매출·운영손익 축은 계산하지 않는다.</b> 엔진이 {@code revenue}·
 * {@code operatingExpense}를 만들지 않아서다(OQ-036). 이 클래스는 두 유형 공통인 잔액 축
 * (목표 미달·미달 월 수·최저 현금 여유)만 낸다.
 */
public final class CardMonthScorer {

	private CardMonthScorer() {
	}

	/**
	 * @param baselineInput 다른 카드들의 고정 효과가 이미 반영된 12개월 입력. 이 카드의 효과는
	 *     아직 포함되지 않았다
	 * @param candidateEntries 이 카드를 이 후보월에 배치했을 때의 전개 결과
	 *     ({@link CardEffectExpander.Result#entries()})
	 * @param policy 운영 유형 정책
	 * @param baselineRevenue V6 {@code KEEP_RESERVE} 목표선의 분모. 없으면 {@code null} —
	 *     {@link MonthlyGoals#of}가 이미 그 경우 목표를 만들지 않는다(BR-007)
	 * @param baselineNetCashflow V7 {@code KEEP_RESERVE} 목표선의 분모(음수 가능). 없으면
	 *     {@code null}. 어느 카드가 "기준"에 포함되는지는 호출자가 정한다 — 탐색 랭킹은 잠금·
	 *     {@code USER_SELECTED} 카드까지 반영하고 자동 배치 대상은 뺀다(BE-047)
	 * @param storeReserveWish 사업장 희망 잔액(BR-046)
	 * @return 이 배치의 단독 점수. {@code evaluable=false}면 목표 평가가 불가능했다는 뜻이다
	 */
	public static CardMonthScore score(
			MonthlyProjectionInput baselineInput,
			List<CashflowEntry> candidateEntries,
			OperatingPolicy policy,
			List<Money> baselineRevenue,
			List<Money> baselineNetCashflow,
			Money storeReserveWish) {
		return score(baselineInput, candidateEntries, policy, baselineRevenue, baselineNetCashflow,
				storeReserveWish, null);
	}

	/**
	 * {@link #score}와 같고, {@code placementMonth}가 있으면 그 한 달의 유보 목표 대비 여유액
	 * ({@link CardMonthScore#placementMonthMargin()})을 함께 낸다 — 탐색공간 축소가 쓴다
	 * (FR-OPT-003 ①②). 비교 대상은 {@link GoalEvaluation}과 같다(V7·V8 순현금흐름, V6 월말 잔액).
	 *
	 * @param placementMonth 카드 배치 시작 월(반복 배치는 첫 회차). {@code null}이면 여유액을 내지 않는다
	 */
	public static CardMonthScore score(
			MonthlyProjectionInput baselineInput,
			List<CashflowEntry> candidateEntries,
			OperatingPolicy policy,
			List<Money> baselineRevenue,
			List<Money> baselineNetCashflow,
			Money storeReserveWish,
			YearMonth placementMonth) {
		Objects.requireNonNull(baselineInput, "baselineInput");
		Objects.requireNonNull(candidateEntries, "candidateEntries");
		Objects.requireNonNull(policy, "policy");
		Objects.requireNonNull(storeReserveWish, "storeReserveWish");

		List<CashflowEntry> merged = new ArrayList<>(baselineInput.entries());
		merged.addAll(candidateEntries);

		// MonthlyGoals 를 먼저 만들고 트라이얼 입력에 심는다 — 엔진의 MonthlyRisk(월별
		// minimumGoalMargin)는 input.monthlyGoals() 를 보고 계산한다. 여기서 채우지 않으면
		// projection.risk() 는 목표를 모른 채(null) 계산되고, 뒤이어 GoalEvaluation.evaluate 가
		// 같은 목표로 다시 계산한 값과 어긋나 GoalEvaluation 의 자체 정합성 검증
		// ("minimumGoalMargin 이 monthly[] 재계산 값과 다르다")이 예외를 던진다.
		MonthlyGoals goals = MonthlyGoals.of(policy, baselineRevenue, baselineNetCashflow, storeReserveWish);

		MonthlyProjectionInput trial = new MonthlyProjectionInput(
				baselineInput.storeId(),
				baselineInput.twinVersion(),
				baselineInput.baseDate(),
				baselineInput.balanceAsOf(),
				baselineInput.openingBalance(),
				baselineInput.monthStartBalance(),
				baselineInput.actualCashIn(),
				baselineInput.actualCashOut(),
				baselineInput.minimumReserve(),
				goals == null ? null : goals.targetBalance(),
				baselineInput.coverageThrough(),
				baselineInput.confidenceLevel(),
				baselineInput.limitations(),
				merged);

		MonthlyProjection projection = new SimulationEngine().runMonthly(trial);

		Money minimumCashBuffer = projection.months().stream()
				.map(MonthlyProjection.Month::endingBalance)
				.min(Money::compareTo)
				.orElseThrow();
		boolean hasCashGap = minimumCashBuffer.isNegative();

		GoalEvaluation evaluation = GoalEvaluation.evaluate(policy, goals, projection, projection.risk());

		if (evaluation.status() == GoalEvaluation.Status.NOT_EVALUABLE) {
			return CardMonthScore.notEvaluable(minimumCashBuffer, hasCashGap);
		}
		Money placementMonthMargin = null;
		if (placementMonth != null) {
			boolean netCashflowBasis = policy.isNetCashflowGoal();
			for (GoalEvaluation.MonthlyGoal row : evaluation.monthly()) {
				if (row.month().equals(placementMonth)) {
					Money basisValue = netCashflowBasis ? row.netCashflow() : row.endingBalance();
					placementMonthMargin = basisValue.minus(row.targetBalance());
					break;
				}
			}
		}
		return new CardMonthScore(
				evaluation.totalShortfall(), evaluation.shortfallMonthCount(), minimumCashBuffer, hasCashGap, true,
				placementMonthMargin);
	}
}
