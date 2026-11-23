package com.ssafy.apseogage.simulation.card.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.ssafy.apseogage.simulation.baseline.application.BaselineCalculationService;
import com.ssafy.apseogage.simulation.card.application.CardStorageService.Scope;
import com.ssafy.apseogage.simulation.card.application.EphemeralPlanPreview;
import com.ssafy.apseogage.simulation.card.application.EphemeralPlanPreview.Result;
import com.ssafy.apseogage.simulation.card.application.ScenarioPreviewService;
import com.ssafy.apseogage.simulation.card.domain.CardInputValidator;
import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardSnapshotRepository;
import com.ssafy.apseogage.simulation.card.infrastructure.StaticCardPresetCatalog;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake;
import com.ssafy.apseogage.simulation.run.support.StubTwinSnapshotPort;
import com.ssafy.apseogage.simulation.scenario.infrastructure.JdbcScenarioVersionRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * 챗봇 가정 계산(Spec 2026-09-26 §E)의 숫자는 <b>같은 카드를 화면에서 저장하고 미리보기(CARD-08)한 숫자와 같다</b>.
 *
 * <p>비교 대상 카드는 화면이 보내는 공개 요청({@link CardCreateRequest}, {@code editorInput.cardCreateInput} 과
 * 같은 값 + 타임라인 승인 때 확정하는 {@code durationMonths})을 저장 어휘로 바꿔 만든다 — 가정 계산이 쓰는
 * 카드 조립 코드와 <b>다른 길</b>이다. 두 길이 같은 12개월을 내면 챗봇 그래프와 시뮬레이션 화면이 갈리지 않는다.
 *
 * <p>Engine 계산은 진짜다. Twin 은 결정론 고정값({@link StubTwinSnapshotPort}, 2026-03 ~ 2027-02).
 */
class EphemeralPlanPreviewParityTest {

	private static final Scope SCOPE = new Scope(7L, 77L, 42L);
	private static final long TWIN_VERSION = 18L;
	private static final long VERSION_ID = 100L;
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final StubTwinSnapshotPort twins = new StubTwinSnapshotPort();
	private final BaselineCalculationService baselines = mock(BaselineCalculationService.class);
	private final JdbcScenarioVersionRepository versions = mock(JdbcScenarioVersionRepository.class);
	private final JdbcCardSnapshotRepository cards = mock(JdbcCardSnapshotRepository.class);

	private EphemeralPlanPreview whatIf;
	private ScenarioPreviewService preview;

	@BeforeEach
	void setUp() {
		twins.reset();
		twins.completeBaseline();
		Map<String, Object> baseline = new HashMap<>();
		baseline.put("minimumReserveAmount", 500_000L);
		when(baselines.result(77L, 42L, TWIN_VERSION)).thenReturn(baseline);
		when(versions.current(anyLong(), anyLong(), anyString(), anyBoolean()))
				.thenReturn(new JdbcScenarioVersionRepository.Version(1L, VERSION_ID, 1L, "DRAFT"));
		when(versions.operatingPolicyJson(VERSION_ID)).thenReturn(null);

		whatIf = new EphemeralPlanPreview(new StaticCardPresetCatalog(), twins, baselines);
		@SuppressWarnings("unchecked")
		ObjectProvider<com.ssafy.apseogage.simulation.ai.chat.application.TwinBasisPort> twinBasis =
				mock(ObjectProvider.class);
		preview = new ScenarioPreviewService(versions, cards, twins, twinBasis, mock(SimulationJobIntake.class),
				new ObjectMapper(), Clock.fixed(Instant.parse("2026-03-02T02:00:00Z"), ZoneId.of("Asia/Seoul")));
	}

	/** 화면이 저장하는 카드 — 공개 요청 → 저장 어휘 변환을 그대로 거친다. */
	private static CardSnapshot storedLikeTheEditor(String presetId, String actionType, String title,
			String effectType, long amount, String startMonth, int duration) {
		return storedLikeTheEditor("card_saved", presetId, actionType, title, effectType, amount, startMonth, duration);
	}

