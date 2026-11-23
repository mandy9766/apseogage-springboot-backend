package com.ssafy.apseogage.gateway.transaction;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;

/** TX-01~05 public projections. Internal identifiers and unknown fields never leave the Gateway. */
public final class TransactionResponses {
    public record Proposal(String transactionId, String category, java.math.BigDecimal confidence, String source,
        String reason, boolean needsConfirmation) {}

    private TransactionResponses() { }
    @Schema(name="TransactionPageInfo")
    public record PageInfo(int number, int size, long totalElements, int totalPages, boolean hasNext) { }
    @Schema(name="TransactionPage")
    public record Page(List<Item> content, PageInfo page, Summary summary) { }
    @Schema(name="TransactionSummary")
    public record Summary(long totalIn, long totalOut, long unclassifiedCount) { }
    @JsonInclude(JsonInclude.Include.ALWAYS) @Schema(name="TransactionItem")
    public record Item(String eventId, String eventType, String direction, long amount, String status,
        String occurredAt, String expectedAt, String category, String counterparty, String memo, String description,
        String sourceType, String sourceId, String recurringPatternId, BigDecimal confidence,
        String classificationSource, boolean needsReview, boolean excluded, Long twinVersion, boolean oneTime) { }
    @Schema(name="TransactionRulePage")
    public record RulePage(List<Rule> content, PageInfo page) { }
    @JsonInclude(JsonInclude.Include.ALWAYS) @Schema(name="TransactionRule")
    public record Rule(String ruleId, String counterpartyPattern, String category, boolean excluded,
        String excludeReason, long appliedCount, String createdBy, String createdAt, boolean revertible) { }
    @JsonInclude(JsonInclude.Include.ALWAYS) @Schema(name="TransactionChangeResult")
    public record Change(String transactionId, String category, String classificationSource, boolean excluded,
        String appliedScope, long affectedTransactionCount, CreatedRule createdRule, String memo, boolean twinRebuildRequired, boolean oneTime) { }
    @JsonInclude(JsonInclude.Include.ALWAYS) @Schema(name="TransactionCreatedRule")
    public record CreatedRule(String ruleId, String counterpartyPattern, boolean revertible) { }
    @Schema(name="TransactionScope")
    public record ClassificationScope(String appliedScope, Match matchCondition, long affectedTransactionCount,
        List<Sample> sample, String scopeToken) { }
    @JsonInclude(JsonInclude.Include.ALWAYS) @Schema(name="TransactionMatch")
    public record Match(String counterparty, String direction, String storeId, String periodFrom, String periodTo) { }
    @JsonInclude(JsonInclude.Include.ALWAYS) @Schema(name="TransactionScopeSample")
    public record Sample(String transactionId, String occurredAt, long amount, String category) { }
    @Schema(name="TransactionRevertResult")
    public record Revert(String ruleId, long revertedCount, long skippedCount, boolean twinRebuildRequired) { }
}
