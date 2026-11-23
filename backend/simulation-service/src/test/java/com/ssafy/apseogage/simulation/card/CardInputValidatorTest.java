package com.ssafy.apseogage.simulation.card;

import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.simulation.card.domain.*;
import com.ssafy.apseogage.simulation.common.error.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class CardInputValidatorTest {
    static CardSnapshot card(CardEffectSnapshot effect) {
        return CardStorageServiceTest.input().toBuilder().effects(List.of(effect)).build();
    }
    static Stream<UnaryOperator<CardEffectSnapshot>> invalidInputs() {
        return Stream.of(
            e -> e.toBuilder().amount(-1L).build(),
            e -> e.toBuilder().durationMonths(0).build(),
            e -> e.toBuilder().startOffsetMonth(-1).build(),
            e -> e.toBuilder().rate(new BigDecimal("0.1")).build(),
            e -> e.toBuilder().inputMode("RANGE").valueType("RANGE").amount(null)
                    .minimumValue(new BigDecimal("1.5")).maximumValue(new BigDecimal("2")).build(),
            e -> e.toBuilder().inputMode("RANGE").valueType("RANGE").amount(null)
                    .minimumValue(new BigDecimal("20")).maximumValue(new BigDecimal("10")).build(),
            e -> e.toBuilder().effectType("RECURRING").recurrence("NONE").build(),
            e -> e.toBuilder().paymentTerms("{\"mode\":\"INSTALLMENT\",\"installmentMonths\":1,\"upfrontRate\":0}").build(),
            e -> e.toBuilder().paymentTerms("{\"mode\":\"LUMP_SUM\",\"installmentMonths\":1,\"upfrontRate\":0.5}").build(),
            e -> e.toBuilder().paymentTerms("{\"mode\":\"INSTALLMENT\",\"installmentMonths\":3,\"upfrontRate\":1}").build()
        );
    }
    @ParameterizedTest @MethodSource("invalidInputs")
    void rejectsInvalidNumbersAndPaymentCombinations(UnaryOperator<CardEffectSnapshot> mutation) {
        assertThatThrownBy(() -> CardInputValidator.prepare(card(mutation.apply(CardStorageServiceTest.direct()))))
                .isInstanceOfSatisfying(BusinessException.class,e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    }
    @Test void incompletePaymentCannotBecomeReady() {
        var input=card(CardStorageServiceTest.direct().toBuilder().paymentTerms("{}").build());
        assertThat(CardInputValidator.prepare(input).status()).isEqualTo("INCOMPLETE");
        assertThat(CardInputValidator.missingFields(input)).contains("effects[0].paymentTerms");
    }
    @Test void disabledEffectRetainsUnconfirmedValuesWithoutBlockingOtherEffect() {
        var direct=CardStorageServiceTest.direct();
        var disabled=CardStorageServiceTest.butterfly().toBuilder().rate(null).durationMonths(null).build();
        var prepared=CardInputValidator.prepare(card(direct).toBuilder().effects(List.of(direct,disabled)).build());
        assertThat(prepared.status()).isEqualTo("READY");
        assertThat(prepared.effects().get(1).rate()).isNull();
    }
    @Test void enabledButterflyRequiresCorrectBasisAndSingleExecutionAnchor() {
        var invalid=CardStorageServiceTest.butterfly().toBuilder().enabled(true).periodAnchor("EACH_EXECUTION").build();
        assertThatThrownBy(() -> CardInputValidator.prepare(card(invalid))).isInstanceOf(BusinessException.class);
        var invalidBasis=CardStorageServiceTest.butterfly().toBuilder().enabled(true).effectType("SALES_RATE")
                .rateBasis("BASELINE_OPERATING_EXPENSE").build();
        assertThatThrownBy(() -> CardInputValidator.prepare(card(invalidBasis))).isInstanceOf(BusinessException.class);
    }
    @Test void advancedRangeStaysExplicitAndIncomplete() {
        var effect=CardStorageServiceTest.direct().toBuilder().inputMode("RANGE").valueType("RANGE").amount(null)
                .minimumValue(new BigDecimal("15000")).maximumValue(new BigDecimal("25000")).build();
        var result=CardInputValidator.prepare(card(effect));
        assertThat(result.status()).isEqualTo("INCOMPLETE");
        assertThat(result.effects().getFirst().amount()).isNull();
        assertThat(result.effects().getFirst().minimumValue()).isEqualByComparingTo("15000");
    }
    @Test void precisionCannotBeSilentlyRoundedByNumericColumn() {
        var effect=CardStorageServiceTest.butterfly().toBuilder().rate(new BigDecimal("0.1234567")).build();
        assertThatThrownBy(() -> CardInputValidator.prepare(card(effect))).isInstanceOf(BusinessException.class);
    }
    @Test void automaticPlacementMustStayInsideAllowedMonths() {
        var input=card(CardStorageServiceTest.direct()).toBuilder().scheduleMode("AUTO_PLACED")
                .allowedMonths(List.of(new CardSnapshot.AllowedMonth(java.time.YearMonth.of(2026,11),null))).build();
        assertThatThrownBy(() -> CardInputValidator.prepare(input)).isInstanceOf(BusinessException.class);
    }
    @Test void lockedAutomaticPlacementMayStayOutsideAllowedMonths() {
        // BR-041 (2026-09-25): 잠근 카드는 후보 밖 달에 둘 수 있다 — 다시 찾기 전 판 올리기가 400 이 되던 회귀
        var input=card(CardStorageServiceTest.direct()).toBuilder().scheduleMode("AUTO_PLACED").locked(true)
                .allowedMonths(List.of(new CardSnapshot.AllowedMonth(java.time.YearMonth.of(2026,11),null))).build();
        assertThat(input.executionMonths()).isNotEmpty()
                .noneMatch(month -> month.month().equals(java.time.YearMonth.of(2026,11)));
        assertThatCode(() -> CardInputValidator.prepare(input)).doesNotThrowAnyException();
    }
    @Test void rateEffectCannotCarryMoneyAndMoneyEffectCannotCarryRate() {
        var moneyAsRate=CardStorageServiceTest.direct().toBuilder().effectType("COST_RATE").build();
        assertThatThrownBy(() -> CardInputValidator.prepare(card(moneyAsRate))).isInstanceOf(BusinessException.class);
        var rateAsMoney=CardStorageServiceTest.direct().toBuilder().amount(null).unit("RATE").valueType("RATE")
                .rate(new BigDecimal("0.10")).rateBasis("BASELINE_REVENUE").build();
        assertThatThrownBy(() -> CardInputValidator.prepare(card(rateAsMoney))).isInstanceOf(BusinessException.class);
    }
    @Test void oneTimeAndRateEffectsCannotRepeatAgainThroughRecurrence() {
        var oneTime=CardStorageServiceTest.direct().toBuilder().recurrence("MONTHLY").build();
        assertThatThrownBy(() -> CardInputValidator.prepare(card(oneTime))).isInstanceOf(BusinessException.class);
        var rate=CardStorageServiceTest.butterfly().toBuilder().enabled(true).recurrence("WEEKLY").build();
        assertThatThrownBy(() -> CardInputValidator.prepare(card(rate))).isInstanceOf(BusinessException.class);
    }

    /**
     * 매월 나가는 지출에는 지급 조건을 요구하지 않는다 (Spec 2026-09-22-card-input-and-preview §A).
     *
     * 프론트는 반복 지출에 paymentTerms 를 실어 보내지 않는데 백엔드가 요구해,
     * 그런 카드가 담긴 시나리오는 미리보기가 전부 422 INCOMPLETE_CARD_EXISTS 였다.
     * 반복 지출에는 일시불/할부 구분 자체가 없다 — 아래 :30 이 이미 INSTALLMENT 를 막는다.
     */
    static CardEffectSnapshot recurringOutflow() {
        return CardStorageServiceTest.direct().toBuilder()
                .effectType("RECURRING").recurrence("MONTHLY").paymentTerms(null).build();
    }

    @Test void monthlyOutflowNeedsNoPaymentTerms() {
        assertThat(CardInputValidator.missingFields(card(recurringOutflow())))
                .doesNotContain("effects[0].paymentTerms");
    }

    /** 편집 화면은 반복 지출에도 LUMP_SUM 을 실어 보낸다 (storedEffects.ts:167). 받아야 한다. */
    @Test void monthlyOutflowStillAcceptsLumpSum() {
        var effect=recurringOutflow().toBuilder()
                .paymentTerms("{\"mode\":\"LUMP_SUM\",\"installmentMonths\":1,\"upfrontRate\":0}").build();
        assertThat(CardInputValidator.missingFields(card(effect)))
                .doesNotContain("effects[0].paymentTerms");
    }

    /** 일회 지출의 규칙은 그대로다. 요구를 푼 것은 반복 지출뿐이다. */
    @Test void oneTimeOutflowStillRequiresPaymentTerms() {
        var effect=CardStorageServiceTest.direct().toBuilder().paymentTerms(null).build();
        assertThat(CardInputValidator.missingFields(card(effect)))
                .contains("effects[0].paymentTerms");
    }

    /** 반복 지출에 할부는 여전히 불가다. 요구를 푼 것이 검증을 푼 것은 아니다. */
    @Test void monthlyOutflowStillRejectsInstallment() {
        var effect=recurringOutflow().toBuilder()
                .paymentTerms("{\"mode\":\"INSTALLMENT\",\"installmentMonths\":3,\"upfrontRate\":0}").build();
        // missingFields 는 예외를 잡아 누락 항목으로 기록한다 (CardInputValidator:116).
        assertThat(CardInputValidator.missingFields(card(effect))).contains("effects[0].paymentTerms");
    }

    /** 금액 지출이 아닌 효과가 지급 조건을 들고 있으면 계약 위반이다 (기존 규칙 유지). */
    @Test void nonAmountEffectStillRejectsPaymentTerms() {
        var effect=CardStorageServiceTest.butterfly().toBuilder().enabled(true)
                .paymentTerms("{\"mode\":\"LUMP_SUM\",\"installmentMonths\":1,\"upfrontRate\":0}").build();
        assertThat(CardInputValidator.missingFields(card(effect))).contains("effects[0].paymentTerms");
    }
}
