package com.ssafy.apseogage.simulation.scenario.domain;

import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import java.time.OffsetDateTime;
import java.util.List;
import lombok.Builder;

/** Internal persistence view. Twin PK and raw stored policies are not public HTTP fields. */
@Builder(toBuilder = true)
public record ScenarioSnapshot(String scenarioId, String name, String status, String sourceScenarioId,
        OffsetDateTime createdAt, OffsetDateTime updatedAt, VersionInput input,
        List<CardSnapshot> cards, List<SearchPolicy> searchPolicies, List<Evaluation> evaluations) {
    public ScenarioSnapshot {
        cards = cards == null ? List.of() : List.copyOf(cards);
        searchPolicies = searchPolicies == null ? List.of() : List.copyOf(searchPolicies);
        evaluations = evaluations == null ? List.of() : List.copyOf(evaluations);
    }
    public record VersionInput(long versionNo, long baseTwinVersionId, String snapshotName, Integer horizonMonths,
            String operationMode, String wizardStep, String reservePolicyType, Long reserveFloorAmount,
            String reserveBasis, Long effectiveReserveAmount, String reserveSource, String operatingPolicy,
            OffsetDateTime createdAt, long createdByUserId) {}
    public record SearchPolicy(String fixedConditions, String searchableVariables, String preferences,
            String excludedOptions, String financialConstraints, int maxCandidates, int maxRetries,
            String reservePolicyType, Long reserveFloor, String reserveBasis, OffsetDateTime createdAt) {}
    public record Evaluation(String evaluationId, long versionNo, String resultId, long twinVersionId,
            String evaluationType, String triggerType, boolean current, boolean stale,
            OffsetDateTime evaluatedAt, Long latestTwinVersionId, String deltaSummary) {}
}
