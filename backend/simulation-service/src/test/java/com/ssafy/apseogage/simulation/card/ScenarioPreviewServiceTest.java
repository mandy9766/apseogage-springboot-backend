package com.ssafy.apseogage.simulation.card;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.ssafy.apseogage.simulation.card.application.CardStorageService.Scope;
import com.ssafy.apseogage.simulation.card.application.ScenarioPreviewService;
import com.ssafy.apseogage.simulation.card.application.ScenarioPreviewService.Preview;
import com.ssafy.apseogage.simulation.card.domain.CardEffectSnapshot;
import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardSnapshotRepository;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.optimization.application.OptimizationJobExecutor;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake;
import com.ssafy.apseogage.simulation.run.support.StubTwinSnapshotPort;
import com.ssafy.apseogage.simulation.scenario.infrastructure.JdbcScenarioVersionRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import tools.jackson.databind.ObjectMapper;

/**
 * CARD-08 편집기 미리보기 (BE-044, Spec 2026-09-14-be044-editor-preview-and-result-kind
 * §테스트 기준).
 *
 * <p>DB 는 스텁이고 <b>Engine 계산은 진짜</b>다 — 이 업무의 본질이 "저장된 배치를 12개월로
 * 그린다"이므로 계산을 목으로 바꾸면 검증할 것이 남지 않는다. Twin 은 결정론 고정값
 * ({@link StubTwinSnapshotPort}) 을 그대로 쓴다.
 */
class ScenarioPreviewServiceTest {

	private static final Scope SCOPE = new Scope(7L, 77L, 42L);
	private static final String SCENARIO_ID = "scn_preview";
	private static final long VERSION_ID = 100L;
	private static final long VERSION_NO = 6L;
	private static final long TWIN_VERSION = 18L;

	/** {@link StubTwinSnapshotPort#BASE_DATE} 가 2026-03-02 이므로 12칸은 2026-03 ~ 2027-02 다. */
	private static final YearMonth EXECUTION_MONTH = YearMonth.of(2026, 5);

	private final JdbcScenarioVersionRepository versions = mock(JdbcScenarioVersionRepository.class);
	private final JdbcCardSnapshotRepository cards = mock(JdbcCardSnapshotRepository.class);
	private final SimulationJobIntake intake = mock(SimulationJobIntake.class);
	private final StubTwinSnapshotPort twins = new StubTwinSnapshotPort();

	private ScenarioPreviewService service;

	@BeforeEach
	void setUp() {
		twins.reset();
		when(versions.current(anyLong(), anyLong(), anyString(), anyBoolean()))
				.thenReturn(new JdbcScenarioVersionRepository.Version(1L, VERSION_ID, VERSION_NO, "DRAFT"));
		when(versions.operatingPolicyJson(VERSION_ID)).thenReturn(null);
		when(cards.findAll(VERSION_ID)).thenReturn(List.of());

		@SuppressWarnings("unchecked")
		ObjectProvider<com.ssafy.apseogage.simulation.ai.chat.application.TwinBasisPort> twinBasis =
				mock(ObjectProvider.class);
		service = new ScenarioPreviewService(versions, cards, twins, twinBasis, intake,
				new ObjectMapper(), Clock.fixed(Instant.parse("2026-03-02T02:00:00Z"), ZoneId.of("Asia/Seoul")));
	}

	private Preview preview(Long expectedScenarioVersion) {
		Preview preview = service.preview(SCOPE, SCENARIO_ID, TWIN_VERSION, expectedScenarioVersion, 7L, List.of(), "req-1");
		assertThat(twins.requestedByUserId()).isEqualTo(7L);
		return preview;
	}

	// ── 정상 흐름 ────────────────────────────────────────────

