package com.ssafy.apseogage.gateway.datasource;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** Explicit public projection: never proxy arbitrary provider/Financial JSON. */
public final class HeldCardResponses {
    private HeldCardResponses() {}
    @Schema(name = "HeldCardCandidate")
    public record Candidate(String selectionToken,String expiresAt,String issuerName,String cardName,
        String numberMasked,int withdrawalWeekday,String connectedSourceId,String connectionStatus) {}
    @Schema(name = "HeldCardCandidates")
    public record Candidates(List<Candidate> cards,String provenance,
        @Schema(nullable=true) String datasetVersion,@Schema(nullable=true) String manifestHash) {}
    @Schema(name = "HeldCardConnection")
    public record Connection(String dataSourceId,String type,String nextAction) {}
    @Schema(name = "HeldCardTransaction")
    public record Transaction(String transactionId,String date,String time,String merchantName,String categoryName,
        long amount,String status,boolean billed,String paymentStatus) {}
    @Schema(name = "HeldCardBill")
    public record Bill(String month,int week,String billingDate,long totalAmount,String status,String paymentDate,String paymentTime) {}
    @Schema(name = "HeldCardTransactions")
    public record Transactions(String dataSourceId,List<Transaction> items,int page,int size,long totalElements,String provenance,String coverageStatus,boolean analysisApplied,
        @Schema(nullable=true) String datasetVersion,@Schema(nullable=true) String manifestHash) {}
    @Schema(name = "HeldCardBills")
    public record Bills(String dataSourceId,List<Bill> items,int page,int size,long totalElements,String provenance,String coverageStatus,boolean analysisApplied,
        @Schema(nullable=true) String datasetVersion,@Schema(nullable=true) String manifestHash) {}
}
