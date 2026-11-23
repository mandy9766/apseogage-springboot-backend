package com.ssafy.apseogage.simulation.run.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.ssafy.apseogage.simulation.card.domain.CardEffectSnapshot;
import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardSnapshotRepository;
import com.ssafy.apseogage.simulation.optimization.infrastructure.JdbcOptimizationRunRepository;
import com.ssafy.apseogage.simulation.optimization.infrastructure.JdbcOptimizationRunRepository.SuggestionCandidate;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationResultDetailRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationResultDetailRepository.ResultRow;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationTimelineRepository;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

/**
 * {@link SimulationResultQuery#report} 의 {@code improvementSuggestions}(BE-035 §구현범위 7).
 * 조회 시점에 Engine 을 다시 돌리지 않고 {@link JdbcOptimizationRunRepository}가 저장해 둔 후보를
 * 그대로 옮기는지만 검증한다 — Repository 는 Mock 이고 Engine 계산은 이 테스트의 관심사가 아니다.
 */
class SimulationResultQueryImprovementSuggestionsTest {

	private final SimulationResultDetailRepository results = mock(SimulationResultDetailRepository.class);
	private final SimulationTimelineRepository timelines = mock(SimulationTimelineRepository.class);
	private final JdbcOptimizationRunRepository optimizationRuns = mock(JdbcOptimizationRunRepository.class);
	private final JdbcCardSnapshotRepository cardSnapshots = mock(JdbcCardSnapshotRepository.class);
	private final ObjectMapper objectMapper = new ObjectMapper();

	private final SimulationResultQuery query =
			new SimulationResultQuery(results, timelines, optimizationRuns, cardSnapshots, objectMapper);

	private static final long BUSINESS_ID = 77L;
	private static final long STORE_ID = 42L;
	private static final String RESULT_ID = "res_01";
	private static final long SCENARIO_VERSION_ID = 10L;
	private static final long TWIN_VERSION_ID = 20L;

	/** 41개 필드 전부를 명시한다 — {@code null} 은 "생산자 없음"을 뜻하는 실제 값이다. */
	private ResultRow baseRow(String assumptionSnapshotJson) {
		return baseRow(assumptionSnapshotJson, 2_000_000L);
	}

	/**
	 * @param minimumMonthEndBalance {@code null}이면 V8 이전 행(백필되지 않음)을 흉내낸다
	 *     (리뷰 v2.0 M-1) — {@code minimumBalanceDelta} null 가드 테스트가 이 값을 쓴다.
	 */
	private ResultRow baseRow(String assumptionSnapshotJson, Long minimumMonthEndBalance) {
		return new ResultRow(
				1L, RESULT_ID, "scn_fixture", "FINAL", "1.0.0",
				7L, 3L, TWIN_VERSION_ID, SCENARIO_VERSION_ID,
				LocalDate.of(2026, 9, 1), "SAFE",
				2_000_000L, null, 0L, null, 500_000L, 2_000_000L,
				null, null, null, null,
				"""
				{"from":"2026-09-01","to":"2026-09-30"}""",
				null, null,
				minimumMonthEndBalance, LocalDate.of(2026, 9, 1), 0L, null,
				null, null, null,
				null, null,
				null, null, null, null,
				null, assumptionSnapshotJson, null, null, null);
	}

	@Test
	@DisplayName("BASELINE(운영 정책 없음)이면 관점을 정의할 수 없어 빈 배열이다")
	void emptyWhenNoOperatingPolicy() {
		when(results.find(BUSINESS_ID, STORE_ID, RESULT_ID)).thenReturn(Optional.of(baseRow(null)));

		Map<String, Object> body = query.report(BUSINESS_ID, STORE_ID, RESULT_ID);

		assertThat((List<?>) body.get("improvementSuggestions")).isEmpty();
	}