	@Test
	@DisplayName("12개월 월말 잔액을 PREVIEW 로 돌려주고 요청의 inputVersion 을 그대로 echo 한다")
	void returnsTwelveMonthsAsPreview() {
		Preview preview = preview(VERSION_NO);

		assertThat(preview.resultKind()).isEqualTo("PREVIEW");
		assertThat(preview.previewStatus()).isEqualTo("READY");
		assertThat(preview.inputVersion()).isEqualTo(7L);
		assertThat(preview.monthly()).hasSize(12);
		assertThat(preview.monthly().get(0).month()).isEqualTo("2026-03");
		assertThat(preview.monthly().get(11).month()).isEqualTo("2027-02");
		// FR-SIM-018 — 무엇을 근거로 계산했는지 응답만으로 추적 가능해야 한다.
		assertThat(preview.scenarioVersion()).isEqualTo(VERSION_NO);
		assertThat(preview.twinVersion()).isEqualTo(TWIN_VERSION);
		assertThat(preview.engineVersion()).isNotBlank();
		assertThat(preview.notice()).contains("미리보기");
	}

	@Test
	@DisplayName("netCashFlow 는 endingBalance 와 다른 값이며 잔액 대신 실리지 않는다")
	void netCashFlowIsNotBalance() {
		Preview preview = preview(VERSION_NO);

		assertThat(preview.monthly())
				.anySatisfy(month -> assertThat(month.netCashFlow()).isNotEqualTo(month.endingBalance()));
	}

	@Test
	@DisplayName("일별 축을 계산하지 않으므로 날짜형 위험 지표는 null 이고 금액 지표는 월말 기준이다")
	void dateFieldsAreNullBecauseOnlyMonthlyAxisIsComputed() {
		Preview preview = preview(VERSION_NO);

		assertThat(preview.summary().firstCashGapAt()).isNull();
		assertThat(preview.summary().firstReserveBreachAt()).isNull();
		assertThat(preview.summary().recoveryAt()).isNull();
		// 최저 잔액은 12칸 월말 최솟값, 기간 말 잔액은 12번째 칸이다.
		long lowest = preview.monthly().stream().mapToLong(ScenarioPreviewService.Month::endingBalance).min()
				.orElseThrow();
		assertThat(preview.summary().minimumBalance()).isEqualTo(lowest);
		assertThat(preview.summary().endingBalance()).isEqualTo(preview.monthly().get(11).endingBalance());
		// minimumReserve 가 0원인 동안 안전마진은 최저 잔액과 같다 (OQ-040).
		assertThat(preview.summary().safetyMargin()).isEqualTo(lowest);
	}

	@Test
	@DisplayName("카드가 없으면 기준 미래와 같아 diffFromBaseline 이 전부 0 이다")
	void noCardsMeansZeroDiff() {
		Preview preview = preview(VERSION_NO);

		assertThat(preview.diffFromBaseline().minimumBalance()).isZero();
		assertThat(preview.diffFromBaseline().endingBalance()).isZero();
	}

	@Test
	@DisplayName("카드 효과가 기준 미래 대비 차이로 나타난다")
	void cardEffectShowsAsDiffFromBaseline() {
		when(cards.findAll(VERSION_ID)).thenReturn(List.of(cardWithOneTimeExpense(1_000_000L)));

		Preview preview = preview(VERSION_NO);

		// 1회성 지출 100만원이 실행 월부터 기간 말까지 잔액을 그만큼 낮춘다.
		assertThat(preview.diffFromBaseline().endingBalance()).isEqualTo(-1_000_000L);
	}

	// ── 저장하지 않음 (BR-016, OQ-046 ②) ──────────────────────

	@Test
	@DisplayName("미리보기는 Job 을 만들지 않는다 — 접수 경로를 호출하는 것은 카드 입력 검증뿐이다")
	void doesNotAcceptAnyJob() {
		preview(VERSION_NO);

		verify(intake).rejectIfInvalidCardInputs(VERSION_ID);
		verifyNoMoreInteractions(intake);
	}

	// ── previewStatus (OQ-046 ③) ─────────────────────────────

	@Test
	@DisplayName("요청의 scenarioVersion 이 실제 계산 버전과 다르면 200 + STALE 이다")
	void staleWhenRequestedScenarioVersionDiffers() {
		Preview preview = preview(VERSION_NO - 1);

		assertThat(preview.previewStatus()).isEqualTo("STALE");
		// 계산은 언제나 현재 저장된 최신 상태로 한다 — 요청이 말한 옛 버전으로 돌지 않는다.
		assertThat(preview.scenarioVersion()).isEqualTo(VERSION_NO);
		assertThat(preview.monthly()).hasSize(12);
	}

