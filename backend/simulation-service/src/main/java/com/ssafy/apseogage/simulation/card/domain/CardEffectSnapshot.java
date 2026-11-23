package com.ssafy.apseogage.simulation.card.domain;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import lombok.Builder;

/** Lossless physical values; legacy null metadata stays null until explicitly reconfirmed. */
@Builder(toBuilder = true)
public record CardEffectSnapshot(
        String effectId,
        String name,
        String direction,
        String effectType,
        String inputMode,
        String valueType,
        String unit,
        Long amount,
        BigDecimal rate,
        BigDecimal minimumValue,
        BigDecimal maximumValue,
        String recurrence,
        String paymentTerms,
        Integer startOffsetMonth,
        Integer durationMonths,
        int displayOrder,
        OffsetDateTime createdAt,
        String effectSource,
        boolean userConfirmed,
        String periodAnchor,
        String effectRole,
        Boolean enabled,
        String valueDirection,
        String valueOperation,
        String rateBasis,
        String scopeType,
        String scopeReferenceKey,
        String changeCause,
        String costLink) {}
