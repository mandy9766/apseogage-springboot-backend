package com.ssafy.apseogage.simulation.optimization.application;

import com.ssafy.apseogage.simulation.card.domain.CardEffectSnapshot;
import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyProjectionInput;
import com.ssafy.apseogage.simulation.optimization.domain.AutoPlacementSearch;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 완전탐색 처리량 측정 — "40초에 몇 개를 계산하나".
 *
 * <p>단언하지 않는다. 숫자를 재서 출력만 한다. 회귀 테스트가 아니라 측정 도구라
 * {@code @Disabled} 로 CI 에서 빼 둔다 — 한 번 돌리는 데 100초 넘게 걸린다.
 *
 * <p>돌리는 법:
 * {@code ./gradlew :simulation-service:test --tests "*SearchThroughputBenchmarkTest*" -i -Djunit.jupiter.conditions.deactivate=*}
 *
 * <p>측정 결과는 Spec {@code 2026-09-18-optimization-search-capacity} §3 에 기록했다.
 * 카드당 효과 개수를 바꿔 재측정할 때 이 파일을 쓴다(Spec §제외 범위 — 무게별 측정 후속).
 */
@Disabled("측정 도구 — 필요할 때만 수동 실행한다")
class SearchThroughputBenchmarkTest {

	private static final LocalDate BASE = LocalDate.of(2026, 9, 1);
	private static final YearMonth BASE_MONTH = YearMonth.of(2026, 9);
	private static final long BUDGET_SECONDS = 40;

	private static final YearMonth[] ALL12 = new YearMonth[12];

	static {
		for (int i = 0; i < 12; i++) {
			ALL12[i] = BASE_MONTH.plusMonths(i);
		}
	}

	private static MonthlyProjectionInput baselineInput() {
		return new MonthlyProjectionInput(
				77L, 42L, BASE, BASE, Money.of(18_007_900L), Money.of(18_007_900L), Money.ZERO, Money.ZERO,
				Money.of(3_000_000L), null, BASE_MONTH.plusMonths(11).atEndOfMonth(), "HIGH",
				List.of(), List.of());
	}

	private static CardEffectSnapshot expense(long amount) {
		return CardEffectSnapshot.builder().name("expense").inputMode("DIRECT").valueType("AMOUNT")
				.recurrence("NONE").displayOrder(0).effectSource("USER").userConfirmed(true)
				.effectRole("DIRECT").enabled(true).valueDirection("INCREASE").valueOperation("DELTA")
				.scopeType("STORE").changeCause("COST_CHANGE").effectType("ONE_TIME").unit("AMOUNT")
				.direction("OUT").amount(amount).periodAnchor("EACH_EXECUTION")
				.startOffsetMonth(0).durationMonths(1).build();
	}

	/** 나비효과 — 매출 비율. 실제 픽스처가 카드마다 2개 효과를 갖는 것을 반영한다. */
	private static CardEffectSnapshot revenueRate(String rate) {
		return CardEffectSnapshot.builder().name("butterfly").inputMode("DIRECT").valueType("RATE")
				.recurrence("NONE").displayOrder(1).effectSource("USER").userConfirmed(true)
				.effectRole("BUTTERFLY").enabled(true).valueDirection("INCREASE").valueOperation("DELTA")
				.scopeType("STORE").changeCause("SALES_VOLUME").effectType("SALES_RATE").unit("RATE")
				.direction("IN").rate(new BigDecimal(rate)).rateBasis("BASELINE_REVENUE")
				.periodAnchor("FIRST_EXECUTION").startOffsetMonth(0).durationMonths(1).build();
	}

	/** 3개월 매달 나가는 지출 — 전개할 때 달마다 현금흐름을 만든다. */
	private static CardEffectSnapshot recurring(long amount) {
		return CardEffectSnapshot.builder().name("recurring").inputMode("DIRECT").valueType("AMOUNT")
				.recurrence("MONTHLY").displayOrder(2).effectSource("USER").userConfirmed(true)
				.effectRole("DIRECT").enabled(true).valueDirection("INCREASE").valueOperation("DELTA")
				.scopeType("STORE").changeCause("COST_CHANGE").effectType("RECURRING").unit("AMOUNT")
				.direction("OUT").amount(amount).periodAnchor("EACH_EXECUTION")
				.startOffsetMonth(0).durationMonths(3).build();
	}

	/** 운영비 비율 — 분모를 달마다 찾아 곱한다. */
	private static CardEffectSnapshot costRate(String rate) {
		return CardEffectSnapshot.builder().name("costrate").inputMode("DIRECT").valueType("RATE")
				.recurrence("NONE").displayOrder(3).effectSource("USER").userConfirmed(true)
				.effectRole("DIRECT").enabled(true).valueDirection("DECREASE").valueOperation("DELTA")
				.scopeType("STORE").changeCause("COST_CHANGE").effectType("COST_RATE").unit("RATE")
				.direction("OUT").rate(new BigDecimal(rate)).rateBasis("BASELINE_OPERATING_EXPENSE")
				.periodAnchor("FIRST_EXECUTION").startOffsetMonth(0).durationMonths(2).build();
	}