	@Test
	@DisplayName("scenarioVersion 을 주지 않으면 대조하지 않고 READY 다")
	void readyWhenNoScenarioVersionGiven() {
		assertThat(preview(null).previewStatus()).isEqualTo("READY");
	}

	// ── 결정론 (FR-SIM-017) ──────────────────────────────────

	@Test
	@DisplayName("같은 입력을 20회 반복해도 monthly·summary·diff 가 매회 같다")
	void isDeterministic() {
		when(cards.findAll(VERSION_ID)).thenReturn(List.of(cardWithOneTimeExpense(1_000_000L)));

		Preview first = preview(VERSION_NO);
		for (int i = 0; i < 19; i++) {
			Preview again = preview(VERSION_NO);
			assertThat(again.monthly()).isEqualTo(first.monthly());
			assertThat(again.summary()).isEqualTo(first.summary());
			assertThat(again.diffFromBaseline()).isEqualTo(first.diffFromBaseline());
			assertThat(again.goalEvaluation()).isEqualTo(first.goalEvaluation());
		}
	}

	// ── 저장하지 않은 배치 placements (Spec 2026-09-25-placement-recommendation-flow B-1) ──

	private Preview previewWith(List<ScenarioPreviewService.PlacementOverride> placements) {
		return service.preview(SCOPE, SCENARIO_ID, TWIN_VERSION, VERSION_NO, 7L, placements, "req-1");
	}

	@Test
	@DisplayName("placements 로 카드를 옮기면 옮긴 사이의 달만 달라지고 그 뒤는 같다 — 카드는 조회만 하고 쓰지 않는다")
	void placementMovesOnlyTheShiftedMonths() {
		when(cards.findAll(VERSION_ID)).thenReturn(List.of(cardWithOneTimeExpense(1_000_000L)));
		Preview saved = previewWith(List.of());

		Preview moved = previewWith(List.of(
				new ScenarioPreviewService.PlacementOverride("card_preview", YearMonth.of(2026, 8))));

		// 2026-03 기준 인덱스: 2026-05 = 2, 2026-08 = 5. 지출이 5~7월에는 아직 나가지 않았다.
		for (int i = 0; i < 12; i++) {
			long delta = moved.monthly().get(i).endingBalance() - saved.monthly().get(i).endingBalance();
			assertThat(delta).as("month index %d", i).isEqualTo(i >= 2 && i < 5 ? 1_000_000L : 0L);
		}
		verify(cards, org.mockito.Mockito.times(2)).findAll(VERSION_ID);
		verifyNoMoreInteractions(cards);
	}

	@Test
	@DisplayName("placements 가 비어 있으면 저장된 배치 그대로 계산한다 (하위 호환)")
	void emptyPlacementsEqualsSavedPlacement() {
		when(cards.findAll(VERSION_ID)).thenReturn(List.of(cardWithOneTimeExpense(1_000_000L)));

		Preview none = previewWith(List.of());
		Preview same = previewWith(List.of(
				new ScenarioPreviewService.PlacementOverride("card_preview", EXECUTION_MONTH)));

		assertThat(same.monthly()).isEqualTo(none.monthly());
		assertThat(same.summary()).isEqualTo(none.summary());
	}

	@Test
	@DisplayName("같은 placements 를 반복하면 같은 응답이다 (FR-SIM-017)")
	void placementsAreDeterministic() {
		when(cards.findAll(VERSION_ID)).thenReturn(List.of(cardWithOneTimeExpense(1_000_000L)));
		var placements = List.of(new ScenarioPreviewService.PlacementOverride("card_preview", YearMonth.of(2026, 9)));

		Preview first = previewWith(placements);
		for (int i = 0; i < 5; i++) {
			Preview again = previewWith(placements);
			assertThat(again.monthly()).isEqualTo(first.monthly());
			assertThat(again.summary()).isEqualTo(first.summary());
		}
	}