	@Test
	@DisplayName("대응하는 탐색이 없으면 빈 배열이다 — 추정하지 않는다")
	void emptyWhenNoMatchingOptimizationRun() {
		String snapshot = """
				{"operatingPolicy":{"profileType":"KEEP_RESERVE"}}""";
		when(results.find(BUSINESS_ID, STORE_ID, RESULT_ID)).thenReturn(Optional.of(baseRow(snapshot)));
		when(optimizationRuns.findImprovementSuggestions(
				eq(SCENARIO_VERSION_ID), eq(TWIN_VERSION_ID), eq("KEEP_RESERVE"), eq(10)))
				.thenReturn(List.of());

		Map<String, Object> body = query.report(BUSINESS_ID, STORE_ID, RESULT_ID);

		assertThat((List<?>) body.get("improvementSuggestions")).isEmpty();
	}

	@Test
	@DisplayName("저장된 후보를 순위순으로 옮기고 minimumBalanceDelta를 계산한다 — Engine을 다시 돌리지 않는다")
	void mapsStoredCandidatesWithoutRecomputing() {
		String snapshot = """
				{"operatingPolicy":{"profileType":"KEEP_RESERVE"}}""";
		when(results.find(BUSINESS_ID, STORE_ID, RESULT_ID)).thenReturn(Optional.of(baseRow(snapshot)));
		when(optimizationRuns.findImprovementSuggestions(
				eq(SCENARIO_VERSION_ID), eq(TWIN_VERSION_ID), eq("KEEP_RESERVE"), eq(10)))
				.thenReturn(List.of(
						new SuggestionCandidate("cnd_1", 1, "현금 부족 없이 월말 목표 미달이 가장 작음",
								Map.of("card_a", "2026-12"), "res_candidate", 2_900_000L,
								"광고 실행이 2026-12로 미뤄집니다.", SCENARIO_VERSION_ID, null)));
		when(cardSnapshots.findAll(SCENARIO_VERSION_ID)).thenReturn(List.of(
				CardSnapshot.builder().cardId("card_a").title("광고").build()));

		Map<String, Object> body = query.report(BUSINESS_ID, STORE_ID, RESULT_ID);

		@SuppressWarnings("unchecked")
		List<Map<String, Object>> suggestions = (List<Map<String, Object>>) body.get("improvementSuggestions");
		assertThat(suggestions).hasSize(1);
		Map<String, Object> s = suggestions.get(0);
		assertThat(s.get("suggestionId")).isEqualTo("cnd_1");
		assertThat(s.get("change")).isEqualTo("광고 실행을 2026-12로 이동");
		assertThat(s.get("candidateResultId")).isEqualTo("res_candidate");
		assertThat(s.get("minimumBalance")).isEqualTo(2_900_000L);
		assertThat(s.get("minimumBalanceDelta"))
				.as("2_900_000 - 2_000_000(row.minimumMonthEndBalance)").isEqualTo(900_000L);
		assertThat(s.get("rank")).isEqualTo(1);
		assertThat(s.get("evidence")).isEqualTo(List.of("현금 부족 없이 월말 목표 미달이 가장 작음"));
		assertThat(s.get("tradeoffs"))
				.as("AI-005 — 탐색 완료 시점에 저장한 문장이다. 조회 때 만들지 않는다")
				.isEqualTo(List.of("광고 실행이 2026-12로 미뤄집니다."));
	}

	private static final long SEARCH_VERSION_ID = 9L;
	private static final String KEEP_RESERVE_SNAPSHOT = """
			{"operatingPolicy":{"profileType":"KEEP_RESERVE"}}""";

	private static CardSnapshot card(int startMonth, long amount, boolean locked) {
		return CardSnapshot.builder().cardId("card_a").title("광고").enabled(true).locked(locked)
				.scheduleMode("AUTO_PLACED").runDurationMonths(1)
				.effects(List.of(CardEffectSnapshot.builder().effectId("eff_a").amount(amount).build()))
				.executionMonths(List.of(new CardSnapshot.ExecutionMonth(
						YearMonth.of(2026, startMonth), "USER", true, null, null, 0, null)))
				.build();
	}

