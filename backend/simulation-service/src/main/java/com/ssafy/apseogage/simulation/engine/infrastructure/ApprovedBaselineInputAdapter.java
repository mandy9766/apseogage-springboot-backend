package com.ssafy.apseogage.simulation.engine.infrastructure;

import com.ssafy.apseogage.simulation.engine.application.TwinSnapshotPort.ProjectionInputs;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import java.util.Map;

/** Compatibility facade for schema 2/3; both share the same dated ledger invariants. */
public final class ApprovedBaselineInputAdapter {
    public static final long MAX_SAFE_AMOUNT=9_007_199_254_740_991L;
    private ApprovedBaselineInputAdapter() {}
    public record Adapted(ProjectionInputs projection,Long frozenUserId,String frozenRequestId,Long frozenReserve,
            int inputVersion,Map<?,?> estimatedBaseline) {
        public Adapted(ProjectionInputs projection,Long frozenUserId,String frozenRequestId,Long frozenReserve) {
            this(projection,frozenUserId,frozenRequestId,frozenReserve,2,Map.of());
        }
    }
    public static Adapted adapt(Map<String,Object> body,long business,long store,long version,Money reserve) {
        return BaselineLedgerInputAdapter.adapt(body,business,store,version,reserve);
    }
    public static long integer(Object value) {return MonthlyBaselineInputAdapter.integer(value);}
}
