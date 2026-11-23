package com.ssafy.apseogage.simulation.engine.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * 카드별 원인 기여도 — leave-one-out (BE-025, Spec 2026-09-11-baseline-plan-comparison
 * §핵심 설계 3, FR-SIM-012).
 *
 * <p>{@code impact(card_i) = totalDelta - Σ(planWithout_i.netCashFlow - baseline.netCashFlow)}다.
 * 카드가 서로 영향을 주면 {@code Σ impact ≠ totalDelta}이고 그 잔차가 {@link #residual()}다.
 * <b>잔차는 어느 카드에도 나눠 붙이지 않는다</b> — 그것이 FR-SIM-012 가 금지한 중복 귀속이다.
 *
 * <p>{@code share}의 분모에 {@code |residual|}을 포함한다 — 그래야 카드가 상호작용할 때
 * {@code Σ share < 1.0}이 되어 "합이 1.0이 아닐 수 있다"는 계약이 실제로 성립한다.
 *
 * <p>가정에서 온 원인({@code cardId = null})은 이 범위에서 만들지 않는다(§핵심 설계 4) —
 * leave-one-out은 카드에만 적용되고, 가정 원인의 영향은 이미 baseline 안에 있어 이 차이에
 * 나타나지 않는다.
 *
 * <p>순회는 {@code cardPublicId} 오름차순으로 고정한다(NFR-001) — {@code HashMap}/{@code HashSet}
 * 순회를 계산 경로에 두지 않는다.
 */
public record CauseAttribution(Money totalDelta, Money residual, List<CardAttribution> cards, boolean limitExceeded) {

	/**
	 * {@code share} 소수 자릿수와 반올림 방식 — Spec 에 수치가 없어 이번 구현이 정한 값이다.
	 * 4자리는 비율을 퍼센트 둘째 자리(0.01%)까지 구분하기에 충분하고, {@code HALF_UP}은
	 * 이 엔진의 다른 반올림 지점({@link MonthlyGoals}, {@link TwelveMonthSummary})과 방식을 맞춘다.
	 */
	private static final int SHARE_SCALE = 4;

	public CauseAttribution {
		Objects.requireNonNull(totalDelta, "totalDelta");
		Objects.requireNonNull(residual, "residual");
		Objects.requireNonNull(cards, "cards");
		cards = List.copyOf(cards);
	}

	/** leave-one-out 입력 — 카드 하나가 만든 시나리오 현금흐름 묶음. */
	public record CardGroup(String cardPublicId, String label, List<CashflowEntry> entries) {

		public CardGroup {
			Objects.requireNonNull(cardPublicId, "cardPublicId");
			Objects.requireNonNull(label, "label");
			Objects.requireNonNull(entries, "entries");
			entries = List.copyOf(entries);
		}
	}

	/** 카드 한 장의 기여도. {@code AI-06} {@code why[]}와 같은 4키(cardId 자리는 cardPublicId)다. */
	public record CardAttribution(String cardPublicId, String label, Money impactAmount, BigDecimal share) {

		public CardAttribution {
			Objects.requireNonNull(cardPublicId, "cardPublicId");
			Objects.requireNonNull(label, "label");
			Objects.requireNonNull(impactAmount, "impactAmount");
			Objects.requireNonNull(share, "share");
		}
	}

	/**
	 * @param engine leave-one-out 재계산에 쓰는 순수 엔진 인스턴스
	 * @param planInput SCENARIO(계획) {@code runMonthly} 입력. {@code entries}에는 Twin 흐름과
	 *     모든 {@code cardGroups}의 흐름이 이미 합쳐져 있다
	 * @param baseline BASELINE(기본 예상) 결과
	 * @param comparisonDelta {@code ComparisonDelta.of(baseline, plan)}의 결과. {@code totalDelta}를
	 *     다시 계산하지 않고 그대로 쓴다(중복 계산 방지)
	 * @param cardGroups 카드별 시나리오 흐름 묶음. 비어 있으면 빈 결과를 돌려준다(§예외상황 1)
	 * @param maxCards leave-one-out 상한(§예외상황 5). {@code cardGroups.size()}가 넘으면 계산을
	 *     건너뛰고 {@code limitExceeded=true}만 세운다 — 부분 목록을 만들지 않는다
	 * @throws IllegalArgumentException 금액 overflow(§예외상황 4) — 호출자가 {@code INVALID_JOB_INPUT}으로 옮긴다
	 */
	public static CauseAttribution compute(SimulationEngine engine, MonthlyProjectionInput planInput,
			MonthlyProjection baseline, ComparisonDelta comparisonDelta, List<CardGroup> cardGroups, int maxCards) {
		Objects.requireNonNull(engine, "engine");
		Objects.requireNonNull(planInput, "planInput");
		Objects.requireNonNull(baseline, "baseline");
		Objects.requireNonNull(comparisonDelta, "comparisonDelta");
		Objects.requireNonNull(cardGroups, "cardGroups");

		Money totalDelta = comparisonDelta.annualNetCashFlowDelta();

		if (cardGroups.isEmpty()) {
			return new CauseAttribution(totalDelta, Money.ZERO, List.of(), false);
		}
		if (cardGroups.size() > maxCards) {
			return new CauseAttribution(totalDelta, Money.ZERO, List.of(), true);
		}

		List<CardGroup> ordered = new ArrayList<>(cardGroups);
		ordered.sort(Comparator.comparing(CardGroup::cardPublicId));

		try {
			// 카드 흐름이 planInput 에 실제로 없으면 아래 List.remove(Object) 가 조용히 no-op
			// 이 된다 — 제거 전에 원본 entries 에 존재하는지 먼저 확인해 그 상태를 즉시 잡는다.
			// (같은 이벤트가 두 카드 그룹에 함께 실릴 수 있어 — §핵심 설계 2 상호작용 — 그룹별
			// 제거 개수가 아니라 "원본에 있었는가"만 검증한다. 상호작용 카드는 공유 이벤트를
			// 자기 그룹에도 넣어 두므로 그룹별 개수로는 정상 케이스도 걸린다.)
			List<CashflowEntry> originalEntries = planInput.entries();
			for (CardGroup group : ordered) {
				for (CashflowEntry entry : group.entries()) {
					if (!originalEntries.contains(entry)) {
						// 금액·label(사용자가 입력한 효과 이름)을 메시지에 싣지 않는다 — 이 예외는
						// ENGINE_EXECUTION_FAILED 의 cause 가 되어 스택트레이스째 로그에 남는다
						// (NFR-032, CLAUDE.md §9). 진단에 필요한 것은 어느 카드의 몇 번째 흐름인지다.
						throw new IllegalStateException("카드 '" + group.cardPublicId()
								+ "' 의 시나리오 흐름이 planInput 에 없다 — leave-one-out 역산이 어긋난다: "
								+ "date=" + entry.date() + " origin=" + entry.origin());
					}
				}
			}
			List<CashflowEntry> allCardEntries = new ArrayList<>();
			for (CardGroup group : ordered) {
				allCardEntries.addAll(group.entries());
			}
			List<CashflowEntry> twinOnlyEntries = new ArrayList<>(originalEntries);
			for (CashflowEntry entry : allCardEntries) {
				twinOnlyEntries.remove(entry);
			}

			List<Money> impacts = new ArrayList<>(ordered.size());
			for (int i = 0; i < ordered.size(); i++) {
				List<CashflowEntry> withoutCardEntries = new ArrayList<>(twinOnlyEntries);
				for (int j = 0; j < ordered.size(); j++) {
					if (j != i) {
						withoutCardEntries.addAll(ordered.get(j).entries());
					}
				}
				MonthlyProjectionInput withoutCardInput = withEntries(planInput, withoutCardEntries);
				MonthlyProjection planWithoutCard = engine.runMonthly(withoutCardInput);
				Money deltaWithoutCard = ComparisonDelta.of(baseline, planWithoutCard).annualNetCashFlowDelta();
				impacts.add(totalDelta.minus(deltaWithoutCard));
			}

			Money impactSum = Money.ZERO;
			for (Money impact : impacts) {
				impactSum = impactSum.plus(impact);
			}
			Money residual = totalDelta.minus(impactSum);

			long denom = 0L;
			for (Money impact : impacts) {
				denom = Math.addExact(denom, impact.abs().won());
			}
			denom = Math.addExact(denom, residual.abs().won());

			List<CardAttribution> attributions = new ArrayList<>(ordered.size());
			for (int i = 0; i < ordered.size(); i++) {
				CardGroup group = ordered.get(i);
				Money impact = impacts.get(i);
				BigDecimal share = denom == 0L
						? BigDecimal.ZERO
						: BigDecimal.valueOf(impact.abs().won())
								.divide(BigDecimal.valueOf(denom), SHARE_SCALE, RoundingMode.HALF_UP);
				attributions.add(new CardAttribution(group.cardPublicId(), group.label(), impact, share));
			}
			return new CauseAttribution(totalDelta, residual, attributions, false);
		} catch (ArithmeticException overflow) {
			throw new IllegalArgumentException("기여도 계산이 overflow 됐다: " + overflow.getMessage(), overflow);
		}
	}

	private static MonthlyProjectionInput withEntries(MonthlyProjectionInput base, List<CashflowEntry> entries) {
		return new MonthlyProjectionInput(base.storeId(), base.twinVersion(), base.baseDate(), base.balanceAsOf(),
				base.openingBalance(), base.monthStartBalance(), base.actualCashIn(), base.actualCashOut(),
				base.minimumReserve(), base.monthlyGoals(), base.coverageThrough(), base.confidenceLevel(),
				base.limitations(), entries);
	}
}