	private static CardSnapshot storedLikeTheEditor(String cardId, String presetId, String actionType, String title,
			String effectType, long amount, String startMonth, int duration) {
		JsonNode lumpSum = "ONE_TIME_EXPENSE".equals(effectType)
				? JSON.readTree("{\"mode\":\"LUMP_SUM\",\"installmentMonths\":1,\"upfrontRate\":0}") : null;
		CardEffectPayload effect = new CardEffectPayload(null, "DIRECT", effectType, true, "DIRECT",
				BigDecimal.valueOf(amount), "KRW", null, null, "INCREASE", "DELTA", null,
				new CardEffectPayload.ScopePayload("STORE", null), "USER_ESTIMATE", null, "EACH_EXECUTION", 0,
				duration, effectType.startsWith("RECURRING_") ? "MONTHLY" : "NONE", lumpSum, "USER_INPUT", true);
		CardCreateRequest request = new CardCreateRequest("DECISION", actionType, presetId, title, List.of(effect),
				"USER_SELECTED", List.of(startMonth), List.of(), duration, false);
		CardSnapshot card = request.toDomain(OffsetDateTime.parse("2026-03-02T11:00:00+09:00"));
		return CardInputValidator.prepare(card.toBuilder().cardId(cardId).build());
	}

	private ScenarioPreviewService.Preview previewOf(CardSnapshot... stored) {
		when(cards.findAll(VERSION_ID)).thenReturn(List.of(stored));
		return preview.preview(SCOPE, "scn_x", TWIN_VERSION, null, 1L, List.of(), "req-1");
	}

	private static void assertSameNumbers(Result result, ScenarioPreviewService.Preview saved) {
		assertThat(result.status()).isEqualTo(EphemeralPlanPreview.Status.COMPUTED);
		assertThat(result.plan())
				.containsExactlyElementsOf(saved.monthly().stream().map(ScenarioPreviewService.Month::endingBalance).toList());
		assertThat(result.months().stream().map(YearMonth::toString).toList())
				.containsExactlyElementsOf(saved.monthly().stream().map(ScenarioPreviewService.Month::month).toList());
		assertThat(result.planRisk().minimumBalance()).isEqualTo(saved.summary().minimumBalance());
		assertThat(result.planRisk().endingBalance()).isEqualTo(saved.summary().endingBalance());
		// 미리보기의 "기준 미래 대비" 와 가정 계산의 두 선 차이가 같다 — 기준 미래도 같다는 뜻이다.
		assertThat(result.planRisk().minimumBalance() - result.baselineRisk().minimumBalance())
				.isEqualTo(saved.diffFromBaseline().minimumBalance());
		assertThat(result.planRisk().endingBalance() - result.baselineRisk().endingBalance())
				.isEqualTo(saved.diffFromBaseline().endingBalance());
	}

	@Test
	@DisplayName("매달 나가는 카드(알바 채용 월 120만원, 5월부터 6개월)는 저장·미리보기한 숫자와 원 단위까지 같다")
	void recurringExpenseMatchesSavedPreview() {
		EphemeralPlanPreview.PresetShape preset = whatIf.preset("hire-part-timer").orElseThrow();

		Result result = whatIf.compute(SCOPE, TWIN_VERSION, "hire-part-timer", preset.title(), preset.shape(),
				1_200_000L, YearMonth.of(2026, 5), 6, "req-1");

		assertSameNumbers(result, previewOf(storedLikeTheEditor("hire-part-timer", "EMPLOYEE_HIRING", "알바 채용",
				"RECURRING_EXPENSE", 1_200_000L, "2026-05", 6)));
		// 카드가 실제로 반영됐다 — 두 선이 같으면 비교가 의미 없다.
		assertThat(result.plan()).isNotEqualTo(result.baseline());
		assertThat(result.plan().get(1)).isEqualTo(result.baseline().get(1));
		assertThat(result.baseline().get(2) - result.plan().get(2)).isEqualTo(1_200_000L);
		assertThat(result.reserve()).isEqualTo(500_000L);
		assertThat(result.durationAssumed()).isFalse();
		// 1 질문 = 1 Twin Snapshot. 두 선이 같은 Snapshot 을 본다 (위 미리보기 호출 1회 포함).
		assertThat(twins.fetchCount()).isEqualTo(2);
	}

