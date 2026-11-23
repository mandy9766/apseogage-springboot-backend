package com.ssafy.apseogage.gateway.settlement;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;

/** Explicit public projection: no internal IDs or provider metadata leave Gateway. */
public final class SettlementResponses {
    private SettlementResponses() {}

    @Schema(name = "SettlementItem")
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Item(String settlementId, String platform, String salesDate,
        long grossSalesAmount, long feeAmount, long deductionAmount,
        long expectedSettlementAmount, String expectedSettlementDate,
        Long actualDepositAmount, String actualDepositDate, Long settlementDiffAmount,
        Integer settlementLagDays, String reconciliationStatus, String cashFlowStatus) {}

    @Schema(name = "SettlementSummary")
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Summary(long expectedTotal, long depositedTotal, long unmatchedCount,
        BigDecimal averageLagDays) {}

    @Schema(name = "SettlementList")
    public record Settlements(List<Item> content, Summary summary) {}

    @Schema(name = "SettlementCandidate")
    public record Candidate(String eventId, long amount, String occurredAt,
        BigDecimal score, long lagDays) {}

    @Schema(name = "ReconciliationItem")
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Reconciliation(String reconciliationId, String status, String side,
        String eventId, String platform, long amount, String expectedAt,
        List<Candidate> candidateMatches) {}

    @Schema(name = "ReconciliationList")
    public record Reconciliations(List<Reconciliation> content) {}

    @Schema(name = "ReconciliationLinked")
    public record Linked(String reconciliationId, String status, long diffAmount,
        long lagDays, boolean twinRebuildRequired) {}
}
