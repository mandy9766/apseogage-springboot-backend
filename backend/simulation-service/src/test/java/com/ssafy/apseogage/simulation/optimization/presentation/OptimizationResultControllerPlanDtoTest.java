package com.ssafy.apseogage.simulation.optimization.presentation;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import com.ssafy.apseogage.simulation.optimization.infrastructure.JdbcOptimizationRunRepository;
import com.ssafy.apseogage.simulation.optimization.infrastructure.JdbcOptimizationRunRepository.PersistedCandidate;
import com.ssafy.apseogage.simulation.optimization.presentation.OptimizationResultController.PlanDto;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link PlanDto#of} — OPT-02 {@code plans[]} 조립, 특히 {@code duplicateAcrossProfiles}
 * 판정(리뷰 H-1 회귀 테스트). 같은 배치가 다른 순위로 두 관점에 각각 나타나는 것은 정상이므로
 * 반드시 두 관점의 {@code rank=1} 행끼리만 비교해야 한다.
 *
 * <p>2026-09-24(FR-OPT-008) — {@code plans[]}가 1등만이 아니라 관점별 {@code rank ≤ 10} 전부가 됐다.
 * 두 1등이 같아도 둘 다 남는다. 예전 "1개로 합친다" 기대는 이 규칙으로 바꿨다.
 */
class OptimizationResultControllerPlanDtoTest {

	/** 2026-09-24 이후 탐색의 행 — 모든 행에 결과가 있다. */
	private static PersistedCandidate row(
			String candidateId, int rank, boolean selected, String perspective, boolean isDuplicate,
			Map<String, String> modifiedConditions) {
		return row(candidateId, rank, selected, perspective, isDuplicate, modifiedConditions, true);
	}

	private static PersistedCandidate row(
			String candidateId, int rank, boolean selected, String perspective, boolean isDuplicate,
			Map<String, String> modifiedConditions, boolean hasResult) {
		return new PersistedCandidate(
				candidateId, rank, selected, perspective, isDuplicate, "reason", modifiedConditions,
				hasResult ? "res_" + candidateId : null,
				hasResult ? 1_000_000L : null, hasResult ? 500_000L : null, hasResult ? 1_000_000L : null, null,
				// AI-005 — 설명이 없는 것이 이 테스트의 기본값이다. duplicateAcrossProfiles 판정은
				// 설명 유무와 무관하다.
				null, List.of());
	}

	@Test
	@DisplayName("두 관점 1등이 다른 배치면 duplicateAcrossProfiles=false — 다른 순위에 같은 배치가 있어도 오판정하지 않는다")
	void notDuplicateWhenTopsDifferEvenIfSameBatchAppearsAtLowerRank() {
		Map<String, String> keepTop = Map.of("card_a", "2026-10");
		Map<String, String> revenueTop = Map.of("card_a", "2026-11");
		List<PersistedCandidate> candidates = List.of(
				row("kr_1", 1, true, "KEEP_RESERVE", false, keepTop),
				row("mr_1", 1, true, "MAX_REVENUE", false, revenueTop),
				row("kr_2", 2, false, "KEEP_RESERVE", false, revenueTop), // KEEP_RESERVE 2등이 MAX_REVENUE 1등과 같은 배치
				row("mr_2", 2, false, "MAX_REVENUE", false, keepTop)); // MAX_REVENUE 2등이 KEEP_RESERVE 1등과 같은 배치

		List<PlanDto> plans = PlanDto.of(candidates, Map.of());

		assertThat(plans).extracting(PlanDto::planId)
				.as("KEEP_RESERVE 전체 → MAX_REVENUE 전체, 관점 안 rank 오름차순")
				.containsExactly("kr_1", "kr_2", "mr_1", "mr_2");
		assertThat(plans).allSatisfy(p -> assertThat(p.duplicateAcrossProfiles())
				.as("리뷰 H-1 — 1등끼리 다르면 표시하지 않고, 2위 이하는 같은 배치여도 표시하지 않는다")
				.isFalse());
		assertThat(plans).extracting(PlanDto::title)
				.containsExactly("지키기형 추천", "지키기형 2순위", "최고 매출형 추천", "최고 매출형 2순위");
	}