	private static boolean heavyEffects;

	private static CardSnapshot auto(String id, long amount, String rate, YearMonth... allowed) {
		List<CardEffectSnapshot> effects = heavyEffects
				? List.of(expense(amount), revenueRate(rate), recurring(amount / 2), costRate("0.02"))
				: List.of(expense(amount), revenueRate(rate));
		return CardSnapshot.builder().cardId(id).kind("DECISION").actionType("EQUIPMENT").title(id)
				.source("USER_INPUT").locked(false).enabled(true).userConfirmed(true)
				.scheduleMode("AUTO_PLACED").creationMethod("DIRECT").runDurationMonths(1)
				.effects(effects)
				.executionMonths(List.of())
				.allowedMonths(List.of(allowed).stream()
						.map(m -> new CardSnapshot.AllowedMonth(m, null)).toList())
				.build();
	}

	private static CardSnapshot locked(String id, long amount, YearMonth month) {
		return CardSnapshot.builder().cardId(id).kind("DECISION").actionType("STAFF").title(id)
				.source("USER_INPUT").locked(true).enabled(true).userConfirmed(true)
				.scheduleMode("USER_SELECTED").creationMethod("DIRECT").runDurationMonths(1)
				.effects(List.of(expense(amount)))
				.executionMonths(List.of(
						new CardSnapshot.ExecutionMonth(month, "USER_SELECTED", true, null, null, 0, null)))
				.allowedMonths(List.of()).build();
	}

	private static OperatingPolicy keepReserve() {
		return new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE, new BigDecimal("0.20"),
				"BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V6_20260908");
	}

	/** 자동배치 카드 수와 카드당 허용월 수를 받아 픽스처를 만든다. 잠금 3장은 항상 붙인다. */
	private static List<CardSnapshot> fixture(int autoCards, int monthsPerCard) {
		List<CardSnapshot> cards = new ArrayList<>();
		for (int i = 0; i < autoCards; i++) {
			YearMonth[] allowed = new YearMonth[monthsPerCard];
			System.arraycopy(ALL12, 0, allowed, 0, monthsPerCard);
			cards.add(auto("auto_%02d".formatted(i), 500_000L + i * 100_000L, "0.0" + (i % 9 + 1), allowed));
		}
		cards.add(locked("lock_rent", 300_000L, BASE_MONTH));
		cards.add(locked("lock_tax", 150_000L, BASE_MONTH));
		cards.add(locked("lock_ins", 800_000L, BASE_MONTH.plusMonths(3)));
		return cards;
	}

	private static long combos(int autoCards, int monthsPerCard) {
		long n = 1;
		for (int i = 0; i < autoCards; i++) {
			try {
				n = Math.multiplyExact(n, monthsPerCard);
			} catch (ArithmeticException overflow) {
				return Long.MAX_VALUE;
			}
		}
		return n;
	}

	@Test
	@DisplayName("[벤치마크] 40초에 몇 개 — 효과 무게별")
	void measureThroughput() {
		int cards = 12;
		int months = 4;
		System.out.println();
		System.out.println("=== 40초 처리량 (자동배치 " + cards + "장 × 허용월 " + months + "개, 잠금 3장) ===");
		System.out.printf("%-30s %14s %8s %14s%n", "카드당 효과", "평가함", "완주", "초당 평가");
		for (boolean heavy : new boolean[] {false, true}) {
			heavyEffects = heavy;
			List<CardSnapshot> fixture = fixture(cards, months);
			Instant start = Instant.now();
			AutoPlacementSearch.Result r = OptimizationJobExecutor.run(
					fixture, baselineInput(), keepReserve(),
					Collections.nCopies(12, Money.of(30_000_000L)),
					heavy ? operatingExpense() : Map.of(),
					start.plusSeconds(40), Clock.systemUTC());
			double secs = (Instant.now().toEpochMilli() - start.toEpochMilli()) / 1000.0;
			System.out.printf("%-30s %,14d %8s %,14.0f%n",
					heavy ? "4개 (일회성+매출%+3개월반복+운영비%)" : "2개 (일회성+매출%)",
					r.evaluatedCandidates(), r.searchComplete() ? "완주" : "중단",
					secs > 0 ? r.evaluatedCandidates() / secs : 0);
		}
		heavyEffects = false;
		System.out.println();
	}

	private static Map<YearMonth, Money> operatingExpense() {
		Map<YearMonth, Money> map = new java.util.LinkedHashMap<>();
		for (int i = 0; i < 12; i++) {
			map.put(BASE_MONTH.plusMonths(i), Money.of(13_000_000L));
		}
		return map;
	}
}
