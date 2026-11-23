package com.ssafy.apseogage.simulation.optimization.domain;

import com.ssafy.apseogage.simulation.card.domain.CardEffectSnapshot;
import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import com.ssafy.apseogage.simulation.engine.domain.CashflowEntry;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyProjectionInput;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 후보 하나 — <b>여러 카드를 동시에</b> 배치한 조합 — 을 실제로 평가한다
 * (BE-033 Spec §구현범위 4). {@link CardMonthScorer}가 카드 하나만 단독으로 놓고 잰 것과 달리,
 * 이 클래스는 {@link RankSumEnumerator}가 만든 조합 전체(잠금·직접 선택 카드 포함)를 합쳐
 * 실제 12개월 결과를 만든다 — 최종 순위·Hard Constraint 판정은 이 결과로만 한다.
 *
 * <p>카드마다 {@link CardEffectExpander#expand}로 전개한 뒤 전부 합쳐 {@link CardMonthScorer#score}에
 * 넘긴다 — 점수 계산 자체를 새로 만들지 않고 재사용한다.
 */
public final class CandidateEvaluator {

	private CandidateEvaluator() {
	}

	/**
	 * @param cardId 카드 식별자
	 * @param title 카드 표시명. INFEASIBLE일 때 {@code conflicts}를 사람이 읽을 문장으로 만들려면
	 *     필요하다(BE-034 §구현범위 5) — 이 후보 평가 자체는 쓰지 않는다. 호출자가 모르면(예:
	 *     {@link AutoPlacementSearch}가 후보마다 배정하는 {@code AUTO_PLACED} 카드) {@code null}
	 * @param effects 이 카드의 효과 목록
	 * @param executionMonths 이 후보에서 이 카드가 실제로 실행되는 회차 시작 월(들). 잠금·
	 *     {@code USER_SELECTED} 카드는 저장된 값 그대로, {@code AUTO_PLACED} 카드는 이 후보가
	 *     배정한 첫 월을 기준으로 원본 회차 간격을 보존한 전체 월이다
	 */
	public record ResolvedCard(
			String cardId, String title, List<CardEffectSnapshot> effects, List<YearMonth> executionMonths) {

		public ResolvedCard {
			Objects.requireNonNull(cardId, "cardId");
			effects = List.copyOf(effects);
			executionMonths = List.copyOf(executionMonths);
		}

		/**
		 * 저장된 카드 중 <b>계산에 넣을 것만</b> 골라 저장된 실행 월 그대로 변환한다 —
		 * 탐색이 월을 배정하지 않는 경로(SIM-01 최종 실행 · CARD-08 편집기 미리보기)가 쓴다.
		 *
		 * <p>판정은 {@link CardSnapshot#executableInCalculation()} 한 곳에 있다. 두 경로가 각자
		 * 필터를 적어 두면 갈린다 — 실제로 갈라져 편집기와 실행 결과의 숫자가 달랐다
		 * (BE-025-1 REVIEW HIGH-1). 기준이 바뀌면 {@code CardSnapshot} 만 고치면 된다.
		 *
		 * <p>탐색으로 월을 배정하는 최적화 경로(CARD-06)는 이 메서드를 쓰지 않는다 —
		 * 그쪽은 이긴 후보의 배정 월을 써야 한다.
		 */
		public static List<ResolvedCard> executableFrom(List<CardSnapshot> storedCards) {
			List<ResolvedCard> resolved = new ArrayList<>();
			for (CardSnapshot card : storedCards) {
				if (card.executableInCalculation()) {
					resolved.add(new ResolvedCard(card.cardId(), card.title(), card.effects(),
							card.distinctExecutionMonths()));
				}
			}
			return List.copyOf(resolved);
		}
	}

	/**
	 * @param expansionResolved {@code false}면 카드 효과 중 하나 이상을 전개하지 못했다는 뜻이다
	 *     (분모 부재·겹침·기간 초과 등). 이때 나머지 필드는 의미가 없다 — 이 후보는 평가 자체가
	 *     불가능하므로 순위에 넣지 않는다(0원 대체 금지, BR-007)
	 * @param hardConstraintSatisfied Cash Gap(월말 잔액 &lt; 0원) 미발생 여부(OQ-041/042). {@code false}면
	 *     이 후보는 Hard Constraint 위반으로 제거된다(FR-OPT-005)
	 * @param goalEvaluable {@code baselineRevenue} 부재로 {@code KEEP_RESERVE} 목표 평가가
	 *     불가능하면 {@code false}
	 * @param shortfallTotal 월별 목표 미달 합계. {@code goalEvaluable=false}면 {@code null}
	 * @param shortfallMonthCount 미달 발생 월 수
	 * @param minimumCashBuffer 12개월 중 최저 월말 잔액. {@code expansionResolved=true}면 항상 있다
	 * @param revenueResolved {@code baselineRevenue}·{@code baselineOperatingExpense} 부재로
	 *     {@code MAX_REVENUE} 순위 계산이 불가능하면 {@code false}(OQ-036)
	 * @param plannedRevenueTotal 12개월 계획 매출 합계. {@code revenueResolved=false}면 {@code null}
	 * @param plannedOperatingResult 12개월 계획 운영손익 합계(단순화 — 매출 - 운영비).
	 *     {@code revenueResolved=false}면 {@code null}
	 */
	public record CandidateResult(
			boolean expansionResolved,
			boolean hardConstraintSatisfied,
			boolean goalEvaluable,
			Money shortfallTotal,
			int shortfallMonthCount,
			Money minimumCashBuffer,
			boolean revenueResolved,
			Money plannedRevenueTotal,
			Money plannedOperatingResult) {

		static CandidateResult expansionFailed() {
			return new CandidateResult(false, false, false, null, 0, null, false, null, null);
		}
	}

	/**
	 * @param cards 이 후보에 참여하는 모든 카드(잠금·직접 선택·자동 배치 전부) — {@code executionMonths}는
	 *     이미 이 후보 기준으로 확정돼 있어야 한다
	 * @param baselineInput 카드 효과가 전혀 없는 순수 Twin 12개월 입력
	 * @param latestCoveredMonth 평가 기간의 마지막 달(기준월+11)
	 * @param policy 운영 유형 정책
	 * @param baselineRevenue {@code SALES_RATE} 효과·V6 {@code KEEP_RESERVE} 목표선의 분모.
	 *     없으면 {@code null}
	 * @param baselineNetCashflow V7 {@code KEEP_RESERVE} 목표선의 분모(음수 가능). 없으면
	 *     {@code null}
	 * @param baselineOperatingExpense {@code COST_RATE} 효과의 분모. 없으면 {@code null}
	 * @param storeReserveWish 사업장 희망 잔액
	 */
	public static CandidateResult evaluate(
			List<ResolvedCard> cards,
			MonthlyProjectionInput baselineInput,
			YearMonth latestCoveredMonth,
			OperatingPolicy policy,
			List<Money> baselineRevenue,
			List<Money> baselineNetCashflow,
			Map<YearMonth, Money> baselineOperatingExpense,
			Money storeReserveWish) {
		Objects.requireNonNull(cards, "cards");

		Map<YearMonth, Money> baselineRevenueByMonth = toMonthMap(baselineInput.baseMonth(), baselineRevenue);

		List<CashflowEntry> allEntries = new ArrayList<>();
		for (ResolvedCard card : cards) {
			CardEffectExpander.Result expansion = CardEffectExpander.expand(
					card.effects(), card.executionMonths(), latestCoveredMonth, baselineRevenueByMonth,
					baselineOperatingExpense);
			if (!expansion.fullyResolved()) {
				return CandidateResult.expansionFailed();
			}
			allEntries.addAll(expansion.entries());
		}

		CardMonthScore score = CardMonthScorer.score(
				baselineInput, allEntries, policy, baselineRevenue, baselineNetCashflow, storeReserveWish);

		PlannedRevenueCalculator.Result revenue = PlannedRevenueCalculator.compute(
				cards, baselineInput.baseMonth(), baselineRevenueByMonth, baselineOperatingExpense);

		return new CandidateResult(
				true, !score.hasCashGap(), score.evaluable(), score.shortfallTotal(), score.shortfallMonthCount(),
				score.minimumCashBuffer(),
				revenue.resolved(), revenue.resolved() ? revenue.totalRevenue() : null,
				revenue.resolved() ? revenue.totalOperatingResult() : null);
	}

	/** {@code baselineRevenue}(12칸, {@code baseMonth}부터)를 {@link CardEffectExpander}가 쓰는 월별 맵으로 바꾼다. */
	public static Map<YearMonth, Money> toMonthMap(YearMonth baseMonth, List<Money> baselineRevenue) {
		if (baselineRevenue == null) {
			return null;
		}
		Map<YearMonth, Money> map = new HashMap<>();
		for (int i = 0; i < baselineRevenue.size(); i++) {
			map.put(baseMonth.plusMonths(i), baselineRevenue.get(i));
		}
		return map;
	}
}
