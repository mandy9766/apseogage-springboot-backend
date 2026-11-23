package com.ssafy.apseogage.financial.twin.domain;

import java.time.LocalDate;

/** Safe immutable reference projection. Keys are opaque revision references, never database IDs. */
public record HeldCardEvidence(String evidenceKey,String sourceId,String kind,long amount,LocalDate date,
        String status,boolean billed,String paymentStatus,String provenance,String datasetVersion,String manifestHash) {
    public HeldCardEvidence {
        // Historical snapshots predate metadata and only ever held real educational-provider evidence.
        if(provenance==null) provenance="EDUCATIONAL_PROVIDER";
        new com.ssafy.apseogage.financial.importfile.domain.ImportProvenance(provenance,datasetVersion,manifestHash);
    }
    public HeldCardEvidence(String evidenceKey,String sourceId,String kind,long amount,LocalDate date,
            String status,boolean billed,String paymentStatus) {
        this(evidenceKey,sourceId,kind,amount,date,status,billed,paymentStatus,"EDUCATIONAL_PROVIDER",null,null);
    }
    public boolean unpaid() { return !"CANCELLED".equals(status) && "UNPAID".equals(paymentStatus); }
    public boolean usable() { return unpaid() && ("BILL".equals(kind) || "TRANSACTION".equals(kind) && "APPROVED".equals(status) && !billed); }
}