	@Test
	@DisplayName("한 번 나가는 카드(커피머신 500만원, 6월)도 같다")
	void oneTimeExpenseMatchesSavedPreview() {
		EphemeralPlanPreview.PresetShape preset = whatIf.preset("buy-coffee-machine").orElseThrow();

		Result result = whatIf.compute(SCOPE, TWIN_VERSION, "buy-coffee-machine", preset.title(), preset.shape(),
				5_000_000L, YearMonth.of(2026, 6), null, "req-1");

		assertSameNumbers(result, previewOf(storedLikeTheEditor("buy-coffee-machine", "EQUIPMENT_PURCHASE",
				"커피머신 구매", "ONE_TIME_EXPENSE", 5_000_000L, "2026-06", 1)));
	}

	@Test
	@DisplayName("기간을 말하지 않은 반복 카드는 12개월 범위 끝까지로 계산하고 그 사실을 표시한다")
	void unsaidDurationRunsToTheEndOfTheHorizon() {
		EphemeralPlanPreview.PresetShape preset = whatIf.preset("hire-part-timer").orElseThrow();

		Result result = whatIf.compute(SCOPE, TWIN_VERSION, "hire-part-timer", preset.title(), preset.shape(),
				1_200_000L, YearMonth.of(2026, 5), null, "req-1");

		assertThat(result.durationAssumed()).isTrue();
		assertThat(result.durationMonths()).isEqualTo(10); // 2026-05 ~ 2027-02
		assertSameNumbers(result, previewOf(storedLikeTheEditor("hire-part-timer", "EMPLOYEE_HIRING", "알바 채용",
				"RECURRING_EXPENSE", 1_200_000L, "2026-05", 10)));
	}

	@Test
	@DisplayName("여러 장 함께(알바 월 120만원 5월부터 6개월 + 커피머신 500만원 6월)는 화면에 두 카드를 저장·미리보기한 숫자와 같다")
	void twoCardsTogetherMatchSavedPreviewOfBoth() {
		EphemeralPlanPreview.PresetShape partTimer = whatIf.preset("hire-part-timer").orElseThrow();
		EphemeralPlanPreview.PresetShape coffee = whatIf.preset("buy-coffee-machine").orElseThrow();
		EphemeralPlanPreview.Snapshot snapshot = whatIf.snapshot(SCOPE, TWIN_VERSION, "req-1");

		Result together = whatIf.compute(snapshot, List.of(
				new EphemeralPlanPreview.PlanCard("hire-part-timer", partTimer.title(), partTimer.shape(), 1_200_000L,
						YearMonth.of(2026, 5), 6),
				new EphemeralPlanPreview.PlanCard("buy-coffee-machine", coffee.title(), coffee.shape(), 5_000_000L,
						YearMonth.of(2026, 6), null)));

		assertSameNumbers(together, previewOf(
				storedLikeTheEditor("card_1", "hire-part-timer", "EMPLOYEE_HIRING", "알바 채용", "RECURRING_EXPENSE",
						1_200_000L, "2026-05", 6),
				storedLikeTheEditor("card_2", "buy-coffee-machine", "EQUIPMENT_PURCHASE", "커피머신 구매",
						"ONE_TIME_EXPENSE", 5_000_000L, "2026-06", 1)));
		// 두 카드가 다 반영됐다 — 한 장만 계산한 것과 다르다.
		Result partTimerOnly = whatIf.compute(snapshot, "hire-part-timer", partTimer.title(), partTimer.shape(),
				1_200_000L, YearMonth.of(2026, 5), 6);
		assertThat(together.plan()).isNotEqualTo(partTimerOnly.plan());
		assertThat(together.baseline()).isEqualTo(partTimerOnly.baseline());
		assertThat(together.cards()).containsExactly(new EphemeralPlanPreview.Placed(6, false),
				new EphemeralPlanPreview.Placed(1, false));
	}

	@Test
	@DisplayName("한 장 계산은 여러 장 계산의 특수 경우다 — 같은 Snapshot 에서 결과가 원 단위까지 같다")
	void singleCardIsTheOneElementCase() {
		EphemeralPlanPreview.PresetShape preset = whatIf.preset("hire-part-timer").orElseThrow();
		EphemeralPlanPreview.Snapshot snapshot = whatIf.snapshot(SCOPE, TWIN_VERSION, "req-1");

		Result single = whatIf.compute(snapshot, "hire-part-timer", preset.title(), preset.shape(), 1_200_000L,
				YearMonth.of(2026, 5), null);
		Result list = whatIf.compute(snapshot, List.of(new EphemeralPlanPreview.PlanCard("hire-part-timer",
				preset.title(), preset.shape(), 1_200_000L, YearMonth.of(2026, 5), null)));

		assertThat(list).isEqualTo(single);
		assertThat(single.durationMonths()).isEqualTo(10);
		assertThat(single.durationAssumed()).isTrue();
		assertThat(single.cards()).containsExactly(new EphemeralPlanPreview.Placed(10, true));
	}

