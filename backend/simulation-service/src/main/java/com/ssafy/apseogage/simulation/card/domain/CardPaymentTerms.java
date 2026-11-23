package com.ssafy.apseogage.simulation.card.domain;

import com.ssafy.apseogage.simulation.common.error.*;
import java.math.BigDecimal;
import java.util.Map;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Validates stored payment objects without changing their JSON or inventing missing values. */
final class CardPaymentTerms {
    private static final JsonMapper JSON=JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
    private CardPaymentTerms() {}

    @SuppressWarnings("unchecked")
    static boolean complete(CardEffectSnapshot effect) {
        String raw=effect.paymentTerms();
        // 금액이 나가는 효과만 지급 조건을 가질 수 있다. 그중 **매월 나가는 지출은 요구하지 않는다** —
        // 반복 지출에는 일시불/할부라는 구분 자체가 없다. 아래 :30 이 이미 RECURRING+INSTALLMENT 를
        // 막고 있으면서 지급 조건은 요구해, 프론트가 null 을 보내는 반복 지출 카드가 전부
        // INCOMPLETE_CARD_EXISTS(422) 로 막혔다 — 2026-09-22 운영에서 미리보기가 항상 실패했다.
        //
        // "요구한다" 와 "허용한다" 를 나눈다. 편집 화면은 반복 지출에도 LUMP_SUM 을 실어 보내므로
        // (storedEffects.ts:167) 값이 오면 모양만 검증하고 받는다. 둘을 한 조건으로 묶으면
        // 요구를 푸는 순간 멀쩡한 입력이 거부된다.
        // Spec: docs/specs/2026-09-22-card-input-and-preview.md §A
        boolean amountOutflow="AMOUNT".equals(effect.unit()) && "OUT".equals(effect.direction());
        boolean required=amountOutflow && !"RECURRING".equals(effect.effectType());
        if (raw==null) return !required;
        if (!amountOutflow) invalid();
        try {
            Map<String,Object> fields=JSON.readValue(raw,Map.class);
            if (fields==null) invalid();
            Object mode=fields.get("mode"), months=fields.get("installmentMonths"), upfront=fields.get("upfrontRate");
            if (mode!=null && !"LUMP_SUM".equals(mode) && !"INSTALLMENT".equals(mode)) invalid();
            Integer count=months==null?null:number(months).intValueExact();
            BigDecimal ratio=upfront==null?null:number(upfront);
            if (count!=null && count<1) invalid();
            if (ratio!=null && (ratio.signum()<0 || ratio.compareTo(BigDecimal.ONE)>=0)) invalid();
            if ("LUMP_SUM".equals(mode) && ((count!=null && count!=1) || (ratio!=null && ratio.signum()!=0))) invalid();
            if ("INSTALLMENT".equals(mode) && ("RECURRING".equals(effect.effectType()) || (count!=null && count<2))) invalid();
            return mode!=null && count!=null && ratio!=null;
        } catch (BusinessException ex) { throw ex; }
        catch (RuntimeException ex) { invalid(); return false; }
    }
    private static BigDecimal number(Object value) {
        if (!(value instanceof Number)) invalid();
        return new BigDecimal(value.toString());
    }
    private static void invalid() { throw new BusinessException(ErrorCode.VALIDATION_ERROR); }
}
