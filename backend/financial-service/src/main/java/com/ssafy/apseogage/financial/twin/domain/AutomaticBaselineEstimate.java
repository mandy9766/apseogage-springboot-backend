package com.ssafy.apseogage.financial.twin.domain;

import java.util.*;
import com.ssafy.apseogage.financial.twin.domain.ApprovedBaselineProjection.*;
import com.ssafy.apseogage.financial.twin.domain.FrozenEstimatedBaseline.*;

/** An estimate and its reasons; this type cannot represent user consent. */
public record AutomaticBaselineEstimate(CalculationBaselineAssumptions assumptions,BaselineProjection projection,
        List<FutureCash> futureCash,Readiness readiness,List<ItemEvidence> evidence,String assumptionVersion) {
    public AutomaticBaselineEstimate { futureCash=List.copyOf(futureCash);evidence=List.copyOf(evidence); }
    public AutomaticBaselineEstimate withContext(TwinCaptureContext context) {
        String hash=AutomaticBaselineIdentity.hash(List.of(assumptionVersion,context));
        var b=projection.forecastBasis();
        var basis=new BaselineProjection.ForecastBasis(b.asOf(),b.baseMonth(),b.modelVersion(),hash,b.trainingPeriod(),b.model(),b.validation(),
                b.selectionReason(),b.sourceScope(),b.dataQuality(),b.limitations(),b.dataProvenance(),b.heldCardEvidence());
        return new AutomaticBaselineEstimate(assumptions,new BaselineProjection(basis,projection.monthlyBaseline(),projection.costComponents(),
                projection.baselineOperatingExpenseMonthly(),projection.profitabilityMonthly(),projection.diagnostic()),futureCash,readiness,evidence,hash);
    }
    public FrozenEstimatedBaseline freeze(TwinCaptureContext context) {
        return new FrozenEstimatedBaseline(3,assumptions,assumptionVersion,projection.forecastBasis().modelVersion(),projection.forecastBasis().asOf(),
                Origin.SYSTEM_ESTIMATED,context.userId(),context.requestId(),context.minimumReserveAmount(),readiness,futureCash,evidence);
    }
}
