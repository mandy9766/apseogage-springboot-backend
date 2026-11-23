package com.ssafy.apseogage.financial.twin.domain;

import static com.ssafy.apseogage.financial.twin.domain.ApprovedBaselineAssumptions.*;
import java.time.*;
import java.util.*;

/** Schema 3: actual analysis requester plus evidence, never an invented approval. */
public record FrozenEstimatedBaseline(int inputVersion,CalculationBaselineAssumptions assumptions,String assumptionVersion,
        String modelVersion,Instant asOf,Origin origin,long userId,String requestId,long minimumReserveAmount,
        ApprovedBaselineProjection.Readiness readiness,List<ApprovedBaselineProjection.FutureCash> futureCash,List<ItemEvidence> evidence) {
    public FrozenEstimatedBaseline {
        require(inputVersion==3,"Unsupported estimated input version");Objects.requireNonNull(assumptions);
        require(assumptionVersion!=null && assumptionVersion.matches("[a-f0-9]{64}"),"Invalid assumption hash");
        require(modelVersion!=null && !modelVersion.isBlank(),"Missing model");Objects.requireNonNull(asOf);
        require(origin==Origin.SYSTEM_ESTIMATED,"Estimated envelope must retain system origin");
        require(userId>0 && requestId!=null && requestId.matches("[A-Za-z0-9_.:-]{1,100}"),"Missing real analysis context");
        money(minimumReserveAmount);Objects.requireNonNull(readiness);
        require(!readiness.daily() || readiness.monthly(),"Daily readiness requires monthly readiness");
        futureCash=List.copyOf(futureCash);evidence=List.copyOf(evidence);
        require(!evidence.isEmpty(),"Missing estimate evidence");var ids=new HashSet<String>();
        for(var item:evidence) {
            require(ids.add(item.itemId()),"Duplicate evidence item");
            for(var ref:item.sourceRefs()) require(!ref.observedAt().isAfter(asOf),"Future evidence");
        }
        var first=YearMonth.from(asOf.atZone(ZoneId.of("Asia/Seoul")));
        require(!assumptions.effectiveFrom().isAfter(first.atDay(1))
                && !assumptions.effectiveTo().isBefore(first.plusMonths(11).atEndOfMonth()),"Incomplete estimate period");
    }
    public enum Origin { SYSTEM_ESTIMATED, SOURCE_DOCUMENTED, USER_CONFIRMED }
    public record SourceReference(String sourceRef,Instant observedAt) {
        public SourceReference { text(sourceRef);Objects.requireNonNull(observedAt); }
    }
    public record ItemEvidence(String itemId,Origin origin,String method,List<SourceReference> sourceRefs,List<String> limitations) {
        public ItemEvidence {
            text(itemId);Objects.requireNonNull(origin);text(method);
            sourceRefs=List.copyOf(sourceRefs);limitations=List.copyOf(limitations);
            require(!sourceRefs.isEmpty(),"Missing source references");limitations.forEach(FrozenEstimatedBaseline::text);
        }
    }
    private static void text(String value) {require(value!=null && !value.isBlank(),"Missing evidence text");}
}
