package com.ssafy.apseogage.simulation.card;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.card.application.CardPresetService;
import com.ssafy.apseogage.simulation.card.domain.CardPreset;
import com.ssafy.apseogage.simulation.card.domain.PresetInput;
import com.ssafy.apseogage.simulation.card.domain.PresetInputValidator;
import com.ssafy.apseogage.simulation.card.domain.PresetSelection;
import com.ssafy.apseogage.simulation.card.infrastructure.StaticCardPresetCatalog;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PresetInputValidatorTest {

	private CardPresetService service;
	private PresetInputValidator validator;

	@BeforeEach
	void setUp() {
		StaticCardPresetCatalog catalog = new StaticCardPresetCatalog();
		service = new CardPresetService(catalog);
		validator = new PresetInputValidator(catalog);
	}

	@Test
	@DisplayName("빠진 금액과 명시적 0원을 구분하고 정수 원 값을 그대로 보존한다")
	void distinguishesMissingFromExplicitZeroAndRoundTripsWon() {
		PresetSelection empty = service.select("hire-staff");
		assertThat(validator.validate(empty).missingFields()).contains("inputs.direct.value");

		PresetSelection zero = completeInteger(empty, 0L);
		assertThat(validator.validate(zero).resolved()).isTrue();
		assertThat(zero.input("direct").integerValue()).isZero();

		PresetSelection amount = completeInteger(empty, 15_000L);
		assertThat(validator.validate(amount).resolved()).isTrue();
		assertThat(amount.input("direct").integerValue()).isEqualTo(15_000L);
	}

	@Test
	@DisplayName("비율은 BigDecimal 정밀도와 매출·운영비 분모 및 증감 방향을 독립 보존한다")
	void preservesRateDirectionAndBasisWithoutReclassification() {
		PresetInput revenueIncrease = completeRate(input(
				"revenue", CardPreset.EffectMeaning.REVENUE_RATE_CHANGE,
				CardPreset.Direction.INCREASE, CardPreset.RateBasis.BASELINE_REVENUE), "0.10");
		PresetInput expenseDecrease = completeRate(input(
				"expense", CardPreset.EffectMeaning.EXPENSE_RATE_CHANGE,
				CardPreset.Direction.DECREASE, CardPreset.RateBasis.BASELINE_OPERATING_EXPENSE), "0.10");
		PresetSelection custom = service.custom("명시 효과", List.of(revenueIncrease, expenseDecrease));

		assertThat(validator.validate(custom).resolved()).isTrue();
		assertThat(custom.input("revenue").rateValue()).isEqualByComparingTo(new BigDecimal("0.10"));
		assertThat(custom.input("revenue").rateBasis()).isEqualTo(CardPreset.RateBasis.BASELINE_REVENUE);
		assertThat(custom.input("expense").effectMeaning()).isEqualTo(CardPreset.EffectMeaning.EXPENSE_RATE_CHANGE);
		assertThat(custom.input("expense").direction()).isEqualTo(CardPreset.Direction.DECREASE);
		assertThat(custom.input("expense").rateBasis())
				.isEqualTo(CardPreset.RateBasis.BASELINE_OPERATING_EXPENSE);

		CardPreset.InputDefinition rentReduction = service.select("renegotiate-rent")
				.preset().directInputDefinition();
		assertThat(rentReduction.effectMeaning()).isEqualTo(CardPreset.EffectMeaning.RECURRING_EXPENSE);
		assertThat(rentReduction.direction()).isEqualTo(CardPreset.Direction.DECREASE);
		assertThat(rentReduction.rateBasis()).isNull();
	}

	@Test
	@DisplayName("DAY 입력은 KRW 필드 없이 일수 정수만으로 완성된다")
	void dayInputNeverRequiresKrwAmount() {
		PresetInput day = new PresetInput(
				"delay-days", true,
				CardPreset.EffectRole.DIRECT,
				CardPreset.EffectMeaning.SETTLEMENT_DELAY,
				CardPreset.ValueUnit.DAY,
				CardPreset.AmountMeaning.PER_EXECUTION,
				3L, null, null,
				CardPreset.Direction.NONE,
				PresetInput.Source.USER, true, new PresetInput.Period(0, 1));
		PresetSelection custom = service.custom("정산일 직접 지정", List.of(day));

		assertThat(validator.validate(custom).resolved()).isTrue();
		assertThat(custom.input("delay-days").integerValue()).isEqualTo(3L);
		assertThat(custom.input("delay-days").rateValue()).isNull();
	}

	@Test
	@DisplayName("비활성 효과는 값을 보존하되 미완성·수치 오류로 선택을 막지 않는다")
	void disabledInputPreservesValueWithoutBlockingEnabledCompleteEffects() {
		PresetSelection selected = completeInteger(service.select("hire-staff"), 15_000L);
		PresetInput disabled = selected.input("revenue-rate")
				.withRateValue(new BigDecimal("-0.1234567"));
		PresetSelection edited = selected.withInput(disabled);

		assertThat(edited.input("revenue-rate").enabled()).isFalse();
		assertThat(edited.input("revenue-rate").rateValue()).isEqualByComparingTo("-0.1234567");
		assertThat(validator.validate(edited).resolved()).isTrue();
	}

	@Test
	@DisplayName("필수 직접 입력은 비활성화해도 완성으로 우회할 수 없다")
	void requiredInputCannotBeDisabledToBypassValidation() {
		PresetSelection selected = service.select("hire-staff");
		PresetSelection disabled = selected.withInput(selected.input("direct").withEnabled(false));

		PresetInputValidator.ValidationResult result = validator.validate(disabled);

		assertThat(result.invalidFields()).contains("inputs.direct.enabled");
		assertThat(result.resolved()).isFalse();
	}

	@Test
	@DisplayName("활성화한 효과의 값·출처·확인·기간이 빠지면 완성으로 판정하지 않는다")
	void enabledIncompleteInputBlocksResolution() {
		PresetSelection selected = completeInteger(service.select("hire-staff"), 15_000L);
		PresetSelection enabled = selected.withInput(selected.input("revenue-rate").withEnabled(true));

		PresetInputValidator.ValidationResult result = validator.validate(enabled);

		assertThat(result.resolved()).isFalse();
		assertThat(result.missingFields()).contains(
				"inputs.revenue-rate.value",
				"inputs.revenue-rate.source",
				"inputs.revenue-rate.confirmation",
				"inputs.revenue-rate.period");
	}

	@Test
	@DisplayName("음수·과도한 비율 정밀도·정수 단위의 소수 입력을 각각 거부한다")
	void rejectsNegativeOverpreciseAndFractionalIntegerValues() {
		PresetInput negative = completeInteger(input(
				"negative", CardPreset.EffectMeaning.ONE_TIME_EXPENSE,
				CardPreset.ValueUnit.KRW, CardPreset.AmountMeaning.TOTAL), -1L);
		PresetInput overprecise = completeRate(input(
				"precise", CardPreset.EffectMeaning.REVENUE_RATE_CHANGE,
				CardPreset.Direction.INCREASE, CardPreset.RateBasis.BASELINE_REVENUE), "0.1234567");
		PresetInput fractionalWon = new PresetInput(
				"fractional", true,
				CardPreset.EffectRole.DIRECT,
				CardPreset.EffectMeaning.ONE_TIME_EXPENSE,
				CardPreset.ValueUnit.KRW,
				CardPreset.AmountMeaning.TOTAL,
				null, new BigDecimal("15.5"), null,
				CardPreset.Direction.INCREASE,
				PresetInput.Source.USER, true, new PresetInput.Period(0, 1));

		PresetInputValidator.ValidationResult result = validator.validate(
				service.custom("잘못된 수치", List.of(negative, overprecise, fractionalWon)));

		assertThat(result.invalidFields()).contains(
				"inputs.negative.value",
				"inputs.precise.value",
				"inputs.fractional.value");
		assertThat(result.resolved()).isFalse();
	}

	@Test
	@DisplayName("기간 시작 offset의 미입력과 명시적 0을 구분한다")
	void distinguishesMissingPeriodOffsetFromZero() {
		PresetSelection selected = service.select("hire-staff");
		PresetInput direct = selected.input("direct")
				.withIntegerValue(15_000L)
				.withSource(PresetInput.Source.USER)
				.withConfirmed(true)
				.withPeriod(new PresetInput.Period(null, 1));

		PresetSelection missingOffset = selected.withInput(direct);
		assertThat(validator.validate(missingOffset).missingFields())
				.contains("inputs.direct.period.startOffsetMonths");

		PresetSelection zeroOffset = missingOffset.withInput(
				missingOffset.input("direct").withPeriod(new PresetInput.Period(0, 1)));
		assertThat(validator.validate(zeroOffset).resolved()).isTrue();
		assertThat(zeroOffset.input("direct").period().startOffsetMonths()).isZero();
	}

	@Test
	@DisplayName("출처와 사용자 확인의 미입력을 별도 필드로 보고한다")
	void reportsMissingSourceAndConfirmationSeparately() {
		PresetSelection selected = service.select("hire-staff");
		PresetInput direct = selected.input("direct")
				.withIntegerValue(15_000L)
				.withPeriod(new PresetInput.Period(0, 1));

		assertThat(validator.validate(selected.withInput(direct)).missingFields())
				.contains("inputs.direct.source", "inputs.direct.confirmation");
	}

	@Test
	@DisplayName("입력이 정의의 단위·효과·분모를 바꾸면 일치하지 않는 정의로 거부한다")
	void rejectsInputThatReplacesItsDefinition() {
		PresetSelection selected = service.select("hire-staff");
		PresetInput original = selected.input("direct");
		PresetInput replacement = new PresetInput(
				original.inputId(), true,
				CardPreset.EffectRole.DIRECT,
				CardPreset.EffectMeaning.REVENUE_RATE_CHANGE,
				CardPreset.ValueUnit.RATE,
				CardPreset.AmountMeaning.TOTAL,
				null, new BigDecimal("0.10"), CardPreset.RateBasis.BASELINE_REVENUE,
				CardPreset.Direction.INCREASE,
				PresetInput.Source.USER, true, new PresetInput.Period(0, 1));

		PresetInputValidator.ValidationResult result = validator.validate(selected.withInput(replacement));

		assertThat(result.invalidFields()).contains(
				"inputs.direct.effectMeaning",
				"inputs.direct.unit",
				"inputs.direct.amountMeaning",
				"inputs.direct.rateBasis");
		assertThat(result.resolved()).isFalse();
	}

	@Test
	@DisplayName("미합의 프리셋의 검토 사유는 값 수정이나 정의 교체 시도 뒤에도 남는다")
	void unresolvedPresetReviewCannotBeClearedByCallerInput() {
		PresetSelection selected = service.select("settlement-delay");
		PresetSelection numericEdit = selected.withInput(selected.input("direct")
				.withIntegerValue(15_000L)
				.withSource(PresetInput.Source.USER)
				.withConfirmed(true)
				.withPeriod(new PresetInput.Period(0, 1)));
		assertThat(validator.validate(numericEdit).reviewReasons()).isNotEmpty();

		PresetInput replacement = new PresetInput(
				"direct", true,
				CardPreset.EffectRole.DIRECT,
				CardPreset.EffectMeaning.ONE_TIME_EXPENSE,
				CardPreset.ValueUnit.KRW,
				CardPreset.AmountMeaning.MONTHLY,
				15_000L, null, null,
				CardPreset.Direction.INCREASE,
				PresetInput.Source.USER, true, new PresetInput.Period(0, 1));

		PresetInputValidator.ValidationResult result = validator.validate(selected.withInput(replacement));

		assertThat(result.reviewReasons()).isNotEmpty();
		assertThat(result.invalidFields()).contains("inputs.direct.effectMeaning", "inputs.direct.amountMeaning");
		assertThat(result.resolved()).isFalse();
	}

	@Test
	@DisplayName("카탈로그 프리셋 정의 전체를 바꿔도 원본 검토 사유를 우회할 수 없다")
	void replacementPresetDefinitionCannotClearCanonicalReview() {
		// 아직 매핑이 합의되지 않은 프리셋을 쓴다. run-ads 는 2026-09-22 에 입력 기준이
		// 확정돼(Spec 2026-09-22-card-input-and-preview §C) 더 이상 검토 사유가 없다.
		// 아래 위조 정의(원 단위 월 반복)는 정산 지연의 정본(일 단위)과 달라야 의미가 있다.
		PresetSelection selected = service.select("settlement-delay");
		CardPreset original = selected.preset();
		CardPreset.InputDefinition forgedDirect = new CardPreset.InputDefinition(
				"direct", CardPreset.EffectRole.DIRECT,
				CardPreset.EffectMeaning.RECURRING_EXPENSE, CardPreset.ValueUnit.KRW,
				CardPreset.AmountMeaning.MONTHLY, CardPreset.Direction.INCREASE,
				null, true, true);
		CardPreset forgedPreset = new CardPreset(
				original.presetId(), original.title(), original.icon(), original.category(), original.kind(),
				forgedDirect, original.effectDefinitions(), original.scheduleConstraints(),
				original.relatedPresetIds(), original.conflictPresetIds(), original.guidance(), List.of());
		PresetInput forgedInput = completeInteger(PresetInput.empty(forgedDirect), 15_000L);
		PresetSelection forged = new PresetSelection(forgedPreset, selected.inputs().stream()
				.map(input -> input.inputId().equals("direct") ? forgedInput : input)
				.toList());

		PresetInputValidator.ValidationResult result = validator.validate(forged);

		assertThat(result.invalidFields()).contains("preset.definition");
		assertThat(result.reviewReasons()).isNotEmpty();
		assertThat(result.resolved()).isFalse();
	}

	@Test
	@DisplayName("사용자 정의의 알 수 없는 효과 의미는 검토 상태로 남고 완성되지 않는다")
	void customUnknownEffectRemainsUnderReview() {
		PresetInput unknown = new PresetInput(
				"unknown", true,
				CardPreset.EffectRole.DIRECT,
				CardPreset.EffectMeaning.UNRESOLVED,
				CardPreset.ValueUnit.KRW,
				CardPreset.AmountMeaning.TOTAL,
				15_000L, null, null,
				CardPreset.Direction.INCREASE,
				PresetInput.Source.USER, true, new PresetInput.Period(0, 1));

		PresetInputValidator.ValidationResult result = validator.validate(service.custom("직접 입력", List.of(unknown)));

		assertThat(result.reviewReasons()).contains("inputs.unknown.effectMeaning is unresolved");
		assertThat(result.resolved()).isFalse();
	}

	@Test
	@DisplayName("사용자 정의 효과는 단위뿐 아니라 금액 의미와 방향까지 지원되는 조합이어야 한다")
	void customMappingRequiresACompleteSupportedTuple() {
		PresetInput wrongDelay = new PresetInput(
				"delay", true, CardPreset.EffectRole.DIRECT,
				CardPreset.EffectMeaning.SETTLEMENT_DELAY, CardPreset.ValueUnit.DAY,
				CardPreset.AmountMeaning.TOTAL, 3L, null, null,
				CardPreset.Direction.INCREASE, PresetInput.Source.USER, true,
				new PresetInput.Period(0, 1));
		PresetInput wrongExpenseDirection = new PresetInput(
				"expense", true, CardPreset.EffectRole.BUTTERFLY,
				CardPreset.EffectMeaning.ONE_TIME_EXPENSE, CardPreset.ValueUnit.KRW,
				CardPreset.AmountMeaning.TOTAL, 15_000L, null, null,
				CardPreset.Direction.NONE, PresetInput.Source.USER, true,
				new PresetInput.Period(0, 1));

		PresetInputValidator.ValidationResult result = validator.validate(
				service.custom("미지원 조합", List.of(wrongDelay, wrongExpenseDirection)));

		assertThat(result.reviewReasons()).contains(
				"inputs.delay.definition requires review",
				"inputs.expense.definition requires review");
		assertThat(result.resolved()).isFalse();
	}

	@Test
	@DisplayName("합의된 일회 총액과 정산 지연 조합은 사용자 정의 입력에서도 보존된다")
	void customMappingAcceptsSupportedMoneyAndDelayTuples() {
		PresetInput expense = completeInteger(input(
				"expense", CardPreset.EffectMeaning.ONE_TIME_EXPENSE,
				CardPreset.ValueUnit.KRW, CardPreset.AmountMeaning.TOTAL), 15_000L);
		PresetInput delay = new PresetInput(
				"delay", true, CardPreset.EffectRole.BUTTERFLY,
				CardPreset.EffectMeaning.SETTLEMENT_DELAY, CardPreset.ValueUnit.DAY,
				CardPreset.AmountMeaning.PER_EXECUTION, 3L, null, null,
				CardPreset.Direction.NONE, PresetInput.Source.USER, true,
				new PresetInput.Period(0, 1));

		PresetSelection custom = service.custom("지원 조합", List.of(expense, delay));

		assertThat(validator.validate(custom).resolved()).isTrue();
		assertThat(custom.input("expense").amountMeaning()).isEqualTo(CardPreset.AmountMeaning.TOTAL);
		assertThat(custom.input("delay").direction()).isEqualTo(CardPreset.Direction.NONE);
	}

	@Test
	@DisplayName("선택 비용 항목 분모는 운영비 분모로 축소하지 않고 참조 확인 전 검토 상태로 둔다")
	void selectedCostItemBasisIsPreservedButRequiresReview() {
		CardPreset.RateBasis selectedCostItem = CardPreset.RateBasis.valueOf("BASELINE_COST_ITEM");
		PresetInput expenseRate = completeRate(input(
				"selected-cost", CardPreset.EffectMeaning.EXPENSE_RATE_CHANGE,
				CardPreset.Direction.DECREASE, selectedCostItem), "0.10");

		PresetSelection custom = service.custom("선택 비용 절감", List.of(expenseRate));
		PresetInputValidator.ValidationResult result = validator.validate(custom);

		assertThat(custom.input("selected-cost").rateBasis()).isEqualTo(selectedCostItem);
		assertThat(result.reviewReasons()).contains("inputs.selected-cost.definition requires review");
		assertThat(result.resolved()).isFalse();
	}

	@Test
	@DisplayName("나비효과 비율만 60퍼센트 경계를 적용하고 직접 비율에는 확대 적용하지 않는다")
	void butterflyRateHasRoleSpecificSixtyPercentLimit() {
		PresetInput atLimit = completeRate(input(
				"at-limit", CardPreset.EffectMeaning.REVENUE_RATE_CHANGE,
				CardPreset.Direction.INCREASE, CardPreset.RateBasis.BASELINE_REVENUE), "0.60");
		PresetInput aboveLimit = completeRate(input(
				"above-limit", CardPreset.EffectMeaning.REVENUE_RATE_CHANGE,
				CardPreset.Direction.INCREASE, CardPreset.RateBasis.BASELINE_REVENUE), "0.61");
		PresetInput directAboveLimit = new PresetInput(
				"direct-above-limit", true, CardPreset.EffectRole.DIRECT,
				CardPreset.EffectMeaning.REVENUE_RATE_CHANGE, CardPreset.ValueUnit.RATE,
				CardPreset.AmountMeaning.MONTHLY, null, new BigDecimal("0.61"),
				CardPreset.RateBasis.BASELINE_REVENUE, CardPreset.Direction.DECREASE,
				PresetInput.Source.USER, true, new PresetInput.Period(0, 1));

		assertThat(validator.validate(service.custom("경계값", List.of(atLimit))).resolved()).isTrue();
		assertThat(validator.validate(service.custom("직접 비율", List.of(directAboveLimit))).resolved()).isTrue();
		assertThat(validator.validate(service.custom("초과값", List.of(aboveLimit))).invalidFields())
				.contains("inputs.above-limit.value");
	}

	@Test
	@DisplayName("활성 사용자 정의 입력의 단위가 없으면 예외 대신 구조화된 미입력으로 보고한다")
	void customInputWithMissingUnitReturnsValidationResult() {
		PresetInput missingUnit = new PresetInput(
				"missing-unit", true, CardPreset.EffectRole.DIRECT,
				CardPreset.EffectMeaning.ONE_TIME_EXPENSE, null,
				CardPreset.AmountMeaning.TOTAL, 15_000L, null, null,
				CardPreset.Direction.INCREASE, PresetInput.Source.USER, true,
				new PresetInput.Period(0, 1));

		PresetInputValidator.ValidationResult result = validator.validate(
				service.custom("단위 미입력", List.of(missingUnit)));

		assertThat(result.missingFields()).contains("inputs.missing-unit.unit");
		assertThat(result.reviewReasons()).contains("inputs.missing-unit.definition requires review");
		assertThat(result.resolved()).isFalse();
	}

	@Test
	@DisplayName("사용자 정의 프리셋도 자체 mappingResolved 표시로 미지원 조합을 우회할 수 없다")
	void replacementCustomDefinitionCannotAssertUnsupportedMappingIsResolved() {
		CardPreset.InputDefinition forgedDefinition = new CardPreset.InputDefinition(
				"delay", CardPreset.EffectRole.DIRECT,
				CardPreset.EffectMeaning.SETTLEMENT_DELAY, CardPreset.ValueUnit.DAY,
				CardPreset.AmountMeaning.TOTAL, CardPreset.Direction.INCREASE,
				null, true, true);
		CardPreset template = service.select("settlement-delay").preset();
		CardPreset forgedCustom = new CardPreset(
				null, "조작된 직접 입력", null, null, CardPreset.Kind.DECISION,
				forgedDefinition, List.of(), template.scheduleConstraints(),
				List.of(), List.of(),
				new CardPreset.Guidance("사용자 입력", CardPreset.GuidanceProvenance.USER, List.of()),
				List.of());
		PresetInput matchingInput = new PresetInput(
				"delay", true, CardPreset.EffectRole.DIRECT,
				CardPreset.EffectMeaning.SETTLEMENT_DELAY, CardPreset.ValueUnit.DAY,
				CardPreset.AmountMeaning.TOTAL, 3L, null, null,
				CardPreset.Direction.INCREASE, PresetInput.Source.USER, true,
				new PresetInput.Period(0, 1));

		PresetInputValidator.ValidationResult result = validator.validate(
				new PresetSelection(forgedCustom, List.of(matchingInput)));

		assertThat(result.reviewReasons()).contains("inputs.delay.definition requires review");
		assertThat(result.resolved()).isFalse();
	}

	@Test
	@DisplayName("매출 급감은 비용 증가가 아니라 기준 매출 감소율 정의다")
	void revenueDropMappingKeepsRevenueDecreaseSemantics() {
		CardPreset.InputDefinition definition = service.select("revenue-drop").preset().directInputDefinition();

		assertThat(definition.effectMeaning()).isEqualTo(CardPreset.EffectMeaning.REVENUE_RATE_CHANGE);
		assertThat(definition.direction()).isEqualTo(CardPreset.Direction.DECREASE);
		assertThat(definition.unit()).isEqualTo(CardPreset.ValueUnit.RATE);
		assertThat(definition.rateBasis()).isEqualTo(CardPreset.RateBasis.BASELINE_REVENUE);
	}

	@Test
	void customButterflyCanBeToggledWithoutLosingItsInputOrBecomingRequired() {
		PresetInput direct = completeInteger(service.select("hire-staff").input("direct"), 100L);
		PresetInput butterfly = completeRate(input("optional", CardPreset.EffectMeaning.REVENUE_RATE_CHANGE,
				CardPreset.Direction.INCREASE, CardPreset.RateBasis.BASELINE_REVENUE), "0.10");
		PresetSelection selected = service.custom("사용자 카드", List.of(direct, butterfly));
		assertThat(validator.validate(selected).resolved()).isTrue();

		PresetSelection disabled = selected.withInput(butterfly.withEnabled(false));
		assertThat(validator.validate(disabled).invalidFields()).doesNotContain("inputs.optional.enabled");
		assertThat(validator.validate(disabled).resolved()).isTrue();
		assertThat(disabled.input("optional").rateValue()).isEqualByComparingTo("0.10");
		assertThat(disabled.input("optional").period()).isEqualTo(new PresetInput.Period(0, 1));
		assertThat(disabled.input("optional").confirmed()).isTrue();
		assertThat(validator.validate(disabled.withInput(disabled.input("optional").withEnabled(true))).resolved())
				.isTrue();

		PresetSelection initiallyDisabled = service.custom("사용자 카드", List.of(direct, butterfly.withEnabled(false)));
		assertThat(validator.validate(initiallyDisabled)).isEqualTo(validator.validate(disabled));
	}

	@Test
	void customWithoutEffectsRemainsAnIncompleteDraft() {
		PresetSelection empty = service.custom("빈 사용자 카드", List.of());
		var result = validator.validate(empty);
		assertThat(result.resolved()).isFalse();
		assertThat(result.missingFields()).contains("inputs");
		assertThat(empty.inputs()).isEmpty();
	}

	@Test
	void customDirectInputCannotStartDisabledToBypassItsRequiredValue() {
		PresetInput direct = service.select("hire-staff").input("direct").withEnabled(false);
		var result = validator.validate(service.custom("직접 입력 누락", List.of(direct)));
		assertThat(result.resolved()).isFalse();
		assertThat(result.invalidFields()).contains("inputs.direct.enabled");
	}

	private PresetSelection completeInteger(PresetSelection selection, long value) {
		return selection.withInput(completeInteger(selection.input("direct"), value));
	}

	private PresetInput completeInteger(PresetInput input, long value) {
		return input.withIntegerValue(value)
				.withSource(PresetInput.Source.USER)
				.withConfirmed(true)
				.withPeriod(new PresetInput.Period(0, 1));
	}

	private PresetInput completeRate(PresetInput input, String value) {
		return input.withRateValue(new BigDecimal(value))
				.withSource(PresetInput.Source.USER)
				.withConfirmed(true)
				.withPeriod(new PresetInput.Period(0, 1));
	}

	private PresetInput input(String inputId, CardPreset.EffectMeaning effectMeaning,
			CardPreset.Direction direction, CardPreset.RateBasis rateBasis) {
		return new PresetInput(
				inputId, true, CardPreset.EffectRole.BUTTERFLY, effectMeaning,
				CardPreset.ValueUnit.RATE, CardPreset.AmountMeaning.MONTHLY,
				null, null, rateBasis, direction, null, null, null);
	}

	private PresetInput input(String inputId, CardPreset.EffectMeaning effectMeaning,
			CardPreset.ValueUnit unit, CardPreset.AmountMeaning amountMeaning) {
		return new PresetInput(
				inputId, true, CardPreset.EffectRole.DIRECT, effectMeaning,
				unit, amountMeaning, null, null, null,
				CardPreset.Direction.INCREASE, null, null, null);
	}

	/**
	 * 26개 프리셋의 입력 기준이 모두 확정돼 있다 (Spec 2026-09-22-card-input-and-preview §C).
	 *
	 * 미정이면 화면이 "입력 기준 확인 필요" 를 띄우고 담기를 막는다 (publicCatalog.ts:82).
	 * 2026-09-22 이전에는 26개 중 12개가 미정이라 담을 수 있는 카드가 14개뿐이었다.
	 */
	@Test
	@DisplayName("모든 프리셋의 효과 종류·단위·금액 기준이 확정돼 있다")
	void everyPresetHasResolvedInput() {
		var unresolved = new StaticCardPresetCatalog().all().stream()
				.filter(p -> p.directInputDefinition().effectMeaning() == CardPreset.EffectMeaning.UNRESOLVED
						|| p.directInputDefinition().unit() == CardPreset.ValueUnit.UNRESOLVED
						|| p.directInputDefinition().amountMeaning() == CardPreset.AmountMeaning.UNRESOLVED)
				.map(CardPreset::title).toList();

		assertThat(unresolved).isEmpty();
	}

	/**
	 * 금액(원)으로 입력받는 카드는 금액 기준이 있어야 화면이 담기를 연다.
	 * `정산 지연` 은 일(日) 단위라 이 규칙의 대상이 아니다 — 매핑은 아직 미합의다 (Spec §7).
	 */
	@Test
	@DisplayName("원 단위 프리셋은 전부 담을 수 있는 상태다")
	void everyWonPresetIsSelectable() {
		assertThat(new StaticCardPresetCatalog().all())
				.filteredOn(p -> p.directInputDefinition().unit() == CardPreset.ValueUnit.KRW)
				.allSatisfy(p -> assertThat(p.directInputDefinition().mappingResolved())
						.as("%s 담기 가능", p.title()).isTrue());
	}

	/** 비율 카드는 "무엇의 몇 %" 인지가 있어야 한다. 기준이 없으면 계산 근거가 없다. */
	@Test
	@DisplayName("비율로 입력받는 프리셋에는 비율 기준이 있다")
	void ratePresetsCarryTheirBasis() {
		for (CardPreset preset : new StaticCardPresetCatalog().all()) {
			if (preset.directInputDefinition().unit() != CardPreset.ValueUnit.RATE) continue;
			assertThat(preset.directInputDefinition().rateBasis())
					.as("%s 의 비율 기준", preset.title()).isNotNull();
		}
	}

	/**
	 * 방향이 없으면 돈이 더 나가는지 덜 나가는지 알 수 없다.
	 * 정산 지연만 예외다 — 금액이 아니라 입금 시점이 밀리는 것이라 증감이 없다.
	 */
	@Test
	@DisplayName("금액·비율 프리셋의 증감 방향이 정해져 있다")
	void everyAmountPresetHasADirection() {
		assertThat(new StaticCardPresetCatalog().all())
				.filteredOn(p -> p.directInputDefinition().effectMeaning() != CardPreset.EffectMeaning.SETTLEMENT_DELAY)
				.allSatisfy(p -> assertThat(p.directInputDefinition().direction())
						.as("%s 의 방향", p.title()).isNotEqualTo(CardPreset.Direction.NONE));
	}
}