	@Test
	@DisplayName("후보 월 밖이어도 계산한다 — 잠긴 카드는 후보 밖에 있을 수 있다 (BR-041)")
	void placementOutsideCandidatesIsCalculated() {
		OffsetDateTime at = OffsetDateTime.parse("2026-03-01T12:00:00+09:00");
		CardSnapshot candidates = cardWithOneTimeExpense(1_000_000L).toBuilder()
				.scheduleMode("AUTO_PLACED")
				.allowedMonths(List.of(new CardSnapshot.AllowedMonth(EXECUTION_MONTH, at),
						new CardSnapshot.AllowedMonth(YearMonth.of(2026, 6), at)))
				.build();
		when(cards.findAll(VERSION_ID)).thenReturn(List.of(candidates));

		Preview preview = previewWith(List.of(
				new ScenarioPreviewService.PlacementOverride("card_preview", YearMonth.of(2026, 10))));

		assertThat(preview.monthly()).hasSize(12);
		assertThat(preview.diffFromBaseline().endingBalance()).isEqualTo(-1_000_000L);
	}

	@Test
	@DisplayName("없는 카드·비활성 카드·중복 카드는 400 VALIDATION_ERROR")
	void unknownOrDuplicatePlacementIsValidationError() {
		CardSnapshot inactive = cardWithOneTimeExpense(1L).toBuilder().cardId("card_off").enabled(false).build();
		when(cards.findAll(VERSION_ID)).thenReturn(List.of(cardWithOneTimeExpense(1_000_000L), inactive));
		YearMonth month = YearMonth.of(2026, 6);

		for (var placements : List.of(
				List.of(new ScenarioPreviewService.PlacementOverride("card_missing", month)),
				List.of(new ScenarioPreviewService.PlacementOverride("card_off", month)),
				List.of(new ScenarioPreviewService.PlacementOverride("card_preview", month),
						new ScenarioPreviewService.PlacementOverride("card_preview", month)))) {
			assertThatThrownBy(() -> previewWith(placements))
					.isInstanceOf(BusinessException.class)
					.extracting(e -> ((BusinessException) e).errorCode())
					.isEqualTo(ErrorCode.VALIDATION_ERROR);
		}
	}

	@Test
	@DisplayName("기준 12개월 밖의 달은 422 INVALID_EXECUTION_MONTHS")
	void placementOutsideWindowIsInvalidMonth() {
		when(cards.findAll(VERSION_ID)).thenReturn(List.of(cardWithOneTimeExpense(1_000_000L)));

		for (YearMonth month : List.of(YearMonth.of(2026, 2), YearMonth.of(2027, 3))) {
			assertThatThrownBy(() -> previewWith(List.of(
					new ScenarioPreviewService.PlacementOverride("card_preview", month))))
					.isInstanceOf(BusinessException.class)
					.extracting(e -> ((BusinessException) e).errorCode())
					.isEqualTo(ErrorCode.INVALID_EXECUTION_MONTHS);
		}
	}

	// ── 운영 정책 ────────────────────────────────────────────

	@Test
	@DisplayName("운영 유형이 없으면 goalEvaluation 은 null 이며 0으로 채우지 않는다")
	void goalEvaluationIsNullWithoutPolicy() {
		assertThat(preview(VERSION_NO).goalEvaluation()).isNull();
	}

	@Test
	@SuppressWarnings("unchecked")
	@DisplayName("운영 유형이 있으면 goalEvaluation 을 싣고 월말 기준 판정임을 limitations 에 남긴다")
	void goalEvaluationCarriesMonthlyOnlyLimitation() {
		when(versions.operatingPolicyJson(VERSION_ID)).thenReturn("""
				{"profileType":"KEEP_RESERVE","reserveRatio":0.30,"basis":"BASELINE_REVENUE",
				 "targetMetric":"MONTH_END_CASH_BALANCE","policyVersion":"V6_20260908"}
				""");

		Map<String, Object> goal = preview(VERSION_NO).goalEvaluation();

		assertThat(goal).isNotNull();
		// baselineRevenue 생산자가 없어(OQ-031) 목표를 평가할 수 없다 — 0원으로 채우지 않는다.
		assertThat(goal.get("status")).isEqualTo("NOT_EVALUABLE");
		assertThat((List<String>) goal.get("limitations"))
				.contains("미리보기는 월말 잔액 기준으로만 판정했습니다.");
	}

	// ── 매출 축 (Spec 2026-09-27 placement-chart-tabs) ─────────────────