	@Test
	@DisplayName("2026-09-28 — 추천 적용으로 버전이 올라가도 실행 월만 달라졌으면 이전 탐색 후보를 싣고, "
			+ "이미 적용한 배치는 뺀다")
	void usesEarlierSearchWhenOnlyPlacementDiffersAndSkipsAppliedPlacement() {
		when(results.find(BUSINESS_ID, STORE_ID, RESULT_ID))
				.thenReturn(Optional.of(baseRow(KEEP_RESERVE_SNAPSHOT)));
		List<Map<String, Object>> monthly = List.of(
				Map.of("month", "2026-10", "endingBalance", 3_100_000L),
				Map.of("month", "2026-11", "endingBalance", 2_400_000L));
		when(optimizationRuns.findImprovementSuggestions(
				eq(SCENARIO_VERSION_ID), eq(TWIN_VERSION_ID), eq("KEEP_RESERVE"), eq(10)))
				.thenReturn(List.of(
						new SuggestionCandidate("cnd_1", 1, "1순위", Map.of("card_a", "2026-12"),
								"res_c1", 2_000_000L, null, SEARCH_VERSION_ID, null),
						new SuggestionCandidate("cnd_2", 2, "2순위", Map.of("card_a", "2026-11"),
								"res_c2", 2_400_000L, null, SEARCH_VERSION_ID, monthly)));
		// 탐색 당시(v9)는 10월, 적용 후(v10)는 1등 배치인 12월 + 고정. 금액·효과는 같다.
		when(cardSnapshots.findAll(SEARCH_VERSION_ID)).thenReturn(List.of(card(10, 1_000_000L, false)));
		when(cardSnapshots.findAll(SCENARIO_VERSION_ID)).thenReturn(List.of(card(12, 1_000_000L, true)));

		Map<String, Object> body = query.report(BUSINESS_ID, STORE_ID, RESULT_ID);

		@SuppressWarnings("unchecked")
		List<Map<String, Object>> suggestions = (List<Map<String, Object>>) body.get("improvementSuggestions");
		assertThat(suggestions).as("12월(적용한 1등)은 빠지고 2등만 남는다")
				.extracting(s -> s.get("suggestionId")).containsExactly("cnd_2");
		assertThat(suggestions.get(0).get("rank")).as("순위는 저장값 그대로 — 다시 매기지 않는다").isEqualTo(2);
		assertThat(suggestions.get(0).get("monthlyEndingBalances")).isEqualTo(monthly);
		assertThat(suggestions.get(0).get("minimumBalanceDelta")).isEqualTo(400_000L);
	}

	@Test
	@DisplayName("2026-09-28 — 탐색 뒤 카드 금액이 바뀌었으면 이전 탐색 후보를 쓰지 않는다 (BR-014)")
	void emptyWhenCardsChangedAfterEarlierSearch() {
		when(results.find(BUSINESS_ID, STORE_ID, RESULT_ID))
				.thenReturn(Optional.of(baseRow(KEEP_RESERVE_SNAPSHOT)));
		when(optimizationRuns.findImprovementSuggestions(
				eq(SCENARIO_VERSION_ID), eq(TWIN_VERSION_ID), eq("KEEP_RESERVE"), eq(10)))
				.thenReturn(List.of(new SuggestionCandidate("cnd_2", 2, "2순위", Map.of("card_a", "2026-11"),
						"res_c2", 2_400_000L, null, SEARCH_VERSION_ID, null)));
		when(cardSnapshots.findAll(SEARCH_VERSION_ID)).thenReturn(List.of(card(10, 1_000_000L, false)));
		when(cardSnapshots.findAll(SCENARIO_VERSION_ID)).thenReturn(List.of(card(12, 1_500_000L, false)));

		Map<String, Object> body = query.report(BUSINESS_ID, STORE_ID, RESULT_ID);

		assertThat((List<?>) body.get("improvementSuggestions")).isEmpty();
	}

	@Test
	@DisplayName("2026-09-28 — 탐색 뒤 카드를 꺼 두었으면 이전 탐색 후보를 쓰지 않는다")
	void emptyWhenCardDisabledAfterEarlierSearch() {
		when(results.find(BUSINESS_ID, STORE_ID, RESULT_ID))
				.thenReturn(Optional.of(baseRow(KEEP_RESERVE_SNAPSHOT)));
		when(optimizationRuns.findImprovementSuggestions(
				eq(SCENARIO_VERSION_ID), eq(TWIN_VERSION_ID), eq("KEEP_RESERVE"), eq(10)))
				.thenReturn(List.of(new SuggestionCandidate("cnd_2", 2, "2순위", Map.of("card_a", "2026-11"),
						"res_c2", 2_400_000L, null, SEARCH_VERSION_ID, null)));
		when(cardSnapshots.findAll(SEARCH_VERSION_ID)).thenReturn(List.of(card(10, 1_000_000L, false)));
		when(cardSnapshots.findAll(SCENARIO_VERSION_ID))
				.thenReturn(List.of(card(12, 1_000_000L, false).toBuilder().enabled(false).build()));

		Map<String, Object> body = query.report(BUSINESS_ID, STORE_ID, RESULT_ID);

		assertThat((List<?>) body.get("improvementSuggestions")).isEmpty();
	}

