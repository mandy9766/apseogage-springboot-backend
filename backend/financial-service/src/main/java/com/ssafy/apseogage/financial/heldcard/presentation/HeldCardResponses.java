package com.ssafy.apseogage.financial.heldcard.presentation;

import java.time.*;
import java.util.List;

/** Allowlisted public evidence; provider card tokens never appear here. */
public final class HeldCardResponses {
    private HeldCardResponses() {}
    public record Candidate(String selectionToken, Instant expiresAt, String issuerName,
        String cardName, String numberMasked, int withdrawalWeekday,
        String connectedSourceId, String connectionStatus) {}
    public record Candidates(List<Candidate> cards, String provenance, String datasetVersion, String manifestHash) {
        public Candidates { cards=List.copyOf(cards); validate(provenance,datasetVersion,manifestHash); }
        public Candidates(List<Candidate> cards) { this(cards, "EDUCATIONAL_PROVIDER", null, null); }
        public Candidates(List<Candidate> cards,String provenance) { this(cards, provenance, null, null); }
    }
    public record ConnectRequest(String selectionToken) {
        @Override public String toString() { return "ConnectRequest[selectionToken=****]"; }
    }
    public record Connection(String dataSourceId, String type, String nextAction) {
        public Connection(String id) { this(id,"HELD_CARD","INITIAL_SYNC"); }
    }
    public record Transaction(String transactionId, LocalDate date, LocalTime time,
        String merchantName, String categoryName, long amount, String status, boolean billed,
        String paymentStatus) {}
    public record Bill(String month, int week, LocalDate billingDate, long totalAmount,
        String status, LocalDate paymentDate, LocalTime paymentTime) {}
    public record Page<T>(String dataSourceId, List<T> items, int page, int size, long totalElements,
        String provenance, String coverageStatus, boolean analysisApplied, String datasetVersion, String manifestHash) {
        public Page { items=List.copyOf(items); validate(provenance,datasetVersion,manifestHash); }
        public Page(String id,List<T> items,int page,int size,long total,String provenance,String coverage,boolean applied) {
            this(id,items,page,size,total,provenance,coverage,applied,null,null);
        }
        public Page(String id,List<T> items,int page,int size,long total) {
            this(id,items,page,size,total,"EDUCATIONAL_PROVIDER","UNKNOWN",false,null,null);
        }
    }
    private static void validate(String provenance,String version,String hash) {
        if ("TEST_FIXTURE".equals(provenance)) {
            if (version==null || version.isBlank() || hash==null || !hash.matches("[0-9a-f]{64}"))
                throw new IllegalArgumentException("Seed evidence metadata is required");
        } else if (!"EDUCATIONAL_PROVIDER".equals(provenance) || version!=null || hash!=null) {
            throw new IllegalArgumentException("Invalid evidence provenance");
        }
    }
}
