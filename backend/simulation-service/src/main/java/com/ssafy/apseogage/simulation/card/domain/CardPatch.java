package com.ssafy.apseogage.simulation.card.domain;

import java.util.List;
import lombok.Builder;

/** Null Change means omitted. Change.of(null) explicitly clears a nullable value. */
@Builder
public record CardPatch(Change<String> title, Change<Boolean> locked, Change<Boolean> enabled, Change<Boolean> userConfirmed,
        Change<String> scheduleMode, Change<Integer> runDurationMonths,
        Change<List<CardEffectSnapshot>> effects,
        Change<List<CardSnapshot.ExecutionMonth>> executionMonths,
        Change<List<CardSnapshot.AllowedMonth>> allowedMonths) {
    public record Change<T>(T value) {
        public static <T> Change<T> of(T value) { return new Change<>(value); }
    }
}