	@Test
	@DisplayName("월별 계획 매출은 매출 나비효과가 걸린 달만 오르고, 합계가 최고 매출형 순위 계산과 같다")
	void plannedRevenueFollowsSalesButterflyAndMatchesRanking() {
		twins.completeBaseline();
		CardSnapshot card = cardWith(salesButterfly("0.10", 2));
		when(cards.findAll(VERSION_ID)).thenReturn(List.of(card));

		Preview preview = preview(VERSION_NO);

		for (ScenarioPreviewService.Month month : preview.monthly()) {
			YearMonth ym = YearMonth.parse(month.month());
			boolean lifted = !ym.isBefore(EXECUTION_MONTH) && ym.isBefore(EXECUTION_MONTH.plusMonths(2));
			assertThat(month.baselineRevenue()).isEqualTo(2_000_000L);
			assertThat(month.plannedRevenue()).as(month.month()).isEqualTo(lifted ? 2_200_000L : 2_000_000L);
		}
		long plannedTotal = preview.monthly().stream().mapToLong(ScenarioPreviewService.Month::plannedRevenue).sum();

		// 같은 카드를 최고 매출형 순위 평가기에 넣으면 같은 합계가 나와야 한다.
		var inputs = twins.fetchProjectionInputs(SCOPE.businessId(), SCOPE.storeId(), TWIN_VERSION,
				com.ssafy.apseogage.simulation.engine.domain.Money.ZERO, "req-parity", 7L);
		var base = inputs.monthly().baseMonth();
		var ranked = com.ssafy.apseogage.simulation.optimization.domain.CandidateEvaluator.evaluate(
				com.ssafy.apseogage.simulation.optimization.domain.CandidateEvaluator.ResolvedCard
						.executableFrom(List.of(card)),
				inputs.monthly(), base.plusMonths(11), maxRevenuePolicy(), inputs.baselineRevenue(),
				OptimizationJobExecutor.computeBaselineNetCashflow(inputs.monthly()),
				inputs.baselineOperatingExpense(), inputs.monthly().minimumReserve());
		assertThat(ranked.plannedRevenueTotal().won()).isEqualTo(plannedTotal);
		assertThat(plannedTotal).isEqualTo(24_000_000L + 400_000L);
	}

	@Test
	@DisplayName("매출 분모가 없으면 월별 매출과 1년 합계를 비운다 — 0원으로 그리지 않는다")
	void revenueIsEmptyWithoutDenominators() {
		when(cards.findAll(VERSION_ID)).thenReturn(List.of(cardWith(salesButterfly("0.10", 2))));
		when(versions.operatingPolicyJson(VERSION_ID)).thenReturn(MAX_REVENUE_POLICY_JSON);

		Preview preview = preview(VERSION_NO);

		assertThat(preview.monthly()).allSatisfy(month -> {
			assertThat(month.baselineRevenue()).isNull();
			assertThat(month.plannedRevenue()).isNull();
		});
		assertThat(preview.goalEvaluation().get("totalRevenue")).isNull();
	}

	@Test
	@DisplayName("운영 유형이 있으면 goalEvaluation 의 1년 매출·운영손익을 월별 매출과 같은 계산으로 채운다")
	void goalEvaluationTotalsUsePlannedRevenue() {
		twins.completeBaseline();
		when(cards.findAll(VERSION_ID)).thenReturn(List.of(cardWith(salesButterfly("0.10", 2))));
		when(versions.operatingPolicyJson(VERSION_ID)).thenReturn(MAX_REVENUE_POLICY_JSON);

		Map<String, Object> goal = preview(VERSION_NO).goalEvaluation();

		assertThat(goal.get("totalRevenue")).isEqualTo(24_400_000L);
		// 운영비 나비효과가 없으니 운영손익 = 계획 매출 − 기본 운영비(월 40만 × 12).
		assertThat(goal.get("totalOperatingResult")).isEqualTo(24_400_000L - 4_800_000L);
	}

	// ── 실패 흐름 ────────────────────────────────────────────