	@Test
	@DisplayName("AI-005 — 설명이 없는 후보의 tradeoffs 는 null 이다. 빈 배열로 채우지 않는다")
	void tradeoffsIsNullWhenNoNarrationWasStored() {
		// 빈 배열이면 "고려할 점이 없다" 로 읽히는데, 사실은 "아직 만들지 않았다" 다 (BR-007).
		// 설명은 관점별 추천안(최대 2개)에만 붙으므로 여기 실리는 10개 중 나머지는 null 이다.
		String snapshot = """
				{"operatingPolicy":{"profileType":"KEEP_RESERVE"}}""";
		when(results.find(BUSINESS_ID, STORE_ID, RESULT_ID)).thenReturn(Optional.of(baseRow(snapshot)));
		when(optimizationRuns.findImprovementSuggestions(
				eq(SCENARIO_VERSION_ID), eq(TWIN_VERSION_ID), eq("KEEP_RESERVE"), eq(10)))
				.thenReturn(List.of(
						new SuggestionCandidate("cnd_1", 1, "reason",
								Map.of("card_a", "2026-12"), "res_candidate", 2_900_000L, null, SCENARIO_VERSION_ID, null)));
		when(cardSnapshots.findAll(SCENARIO_VERSION_ID)).thenReturn(List.of(
				CardSnapshot.builder().cardId("card_a").title("광고").build()));

		Map<String, Object> body = query.report(BUSINESS_ID, STORE_ID, RESULT_ID);

		@SuppressWarnings("unchecked")
		List<Map<String, Object>> suggestions = (List<Map<String, Object>>) body.get("improvementSuggestions");
		assertThat(suggestions.get(0).get("tradeoffs")).isNull();
	}

	@Test
	@DisplayName("기준 결과의 minimum_month_end_balance가 NULL(V8 이전 행)이면 "
			+ "minimumBalanceDelta도 null이다 — 0으로 위조하지 않는다 (리뷰 v2.0 M-1)")
	void minimumBalanceDeltaIsNullWhenBaselineMonthEndBalanceIsMissing() {
		String snapshot = """
				{"operatingPolicy":{"profileType":"KEEP_RESERVE"}}""";
		when(results.find(BUSINESS_ID, STORE_ID, RESULT_ID))
				.thenReturn(Optional.of(baseRow(snapshot, null)));
		when(optimizationRuns.findImprovementSuggestions(
				eq(SCENARIO_VERSION_ID), eq(TWIN_VERSION_ID), eq("KEEP_RESERVE"), eq(10)))
				.thenReturn(List.of(
						new SuggestionCandidate("cnd_1", 1, "reason",
								Map.of("card_a", "2026-12"), "res_candidate", 2_900_000L, null, SCENARIO_VERSION_ID, null)));
		when(cardSnapshots.findAll(SCENARIO_VERSION_ID)).thenReturn(List.of(
				CardSnapshot.builder().cardId("card_a").title("광고").build()));

		Map<String, Object> body = query.report(BUSINESS_ID, STORE_ID, RESULT_ID);

		@SuppressWarnings("unchecked")
		List<Map<String, Object>> suggestions = (List<Map<String, Object>>) body.get("improvementSuggestions");
		Map<String, Object> s = suggestions.get(0);
		assertThat(s.get("minimumBalance")).as("후보 값은 그대로 싣는다").isEqualTo(2_900_000L);
		assertThat(s.get("minimumBalanceDelta")).as("기준값이 없으면 delta 도 null — NPE 를 던지지 않는다").isNull();
	}
}
