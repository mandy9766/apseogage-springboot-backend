package com.ssafy.apseogage.simulation.card.domain;

import com.ssafy.apseogage.simulation.common.error.*;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.*;

/** Storage validation only. Preset conversion, overlap calculation and HTTP error mapping are separate contracts. */
public final class CardInputValidator {
    private CardInputValidator() {}
    public static CardSnapshot prepare(CardSnapshot card) {
        validateValues(card);
        if (card.runDurationMonths()!=null && (card.runDurationMonths()<1 || card.runDurationMonths()>12)) invalid();
        var months = new HashSet<YearMonth>();
        for (var month : card.executionMonths()) {
            if (month.month()==null || !months.add(month.month())) invalid();
            required(month.selectionSource(),20);
            if (month.displayOrder()<0 || (month.placementReason()!=null && month.placementReason().length()>500)) invalid();
        }
        months.clear();
        for (var month : card.allowedMonths()) if (month.month()==null || !months.add(month.month())) invalid();
        // 잠근 카드는 후보 밖 달에 둘 수 있다 (BR-041, 2026-09-25) — CardStorageService.schedule 과 같은 규칙.
        if ("AUTO_PLACED".equals(card.scheduleMode()) && !card.locked() && !months.isEmpty()) {
            for (var month : card.executionMonths()) if (!months.contains(month.month())) invalid();
        }
        if (card.allowedMonthStart()!=null && card.allowedMonthEnd()!=null
                && card.allowedMonthStart().isAfter(card.allowedMonthEnd())) invalid();
        return card.toBuilder().status(!card.enabled()?"INACTIVE":missingFields(card).isEmpty()?"READY":"INCOMPLETE").build();
    }
    /** Shared stored-value checks; execution scheduling has its own error classification. */
    static void validateValues(CardSnapshot card) {
        required(card.title(),100); required(card.kind(),20); required(card.actionType(),50);
        required(card.source(),30); required(card.creationMethod(),20); required(card.scheduleMode(),20);
        if (card.effects().isEmpty()) invalid();
        var ids = new HashSet<String>();
        for (var effect : card.effects()) {
            if (effect.effectId()!=null && !ids.add(effect.effectId())) invalid();
            validateEffect(effect);
        }
    }
    private static void validateEffect(CardEffectSnapshot e) {
        required(e.name(),100); required(e.direction(),10); required(e.effectType(),50);
        required(e.inputMode(),20); required(e.valueType(),20); required(e.unit(),20);
        required(e.recurrence(),30); required(e.effectSource(),20);
        if (!Set.of("IN","OUT").contains(e.direction()) || !Set.of("NONE","WEEKLY","MONTHLY").contains(e.recurrence())) invalid();
        if (!Set.of("DIRECT","RANGE").contains(e.inputMode())) invalid();
        if (Set.of("ONE_TIME","RECURRING").contains(e.effectType()) && !"AMOUNT".equals(e.unit())) invalid();
        if (Set.of("SALES_RATE","COST_RATE").contains(e.effectType()) && !"RATE".equals(e.unit())) invalid();
        if ("RECURRING".equals(e.effectType()) && "NONE".equals(e.recurrence())) invalid();
        if (Set.of("ONE_TIME","SALES_RATE","COST_RATE").contains(e.effectType()) && !"NONE".equals(e.recurrence())) invalid();
        if (e.displayOrder()<0 || (e.amount()!=null && e.amount()<0)
                || (e.startOffsetMonth()!=null && e.startOffsetMonth()<0)
                || (e.durationMonths()!=null && e.durationMonths()<1)) invalid();
        decimal(e.rate()); decimal(e.minimumValue()); decimal(e.maximumValue());
        if (e.rate()!=null && e.rate().stripTrailingZeros().scale()>6) invalid();
        if (e.minimumValue()!=null && e.maximumValue()!=null && e.minimumValue().compareTo(e.maximumValue())>0) invalid();
        if ("DIRECT".equals(e.inputMode())) {
            if (e.minimumValue()!=null || e.maximumValue()!=null) invalid();
            if ("AMOUNT".equals(e.unit()) && (e.rate()!=null || !"AMOUNT".equals(e.valueType()))) invalid();
            if ("RATE".equals(e.unit()) && (e.amount()!=null || !"RATE".equals(e.valueType()))) invalid();
        } else {
            if (e.amount()!=null || e.rate()!=null || !"RANGE".equals(e.valueType())) invalid();
            if ("AMOUNT".equals(e.unit())) {
                integerAmount(e.minimumValue()); integerAmount(e.maximumValue());
            }
        }
        oneOf(e.effectRole(),"DIRECT","BUTTERFLY"); oneOf(e.valueDirection(),"INCREASE","DECREASE");
        oneOf(e.valueOperation(),"DELTA","REPLACE"); oneOf(e.periodAnchor(),"FIRST_EXECUTION","EACH_EXECUTION");
        oneOf(e.scopeType(),"STORE","MENU","CHANNEL","COST_ITEM");
        oneOf(e.rateBasis(),"BASELINE_REVENUE","BASELINE_OPERATING_EXPENSE","BASELINE_COST_ITEM");
        oneOf(e.changeCause(),"SALES_VOLUME","SELLING_PRICE","COST_CHANGE","USER_ESTIMATE");
        if ("STORE".equals(e.scopeType()) && e.scopeReferenceKey()!=null) invalid();
        if ("BUTTERFLY".equals(e.effectRole()) && e.rate()!=null && e.rate().compareTo(new BigDecimal("0.60"))>0) invalid();
        if ("BUTTERFLY".equals(e.effectRole()) && "COST_RATE".equals(e.effectType())
                && "BASELINE_REVENUE".equals(e.rateBasis())) invalid();
        if ("SALES_RATE".equals(e.effectType()) && e.rateBasis()!=null && !"BASELINE_REVENUE".equals(e.rateBasis())) invalid();
        if ("BUTTERFLY".equals(e.effectRole())) {
            if (e.periodAnchor()!=null && !"FIRST_EXECUTION".equals(e.periodAnchor())) invalid();
            if (e.valueOperation()!=null && !"DELTA".equals(e.valueOperation())) invalid();
        }
        if ("DIRECT".equals(e.effectRole()) && "AMOUNT".equals(e.unit())
                && e.periodAnchor()!=null && !"EACH_EXECUTION".equals(e.periodAnchor())) invalid();
        CardPaymentTerms.complete(e);
    }
    /** Legacy unsupported/null metadata is identified, never silently converted or made executable. */
    public static List<String> missingFields(CardSnapshot c) {
        var missing = new ArrayList<String>();
        if (c.runDurationMonths()==null) missing.add("runDurationMonths");
        if (!c.userConfirmed()) missing.add("confirmedByUser");
        if ("USER_SELECTED".equals(c.scheduleMode())) {
            if (c.executionMonths().isEmpty()) missing.add("executionMonths");
        } else if ("AUTO_PLACED".equals(c.scheduleMode())) {
            if (c.allowedMonths().isEmpty()) missing.add("allowedMonths");
            if (c.executionMonths().isEmpty()) missing.add("executionMonths");
        } else missing.add("scheduleMode");
        for (int i=0;i<c.executionMonths().size();i++) {
            if (!c.executionMonths().get(i).confirmed()) missing.add("executionMonths["+i+"].confirmed");
        }
        if (c.effects().isEmpty()) missing.add("effects");
        for (int i=0;i<c.effects().size();i++) {
            var e=c.effects().get(i); String p="effects["+i+"].";
            if (Boolean.FALSE.equals(e.enabled())) continue;
            if (e.enabled()==null) missing.add(p+"enabled");
            if (e.effectRole()==null) missing.add(p+"effectRole");
            if (e.valueDirection()==null) missing.add(p+"direction");
            if (e.valueOperation()==null) missing.add(p+"valueOperation");
            if (e.scopeType()==null) missing.add(p+"scope");
            if (e.scopeType()!=null && !"STORE".equals(e.scopeType()) && (e.scopeReferenceKey()==null || e.scopeReferenceKey().isBlank()))
                missing.add(p+"scope.referenceKey");
            if (e.scopeType()!=null && !"STORE".equals(e.scopeType())) missing.add(p+"scopeResolutionReview");
            if (e.changeCause()==null) missing.add(p+"changeCause");
            if (e.periodAnchor()==null) missing.add(p+"periodAnchor");
            if (e.startOffsetMonth()==null) missing.add(p+"startOffsetMonths");
            if (e.durationMonths()==null) missing.add(p+"durationMonths");
            if (!e.userConfirmed()) missing.add(p+"confirmedByUser");
            try { if (!CardPaymentTerms.complete(e)) missing.add(p+"paymentTerms"); }
            catch (BusinessException ex) { missing.add(p+"paymentTerms"); }
            if (e.effectType()==null || !Set.of("ONE_TIME","RECURRING","SALES_RATE","COST_RATE").contains(e.effectType())) missing.add(p+"effectTypeReview");
            if ("RANGE".equals(e.inputMode())) missing.add(p+"rangeReview");
            else if ("AMOUNT".equals(e.unit())) { if (e.amount()==null) missing.add(p+"value"); }
            else if ("RATE".equals(e.unit())) {
                if (e.rate()==null) missing.add(p+"value");
                if (e.rateBasis()==null) missing.add(p+"rateBasis");
            } else missing.add(p+"unitReview");
        }
        return List.copyOf(missing);
    }
    private static void required(String value,int max) { if (value==null || value.isBlank() || value.length()>max) invalid(); }
    private static void decimal(BigDecimal value) {
        if (value!=null && (value.signum()<0 || value.stripTrailingZeros().scale()>6 || value.precision()-value.scale()>14)) invalid();
    }
    private static void integerAmount(BigDecimal value) {
        if (value!=null) try { value.longValueExact(); } catch (ArithmeticException ex) { invalid(); }
    }
    private static void oneOf(String value,String... values) {
        if (value!=null && !Set.of(values).contains(value)) invalid();
    }
    private static void invalid() { throw new BusinessException(ErrorCode.VALIDATION_ERROR); }
}
