package com.ssafy.apseogage.simulation.card;

import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.simulation.card.domain.*;
import com.ssafy.apseogage.simulation.card.domain.CardExecutionValidator.InputOrigin;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CardExecutionValidatorTest {
    static final YearMonth BASE = YearMonth.of(2026, 9);

    /** BR-047 — 카드는 한 번 실행한다. 저장 계층 공용 카드는 예전 반복 회차 두 개를 가진다. */
    static CardSnapshot card() {
        var input = CardStorageServiceTest.input();
        return input.toBuilder().executionMonths(List.of(input.executionMonths().getFirst())).build();
    }
    static CardSnapshot.ExecutionMonth month(int year, int month) {
        return new CardSnapshot.ExecutionMonth(YearMonth.of(year, month), "USER_SELECTED", true, null, null, 0, null);
    }
    static List<CardExecutionValidator.Issue> check(CardSnapshot card) {
        return CardExecutionValidator.validate(card, BASE, InputOrigin.CURRENT);
    }
    static void has(List<CardExecutionValidator.Issue> issues, String code, String field) {
        assertThat(issues).anySatisfy(issue -> {
            assertThat(issue.code().name()).isEqualTo(code);
            assertThat(issue.field()).isEqualTo(field);
        });
    }

    @Test void absentAmountBlocksButExplicitConfirmedZeroSurvives() {
        var empty = card().toBuilder().effects(List.of(CardStorageServiceTest.direct().toBuilder().amount(null).build())).build();
        has(check(empty), "INCOMPLETE_CARD_EXISTS", "effects[0].value");
        assertThat(CardInputValidator.prepare(empty).status()).isEqualTo("INCOMPLETE");
        var zero = empty.toBuilder().effects(List.of(empty.effects().getFirst().toBuilder().amount(0L).build())).build();
        assertThat(check(zero)).isEmpty();
        assertThat(zero.effects().getFirst().amount()).isZero();
    }

    @Test void enabledButterflyNeedsRateBasisPeriodAndConfirmation() {
        var incomplete = CardStorageServiceTest.butterfly().toBuilder().enabled(true).rate(null).rateBasis(null)
                .startOffsetMonth(null).durationMonths(null).userConfirmed(false).build();
        var issues = check(card().toBuilder().userConfirmed(false)
                .effects(List.of(CardStorageServiceTest.direct(), incomplete)).build());
        for (String field : List.of("confirmedByUser", "effects[1].value", "effects[1].rateBasis",
                "effects[1].startOffsetMonths", "effects[1].durationMonths", "effects[1].confirmedByUser")) {
            has(issues, "INCOMPLETE_CARD_EXISTS", field);
        }
    }

    @Test void disabledValuesArePreservedAndDoNotBlockOrShiftIssueIndices() {
        var disabled = CardStorageServiceTest.butterfly().toBuilder().enabled(false).rate(null)
                .durationMonths(Integer.MAX_VALUE).build();
        var active = CardStorageServiceTest.direct().toBuilder().amount(null).build();
        var input = card().toBuilder().effects(List.of(disabled, active)).build();
        has(check(input), "INCOMPLETE_CARD_EXISTS", "effects[1].value");
        assertThat(check(input)).noneMatch(issue -> issue.field().startsWith("effects[0]"));
        assertThat(input.effects().getFirst()).isEqualTo(disabled);
        assertThat(check(input.toBuilder().enabled(false).build())).isEmpty();
    }

    @Test void unselectedEffectDoesNotBecomeActiveAndAllDisabledHasNoExecutableEffect() {
        var effect = CardStorageServiceTest.direct().toBuilder().enabled(null).build();
        has(check(card().toBuilder().effects(List.of(effect)).build()), "INCOMPLETE_CARD_EXISTS", "effects[0].enabled");
        has(check(card().toBuilder().effects(List.of(effect.toBuilder().enabled(false).build())).build()),
                "INCOMPLETE_CARD_EXISTS", "effects");
    }

    @Test void missingScheduleIsStillSavedWithoutDefaultingToOneMonth() {
        var input = card().toBuilder().runDurationMonths(null).executionMonths(List.of()).build();
        assertThat(CardInputValidator.prepare(input).runDurationMonths()).isNull();
        has(check(input), "INCOMPLETE_CARD_EXISTS", "runDurationMonths");
        has(check(input), "INCOMPLETE_CARD_EXISTS", "executionMonths");
    }

    @Test void moreThanOneStartIsRejectedWithoutMovingLockedInput() {
        // BR-047 — 예전 반복 회차(겹치든 아니든)는 후보로 다시 저장해야 한다.
        var starts = List.of(month(2026, 10), month(2027, 3));
        var input = card().toBuilder().locked(true).runDurationMonths(2).executionMonths(starts).build();
        has(check(input), "INVALID_EXECUTION_MONTHS", "executionMonths");
        assertThat(input.executionMonths()).isEqualTo(starts);
        assertThat(input.locked()).isTrue();
        has(check(input.toBuilder().runDurationMonths(1).executionMonths(List.of(starts.getFirst(), starts.getFirst())).build()),
                "INVALID_EXECUTION_MONTHS", "executionMonths");
    }

    @Test void horizonChecksTheStartOnlyAndARunPastItIsNotAnError() {
        var last = card().toBuilder().executionMonths(List.of(month(2027, 8))).build();
        assertThat(check(last)).isEmpty();
        // BR-047 — 8월 시작 3달은 9·10월이 기간 밖이지만 오류가 아니다. 그 달들은 계산하지 않는다.
        assertThat(check(last.toBuilder().runDurationMonths(3).build())).isEmpty();
        has(check(last.toBuilder().executionMonths(List.of(month(2027, 9))).build()),
                "INVALID_EXECUTION_MONTHS", "executionMonths[0].month");
        has(check(last.toBuilder().executionMonths(List.of(month(2026, 8))).build()),
                "INVALID_EXECUTION_MONTHS", "executionMonths[0].month");
    }

    // BR-047 · OQ-059 D3 · OQ-062: the part outside the window is not calculated, never rejected.
    @Test void effectRunningOrStartingPastHorizonIsNotAnError() {
        var effect = CardStorageServiceTest.butterfly().toBuilder().enabled(true).startOffsetMonth(1).durationMonths(3).build();
        var input = card().toBuilder().effects(List.of(CardStorageServiceTest.direct(), effect)).build();
        assertThat(check(input)).isEmpty();
        var tooLong = effect.toBuilder().durationMonths(11).build(); // November + 11 runs past August.
        assertThat(check(input.toBuilder().effects(List.of(tooLong)).build())).isEmpty();
        var startsOutside = effect.toBuilder().startOffsetMonth(11).build(); // October + 11 = next September.
        assertThat(check(input.toBuilder().effects(List.of(startsOutside)).build())).isEmpty();
    }

    @ParameterizedTest @ValueSource(ints = {1, Integer.MAX_VALUE})
    void eachExecutionEffectOffsetPastHorizonIsNotAnErrorAndDoesNotOverflow(int offset) {
        var effect = CardStorageServiceTest.direct().toBuilder().startOffsetMonth(offset).build();
        var input = card().toBuilder().executionMonths(List.of(month(2027, 8))).effects(List.of(effect)).build();
        assertThat(check(input)).isEmpty();
    }

    @Test void automaticPlacementRequiresAllowedStartAndUserConfirmation() {
        var input = card().toBuilder().scheduleMode("AUTO_PLACED")
                .allowedMonths(List.of(new CardSnapshot.AllowedMonth(YearMonth.of(2026, 11), null))).build();
        has(check(input), "INVALID_EXECUTION_MONTHS", "executionMonths[0].month");
        var unconfirmed = new CardSnapshot.ExecutionMonth(YearMonth.of(2026, 10), "AUTO_PLACED", false, null, null, 0, null);
        has(check(input.toBuilder().executionMonths(List.of(unconfirmed)).build()),
                "INCOMPLETE_CARD_EXISTS", "executionMonths[0].confirmed");
    }

    @Test void lockedAutomaticCardMayStartOutsideCandidates() {
        var outside = new CardSnapshot.ExecutionMonth(YearMonth.of(2026, 10), "AUTO_PLACED", true, null, null, 0, null);
        var input = card().toBuilder().scheduleMode("AUTO_PLACED")
                .allowedMonths(List.of(new CardSnapshot.AllowedMonth(YearMonth.of(2026, 11), null)))
                .executionMonths(List.of(outside)).build();
        has(check(input), "INVALID_EXECUTION_MONTHS", "executionMonths[0].month");
        assertThat(check(input.toBuilder().locked(true).build()))
                .extracting(CardExecutionValidator.Issue::field).doesNotContain("executionMonths[0].month");
    }

    @Test void missingLegacyMetadataIsNotInferredFromCurrentDraft() {
        var effect = CardStorageServiceTest.butterfly().toBuilder().enabled(true).rateBasis(null).periodAnchor(null).build();
        var input = card().toBuilder().effects(List.of(effect)).build();
        has(check(input), "INCOMPLETE_CARD_EXISTS", "effects[0].rateBasis");
        var legacy = CardExecutionValidator.validate(input, BASE, InputOrigin.LEGACY);
        has(legacy, "LEGACY_CARD_RECONFIRMATION_REQUIRED", "effects[0].rateBasis");
        has(legacy, "LEGACY_CARD_RECONFIRMATION_REQUIRED", "effects[0].periodAnchor");
        assertThat(input.effects().getFirst().rateBasis()).isNull();
    }

    @Test void storageNumberRulesStillApplyAndUnresolvedScopesRemainIncomplete() {
        var negative = CardStorageServiceTest.direct().toBuilder().amount(-1L).build();
        has(check(card().toBuilder().effects(List.of(negative)).build()), "VALIDATION_ERROR", "card");
        var unresolved = CardStorageServiceTest.butterfly().toBuilder().enabled(true).scopeType("COST_ITEM")
                .scopeReferenceKey("cost_material").rateBasis("BASELINE_COST_ITEM").build();
        has(check(card().toBuilder().effects(List.of(unresolved)).build()), "INCOMPLETE_CARD_EXISTS", "effects[0].scopeResolutionReview");
    }

    @Test void storedRangeIsNotSilentlyOverriddenByNewAllowedMonthList() {
        var input = card().toBuilder().scheduleMode("AUTO_PLACED")
                .allowedMonthStart(java.time.LocalDate.of(2026, 11, 1))
                .allowedMonthEnd(java.time.LocalDate.of(2026, 11, 30))
                .allowedMonths(List.of(new CardSnapshot.AllowedMonth(YearMonth.of(2026, 10), null),
                        new CardSnapshot.AllowedMonth(YearMonth.of(2026, 12), null))).build();
        has(check(input), "INCOMPLETE_CARD_EXISTS", "allowedMonthRangeReview");
        has(CardExecutionValidator.validate(input, BASE, InputOrigin.LEGACY),
                "LEGACY_CARD_RECONFIRMATION_REQUIRED", "allowedMonthRangeReview");
    }

    @Test void malformedEffectTypeReturnsIssuesInsteadOfCrashingMissingFieldCheck() {
        var input = card().toBuilder().effects(List.of(CardStorageServiceTest.direct().toBuilder().effectType(null).build())).build();
        has(check(input), "VALIDATION_ERROR", "card");
    }
}