	@Test
	@DisplayName("두 관점 1등이 같은 배치면 둘 다 남고 둘 다 duplicateAcrossProfiles=true")
	void duplicateWhenBothTopsShareTheSameBatch() {
		Map<String, String> sameBatch = Map.of("card_a", "2026-10");
		List<PersistedCandidate> candidates = List.of(
				row("kr_1", 1, true, "KEEP_RESERVE", false, sameBatch),
				row("mr_1", 1, true, "MAX_REVENUE", false, sameBatch));

		List<PlanDto> plans = PlanDto.of(candidates, Map.of());

		assertThat(plans).extracting(PlanDto::perspective).containsExactly("KEEP_RESERVE", "MAX_REVENUE");
		assertThat(plans).allSatisfy(p -> assertThat(p.duplicateAcrossProfiles()).isTrue());
	}

	@Test
	@DisplayName("관점별 rank 10 까지만 내린다 — 예전 탐색(관점당 20행 저장)도 같은 규칙이다")
	void limitsToTenPerPerspective() {
		List<PersistedCandidate> candidates = new java.util.ArrayList<>();
		for (int rank = 1; rank <= 12; rank++) {
			candidates.add(row("kr_" + rank, rank, rank == 1, "KEEP_RESERVE", false,
					Map.of("card_a", "2026-" + (rank < 10 ? "0" + rank : String.valueOf(rank)))));
		}

		List<PlanDto> plans = PlanDto.of(candidates, Map.of());

		assertThat(plans).hasSize(10);
		assertThat(plans).extracting(PlanDto::rank).containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9, 10);
	}

	@Test
	@DisplayName("changes[]는 자동 배치 카드의 변경만, kept[]는 잠금·직접 선택 카드만 담는다")
	void changesAndKeptSeparateAutoPlacedFromFixedCards() {
		Map<String, CardSnapshot> cardsById = new LinkedHashMap<>();
		cardsById.put("card_a", CardSnapshot.builder().cardId("card_a").title("광고").locked(false).build());
		cardsById.put("card_locked", CardSnapshot.builder().cardId("card_locked").title("직원 채용").locked(true).build());
		List<PersistedCandidate> candidates =
				List.of(row("c1", 1, true, "KEEP_RESERVE", false, Map.of("card_a", "2026-12")));

		List<PlanDto> plans = PlanDto.of(candidates, cardsById);

		assertThat(plans).hasSize(1);
		PlanDto plan = plans.get(0);
		assertThat(plan.changes()).hasSize(1);
		assertThat(plan.changes().get(0).get("label")).isEqualTo("광고 실행 2026-12로 배치");
		assertThat(plan.kept()).hasSize(1);
		assertThat(plan.kept().get(0).get("label")).isEqualTo("직원 채용 유지(잠금)");
	}

	/** 2026-09-24 리뷰 M-2 — 과거 탐색은 추천안·개선안에만 결과를 만들었다. plans[].simulationResultId 는 필수다. */
	@Test
	@DisplayName("과거 탐색에서 결과가 없는 2위 이하 행은 내리지 않고, 1순위는 결과가 없어도 예전처럼 내린다")
	void legacyRowsWithoutResultAreSkippedExceptRankOne() {
		Map<String, String> sameBatch = Map.of("card_a", "2026-10");
		List<PersistedCandidate> candidates = List.of(
				row("kr_1", 1, true, "KEEP_RESERVE", false, sameBatch, true),
				row("kr_2", 2, false, "KEEP_RESERVE", false, Map.of("card_a", "2026-11"), true),
				row("mr_1", 1, false, "MAX_REVENUE", true, sameBatch, false), // 옛 병합 행 — 결과 없음
				row("mr_2", 2, false, "MAX_REVENUE", false, Map.of("card_a", "2026-12"), false)); // 결과 없음

		List<PlanDto> plans = PlanDto.of(candidates, Map.of());

		assertThat(plans).extracting(PlanDto::planId).containsExactly("kr_1", "kr_2", "mr_1");
		assertThat(plans).filteredOn(p -> p.rank() > 1).allSatisfy(p -> assertThat(p.simulationResultId()).isNotNull());
		assertThat(plans).filteredOn(p -> p.rank() == 1).allSatisfy(p -> assertThat(p.duplicateAcrossProfiles()).isTrue());
	}

	private static CardSnapshot autoPlaced(String id) {
		return CardSnapshot.builder().cardId(id).kind("DECISION").actionType("EQUIPMENT").title("광고")
				.source("USER_INPUT").locked(false).enabled(true).userConfirmed(true).scheduleMode("AUTO_PLACED")
				.creationMethod("DIRECT").runDurationMonths(1).effects(List.of()).executionMonths(List.of())
				.allowedMonths(List.of(new CardSnapshot.AllowedMonth(java.time.YearMonth.of(2026, 10), null),
						new CardSnapshot.AllowedMonth(java.time.YearMonth.of(2026, 11), null)))
				.build();
	}

	private static JdbcOptimizationRunRepository.PersistedRun runWithFrozenPolicy(
			String policyJson, List<PersistedCandidate> candidates) {
		return new JdbcOptimizationRunRepository.PersistedRun("opt_1", "scn_1", 1, 1, 1, "OPTIMAL", true, 2, 2, 0,
				true, candidates, List.of(), List.of(), null, "engine-v",
				"{\"placementScheduleVersion\":1,\"operatingPolicy\":" + policyJson + "}");
	}

	@Test
	@DisplayName("V8 승인 자료는 반대 관점 후보에도 요청 비율을 그대로 옮긴다 (양방향, FR-SCN-027)")
	void v8ApprovalCopiesRatioBothWays() {
		List<PersistedCandidate> candidates = List.of(
				row("kr_1", 1, true, "KEEP_RESERVE", false, Map.of("card_a", "2026-10")),
				row("mr_1", 1, true, "MAX_REVENUE", false, Map.of("card_a", "2026-11")));
		String v8MaxRevenue = "{\"profileType\":\"MAX_REVENUE\",\"reserveRatio\":0.3,"
				+ "\"basis\":\"BASELINE_NET_CASHFLOW\",\"targetMetric\":\"MONTH_NET_CASHFLOW\",\"policyVersion\":\"V8_20260924\"}";

		List<PlanDto> plans = PlanDto.of(candidates, Map.of("card_a", autoPlaced("card_a")),
				runWithFrozenPolicy(v8MaxRevenue, candidates));

		assertThat(plans).allSatisfy(p -> {
			assertThat(p.approval()).isNotNull();
			assertThat(p.approval().operatingPolicy().profileType().name()).isEqualTo(p.perspective());
			assertThat(p.approval().operatingPolicy().reserveRatio()).isEqualByComparingTo("0.3");
			assertThat(p.approval().operatingPolicy().policyVersion()).isEqualTo("V8_20260924");
		});
	}

	@Test
	@DisplayName("V7 승인 자료는 옛 규칙 — MAX_REVENUE 후보는 비율 null, 비율을 모르는 KEEP_RESERVE 후보는 승인 자료가 없다")
	void v7ApprovalKeepsOldRule() {
		List<PersistedCandidate> candidates = List.of(
				row("kr_1", 1, true, "KEEP_RESERVE", false, Map.of("card_a", "2026-10")),
				row("mr_1", 1, true, "MAX_REVENUE", false, Map.of("card_a", "2026-11")));
		String v7MaxRevenue = "{\"profileType\":\"MAX_REVENUE\",\"reserveRatio\":null,"
				+ "\"basis\":\"BASELINE_NET_CASHFLOW\",\"targetMetric\":\"MONTH_NET_CASHFLOW\",\"policyVersion\":\"V7_20260921\"}";

		List<PlanDto> plans = PlanDto.of(candidates, Map.of("card_a", autoPlaced("card_a")),
				runWithFrozenPolicy(v7MaxRevenue, candidates));

		assertThat(plans.get(0).approval()).as("KEEP_RESERVE 후보 — 비율을 모른다").isNull();
		assertThat(plans.get(1).approval()).isNotNull();
		assertThat(plans.get(1).approval().operatingPolicy().reserveRatio()).isNull();
	}
}