	@Test
	@DisplayName("Twin 버전이 없으면 409 TWIN_NOT_READY 다")
	void twinNotFoundIsConflict() {
		twins.mode(StubTwinSnapshotPort.Mode.NOT_FOUND);

		assertThatThrownBy(() -> preview(VERSION_NO))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.TWIN_NOT_READY);
	}

	@Test
	@DisplayName("Twin 서비스 장애는 503 ENGINE_UNAVAILABLE 이다")
	void twinUnavailableIsServiceUnavailable() {
		twins.mode(StubTwinSnapshotPort.Mode.UNAVAILABLE);

		assertThatThrownBy(() -> preview(VERSION_NO))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.ENGINE_UNAVAILABLE);
	}

	@Test
	@DisplayName("불완전한 카드가 있으면 계산하기 전에 422 로 막고 Twin 을 조회하지 않는다")
	void incompleteCardsAreRejectedBeforeCalculation() {
		doThrow(new BusinessException(ErrorCode.INCOMPLETE_CARD_EXISTS))
				.when(intake).rejectIfInvalidCardInputs(VERSION_ID);

		assertThatThrownBy(() -> preview(VERSION_NO))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.INCOMPLETE_CARD_EXISTS);
		assertThat(twins.fetchCount()).isZero();
	}

	// ── fixtures ────────────────────────────────────────────

	private static CardSnapshot cardWithOneTimeExpense(long amount) {
		OffsetDateTime at = OffsetDateTime.parse("2026-03-01T12:00:00+09:00");
		return CardSnapshot.builder()
				.cardId("card_preview")
				.title("보증금")
				.status("READY")
				.scheduleMode("USER_SELECTED")
				.runDurationMonths(1)
				.locked(false)
				.enabled(true)
				.effects(List.of(oneTimeExpense(amount)))
				.executionMonths(List.of(new CardSnapshot.ExecutionMonth(
						EXECUTION_MONTH, "USER_SELECTED", true, at, null, 0, at)))
				.allowedMonths(List.of())
				.build();
	}

	private static final String MAX_REVENUE_POLICY_JSON = """
			{"profileType":"MAX_REVENUE","reserveRatio":0.30,"basis":"BASELINE_NET_CASHFLOW",
			 "targetMetric":"MONTH_NET_CASHFLOW","policyVersion":"V8_20260924"}
			""";

	private static com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy maxRevenuePolicy() {
		return new com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy(
				com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy.ProfileType.MAX_REVENUE,
				new java.math.BigDecimal("0.30"), "BASELINE_NET_CASHFLOW", "MONTH_NET_CASHFLOW", "V8_20260924");
	}

	private static CardSnapshot cardWith(CardEffectSnapshot effect) {
		return cardWithOneTimeExpense(100_000L).toBuilder()
				.effects(List.of(oneTimeExpense(100_000L), effect))
				.build();
	}

	/** 매출 나비효과 — 실행 월부터 {@code months} 달 동안 기본 예상 매출의 {@code rate}. */
	private static CardEffectSnapshot salesButterfly(String rate, int months) {
		return oneTimeExpense(0L).toBuilder()
				.name("sales")
				.valueType("RATE")
				.effectRole("BUTTERFLY")
				.changeCause("SALES_VOLUME")
				.effectType("SALES_RATE")
				.unit("RATE")
				.direction("IN")
				.amount(null)
				.rate(new java.math.BigDecimal(rate))
				.rateBasis("BASELINE_REVENUE")
				.periodAnchor("FIRST_EXECUTION")
				.durationMonths(months)
				.build();
	}

	private static CardEffectSnapshot oneTimeExpense(long amount) {
		return CardEffectSnapshot.builder()
				.name("expense")
				.inputMode("DIRECT")
				.valueType("AMOUNT")
				.recurrence("NONE")
				.displayOrder(0)
				.effectSource("USER")
				.userConfirmed(true)
				.effectRole("DIRECT")
				.enabled(true)
				.valueDirection("INCREASE")
				.valueOperation("DELTA")
				.scopeType("STORE")
				.changeCause("COST_CHANGE")
				.effectType("ONE_TIME")
				.unit("AMOUNT")
				.direction("OUT")
				.amount(amount)
				.periodAnchor("EACH_EXECUTION")
				.startOffsetMonth(0)
				.durationMonths(1)
				.build();
	}
}
