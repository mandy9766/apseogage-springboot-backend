package com.ssafy.apseogage.financial.twin.domain;

import java.time.Instant;
import java.util.List;

/** Internal schema 2 wire. Approval attribution is distinct from this calculation's requester. */
public record FrozenApprovedBaseline(int inputVersion, ApprovedBaselineAssumptions assumptions,String assumptionVersion,
        long approvedByUserId,Instant confirmedAt,Long userId,String requestId,Long minimumReserveAmount,
        ApprovedBaselineProjection.Readiness readiness,List<ApprovedBaselineProjection.FutureCash> futureCash) {
    public FrozenApprovedBaseline { futureCash=List.copyOf(futureCash); }
}