	@Test
	@DisplayName("여러 장 중 하나라도 기간 밖이면 전체를 계산하지 않는다")
	void oneOutOfRangeStopsAll() {
		EphemeralPlanPreview.PresetShape preset = whatIf.preset("hire-part-timer").orElseThrow();
		Result result = whatIf.compute(whatIf.snapshot(SCOPE, TWIN_VERSION, "req-1"), List.of(
				new EphemeralPlanPreview.PlanCard("hire-part-timer", preset.title(), preset.shape(), 1_200_000L,
						YearMonth.of(2026, 5), null),
				new EphemeralPlanPreview.PlanCard(null, "장비 렌탈", preset.shape(), 300_000L,
						YearMonth.of(2027, 3), null)));

		assertThat(result.status()).isEqualTo(EphemeralPlanPreview.Status.OUT_OF_RANGE);
		assertThat(result.plan()).isEmpty();
	}

	@Test
	@DisplayName("같은 입력을 두 번 계산하면 원 단위까지 같다 (NFR-001)")
	void deterministic() {
		EphemeralPlanPreview.PresetShape preset = whatIf.preset("hire-part-timer").orElseThrow();
		Result first = whatIf.compute(SCOPE, TWIN_VERSION, "hire-part-timer", preset.title(), preset.shape(),
				1_200_000L, YearMonth.of(2026, 5), 6, "req-1");
		Result second = whatIf.compute(SCOPE, TWIN_VERSION, "hire-part-timer", preset.title(), preset.shape(),
				1_200_000L, YearMonth.of(2026, 5), 6, "req-2");

		assertThat(second).isEqualTo(first);
	}

	@Test
	@DisplayName("시작 월이 기준 12개월 밖이면 계산하지 않는다")
	void outOfRange() {
		EphemeralPlanPreview.PresetShape preset = whatIf.preset("hire-part-timer").orElseThrow();

		Result result = whatIf.compute(SCOPE, TWIN_VERSION, "hire-part-timer", preset.title(), preset.shape(),
				1_200_000L, YearMonth.of(2027, 3), null, "req-1");

		assertThat(result.status()).isEqualTo(EphemeralPlanPreview.Status.OUT_OF_RANGE);
		assertThat(result.baseMonth()).isEqualTo(YearMonth.of(2026, 3));
		assertThat(result.plan()).isEmpty();
	}

	@Test
	@DisplayName("비율 카드(가격 인상)는 금액으로 계산할 수 없어 모양이 없다")
	void ratePresetsHaveNoAmountShape() {
		assertThat(whatIf.preset("raise-price").orElseThrow().shape()).isNull();
		assertThat(whatIf.preset("no-such-preset")).isEmpty();
		assertThat(EphemeralPlanPreview.amountPresets())
				.extracting(EphemeralPlanPreview.PresetShape::presetId)
				.contains("hire-part-timer", "buy-coffee-machine", "renegotiate-rent")
				.doesNotContain("raise-price", "settlement-delay");
	}

	@Test
	@DisplayName("기준 미래의 최소 유지 잔액을 모르면 0원으로 채우지 않고 비워 둔다")
	void unknownReserveStaysNull() {
		when(baselines.result(77L, 42L, TWIN_VERSION)).thenReturn(new HashMap<>());
		EphemeralPlanPreview.PresetShape preset = whatIf.preset("hire-part-timer").orElseThrow();

		Result result = whatIf.compute(SCOPE, TWIN_VERSION, "hire-part-timer", preset.title(), preset.shape(),
				1_200_000L, YearMonth.of(2026, 5), 6, "req-1");

		assertThat(result.reserve()).isNull();
		assertThat(result.planRisk().firstReserveBreachMonth()).isNull();
	}
}
