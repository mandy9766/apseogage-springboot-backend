package com.ssafy.apseogage.simulation.optimization.domain;

import com.ssafy.apseogage.simulation.engine.domain.Money;
import java.util.Objects;

/**
 * (카드, 후보월) 조합 하나를 단독 배치했을 때의 점수(BE-033 Spec §구현범위 2).
 *
 * <p><b>Track A(전수 탐색)에서는</b> 이 점수로 후보를 <b>제거하지 않는다</b> — 다른 카드의 배치에
 * 따라 실제 잔액이 달라지므로(매출 증가 나비효과 등), 이 카드 하나만 놓고 잰 값으로 최종 판정을
 * 내리면 틀린다. 오직 {@link RankSumEnumerator}가 쓸 <b>열거 순서</b>를 정하는 데만 쓴다.
 *
 * <p><b>Track B(AI-003 축소)에서는 다르다</b> — 이 점수가 0~100으로 정규화되어 AI-003에 Safe
 * Context로 전달되고, AI-003 내부 LangGraph가 이 값을 축소 근거로 실제 제거에 쓴다(2026-09-14,
 * AI-003 Track B 설계 확정). 그래서 Track B의 결과 상태가 {@code OPTIMAL}이 아니라
 * {@code BEST_IN_REDUCED}다 — 이 점수 기준으로 걸러진 공간의 전수 탐색이지 원본 공간의 전수
 * 탐색이 아니기 때문이다. 정규화·전달 경계는 AI-003이 만든다. BE-033은 이 레코드를 그대로
 * 노출하기만 하면 된다.
 *
 * <p>월 해상도 계산({@code SimulationEngine#runMonthly})만 쓴다 — 일별 Cash Gap이 아니라
 * <b>월말 잔액 &lt; 0</b>을 이 카드 단독 배치의 위험 신호로 본다. CARD-06 자체가 "일별 자료가
 * 없는 구간은 MONTHLY"라고 명시한 것과 같은 해상도다.
 *
 * @param shortfallTotal 월별 목표 미달 합계. {@code evaluable=false}면 {@code null}
 * @param shortfallMonthCount 미달 발생 월 수. {@code evaluable=false}면 의미 없는 0
 * @param minimumCashBuffer 12개월 중 최저 월말 잔액(음수 가능) — {@code hasCashGap}과 무관하게 항상 계산된다
 * @param hasCashGap {@code minimumCashBuffer < 0}. Hard Constraint 판정의 근거(OQ-041)
 * @param evaluable {@code false}면 {@code baselineRevenue} 부재로 목표 평가 자체가 불가능했다는
 *     뜻이다(BR-007) — 0으로 가정하지 않는다
 * @param placementMonthMargin 배치 시작 월 <b>한 달의</b> 유보 목표 대비 여유액
 *     ({@code 비교대상 − targetBalance}, 남으면 +, 부족하면 −). 탐색공간 축소의 단독·쌍별 값이다
 *     (FR-OPT-003 ①②, Spec 2026-09-24-search-v2-reduction-and-top10-ranking §3). 배치 월을 모르는
 *     호출(후보 전체 평가)이거나 {@code evaluable=false}면 {@code null}
 */
public record CardMonthScore(
		Money shortfallTotal, int shortfallMonthCount, Money minimumCashBuffer, boolean hasCashGap,
		boolean evaluable, Money placementMonthMargin) {

	/** 배치 월 여유액 없이 만드는 기존 호출용 — 후보 전체 평가·전개 불가 월이 쓴다. */
	public CardMonthScore(
			Money shortfallTotal, int shortfallMonthCount, Money minimumCashBuffer, boolean hasCashGap,
			boolean evaluable) {
		this(shortfallTotal, shortfallMonthCount, minimumCashBuffer, hasCashGap, evaluable, null);
	}

	public CardMonthScore {
		Objects.requireNonNull(minimumCashBuffer, "minimumCashBuffer");
		if (evaluable) {
			Objects.requireNonNull(shortfallTotal, "evaluable=true 면 shortfallTotal 이 있어야 한다");
		}
	}

	static CardMonthScore notEvaluable(Money minimumCashBuffer, boolean hasCashGap) {
		return new CardMonthScore(null, 0, minimumCashBuffer, hasCashGap, false);
	}
}
