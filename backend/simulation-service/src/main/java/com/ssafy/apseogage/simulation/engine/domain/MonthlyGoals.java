package com.ssafy.apseogage.simulation.engine.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 월별 유보 목표 12칸 (BE-024, Spec 2026-09-11-dashboard-goal-metrics, BR-046;
 * BE-047, Spec 2026-09-21-keep-reserve-net-cashflow-goal).
 *
 * <p><b>V6</b>({@code policy.policyVersion()=V6_20260908}):
 * {@code targetBalance[i] = max(storeReserveWish, baselineRevenue[i] × reserveRatio)}이고
 * {@code MAX_REVENUE}는 비율 항이 0이라 {@code targetBalance[i] = storeReserveWish}다.
 *
 * <p><b>V7</b>({@code policy.isNetCashflowGoal()=true}):
 * {@code baselineNetCashflow[i] ≥ 0} 이면 {@code targetBalance[i] = baselineNetCashflow[i] ×
 * reserveRatio}("번 것의 30%는 남겨라")이고, <b>{@code baselineNetCashflow[i] < 0} 이면 비율을
 * 곱하지 않고 {@code targetBalance[i] = baselineNetCashflow[i]} 그대로다</b>("적자를 더
 * 키우지 마라"). 음수에 비율을 곱하면 목표선이 0 쪽이 아니라 <b>더 아래로</b> 내려가
 * "적자를 더 내도 된다"는 뜻이 되어 부호가 뒤집힌다(2026-09-21 실측·결정). {@code MAX_REVENUE}는
 * 비율 항이 없어 {@code targetBalance[i] = 0}이다 — {@code storeReserveWish}(잔액)를 흐름 목표에
 * 섞지 않는다(단위가 다르다).
 *
 * <p><b>V8</b>(Spec 2026-09-24-search-v2-reduction-and-top10-ranking §2): {@code MAX_REVENUE}도 비율을
 * 받으므로 {@code KEEP_RESERVE}와 <b>같은 V7 식</b>으로 목표를 만든다. 최고 매출형 순위에는 쓰지 않고
 * 지키기형 순위·탐색공간 축소가 쓴다. 비율이 없는 V6·V7의 {@code MAX_REVENUE}만 아래 옛 규칙을 탄다.
 *
 * <p>{@code baselineRevenue}가 없거나(전체 {@code null}) 12칸이 아니면(V6) 또는
 * {@code baselineNetCashflow}가 없거나 12칸이 아니면(V7) {@code KEEP_RESERVE} 목표를 만들지
 * 않는다({@link #of}가 {@code null}을 반환한다) — 0원·추정으로 채우지 않는다(OQ-031·OQ-036,
 * Spec §핵심 설계 3). {@code MAX_REVENUE}는 두 값의 유무와 무관하게 항상 목표를 만든다 — 비율
 * 항 자체가 0이라 어느 쪽도 참조하지 않기 때문이다.
 *
 * <p>비율 곱은 {@code BigDecimal(revenue).multiply(ratio)}로 한 번에 계산해 원 단위로
 * {@code HALF_UP} 반올림한 뒤 {@link Money}로 되돌린다 — 중간값을 {@code double}로 두지 않는다
 * (Spec §핵심 설계 6).
 *
 * @param policy 이 목표를 만든 운영 유형 정책
 * @param baselineRevenue 월별 기본 예상 매출 12칸(V6 분모). 없으면 {@code null}. V7에서는
 *     목표 계산에 쓰지 않고 표시용으로만 들고 다닌다
 * @param baselineNetCashflow 월별 기준 순현금흐름 12칸(V7 분모, 음수 가능). 없으면 {@code null}.
 *     V6에서는 계산에 쓰지 않는다
 * @param storeReserveWish 사업장 최소 유지 희망 잔액. V7 유보 목표에는 섞지 않는다
 * @param targetBalance 월별 유보 목표 12칸
 */
public record MonthlyGoals(
		OperatingPolicy policy,
		List<Money> baselineRevenue,
		List<Money> baselineNetCashflow,
		Money storeReserveWish,
		List<Money> targetBalance) {

	public MonthlyGoals {
		Objects.requireNonNull(policy, "policy");
		Objects.requireNonNull(storeReserveWish, "storeReserveWish");
		Objects.requireNonNull(targetBalance, "targetBalance");
		if (targetBalance.size() != 12) {
			throw new IllegalArgumentException("targetBalance 는 정확히 12칸이어야 한다: " + targetBalance.size());
		}
		targetBalance = List.copyOf(targetBalance);
		if (baselineRevenue != null) {
			if (baselineRevenue.size() != 12) {
				throw new IllegalArgumentException(
						"baselineRevenue 는 정확히 12칸이어야 한다: " + baselineRevenue.size());
			}
			baselineRevenue = List.copyOf(baselineRevenue);
		}
		if (baselineNetCashflow != null) {
			if (baselineNetCashflow.size() != 12) {
				throw new IllegalArgumentException(
						"baselineNetCashflow 는 정확히 12칸이어야 한다: " + baselineNetCashflow.size());
			}
			baselineNetCashflow = List.copyOf(baselineNetCashflow);
		}
	}

	/**
	 * BR-046(V6)·BE-047(V7)에 따라 월별 유보 목표 12칸을 만든다.
	 *
	 * @param baselineNetCashflow V7({@code policy.isNetCashflowGoal()}) 전용 분모. V6이면 값이
	 *     있어도 계산에 쓰지 않는다 — 표시용으로만 {@link MonthlyGoals#baselineNetCashflow()}에
	 *     담긴다
	 * @return 비율로 목표를 만드는 정책({@code KEEP_RESERVE}, V8 {@code MAX_REVENUE})인데 필요한 분모(V6은
	 *     {@code baselineRevenue}, V7·V8은 {@code baselineNetCashflow})가 없거나 12칸이 아니면
	 *     {@code null}. 그 외에는 목표 12칸을 담은 {@link MonthlyGoals}
	 */
	public static MonthlyGoals of(
			OperatingPolicy policy, List<Money> baselineRevenue, List<Money> baselineNetCashflow,
			Money storeReserveWish) {
		Objects.requireNonNull(policy, "policy");
		Objects.requireNonNull(storeReserveWish, "storeReserveWish");

		boolean netCashflowBasis = policy.isNetCashflowGoal();

		// 비율이 없는 MAX_REVENUE(V6·V7)만 옛 규칙이다 — V8 MAX_REVENUE 는 비율이 있어 아래 식을 그대로 탄다.
		if (policy.profileType() == OperatingPolicy.ProfileType.MAX_REVENUE && policy.reserveRatio() == null) {
			// V7 — storeReserveWish(잔액)를 흐름 목표에 섞지 않는다. 비율 항이 없으니 목표는 0이다.
			// V6 — storeReserveWish 는 MonthlyProjectionInput 의 canonical 생성자가 이미 음수를
			// 거부해 이 지점에는 음수가 도달하지 않는다 — 클램프는 도달 불가 방어 코드였다(CLAUDE.md §8).
			Money target = netCashflowBasis ? Money.ZERO : storeReserveWish;
			List<Money> targets = new ArrayList<>(java.util.Collections.nCopies(12, target));
			return new MonthlyGoals(policy, baselineRevenue, baselineNetCashflow, storeReserveWish, targets);
		}

		// KEEP_RESERVE (V6·V7·V8) 와 V8 MAX_REVENUE
		BigDecimal ratio = policy.reserveRatio();
		if (netCashflowBasis) {
			// V7 — baselineNetCashflow 는 필수 입력이다. 없으면 추정하지 않고 null 을 반환한다.
			if (baselineNetCashflow == null || baselineNetCashflow.size() != 12) {
				return null;
			}
			List<Money> targets = new ArrayList<>(12);
			for (int i = 0; i < 12; i++) {
				Money net = Objects.requireNonNull(
						baselineNetCashflow.get(i), "baselineNetCashflow[" + i + "]");
				// 음수 달은 비율을 곱하지 않는다 — 곱하면 목표선이 더 아래로 내려가
				// "적자를 더 내도 된다"는 뜻이 되어 부호가 뒤집힌다.
				targets.add(net.isNegative() ? net : scale(net, ratio));
			}
			return new MonthlyGoals(policy, baselineRevenue, baselineNetCashflow, storeReserveWish, targets);
		}

		// V6 — baselineRevenue 는 필수 입력이다. 없으면 추정하지 않고 null 을 반환한다.
		if (baselineRevenue == null || baselineRevenue.size() != 12) {
			return null;
		}
		List<Money> targets = new ArrayList<>(12);
		for (int i = 0; i < 12; i++) {
			Money revenue = Objects.requireNonNull(baselineRevenue.get(i), "baselineRevenue[" + i + "]");
			Money revenueTargetMoney = scale(revenue, ratio);
			Money target = storeReserveWish.isLessThan(revenueTargetMoney) ? revenueTargetMoney : storeReserveWish;
			targets.add(target);
		}
		return new MonthlyGoals(policy, baselineRevenue, baselineNetCashflow, storeReserveWish, targets);
	}

	/** {@code amount × ratio}를 원 단위로 {@code HALF_UP} 반올림한다. 중간값을 double 로 두지 않는다. */
	private static Money scale(Money amount, BigDecimal ratio) {
		BigDecimal scaled = BigDecimal.valueOf(amount.won()).multiply(ratio).setScale(0, RoundingMode.HALF_UP);
		return Money.of(scaled.longValueExact());
	}
}
