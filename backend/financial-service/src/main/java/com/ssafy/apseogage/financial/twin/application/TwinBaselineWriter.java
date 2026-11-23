package com.ssafy.apseogage.financial.twin.application;

import com.ssafy.apseogage.financial.twin.domain.*;
import com.ssafy.apseogage.financial.twin.infrastructure.*;
import java.time.Instant;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class TwinBaselineWriter {
    private final BaselineInputReader reader;
    private final TwinBaselineRepository repository;
    private final BaselineEvidenceReader evidence;
    public TwinBaselineWriter(BaselineInputReader reader,TwinBaselineRepository repository,BaselineEvidenceReader evidence) {
        this.reader=reader; this.repository=repository;this.evidence=evidence;
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public BaselineProjection create(long versionId,TwinScope scope,Instant asOf,String reason,long cash,boolean hasNoAccount) {
        return create(versionId,scope,asOf,reason,cash,hasNoAccount,null,null,false);
    }

    public java.util.Optional<FrozenApprovedBaseline> approved(long versionId){return repository.approved(versionId);}
    public java.util.Optional<FrozenEstimatedBaseline> estimated(long versionId){return repository.estimated(versionId);}

    @Transactional(propagation=Propagation.MANDATORY)
    public BaselineProjection create(long versionId,TwinScope scope,Instant asOf,String reason,long cash,boolean hasNoAccount,
            TwinAssumptionRepository.Approval approval,TwinCaptureContext context,boolean newlyApproved) {
        repository.requireScope(versionId,scope,asOf);
        var existing=repository.find(versionId);
        BaselineProjection result;
        if (existing.isPresent()) result=existing.get();
        else {
            var input=reader.read(versionId,scope,asOf,cash,hasNoAccount,approval!=null);
            if(approval==null) {
                if(context==null) {
                    var revenue=new RevenueForecaster().forecast(asOf,input.salesDays(),Map.of());
                    result=new BaselineAssembler().assemble(input,revenue);
                    repository.insert(versionId,input,result);
                } else {
                    var revenue=new RevenueForecaster().forecastDaily(asOf,input.salesDays(),Map.of(),null,java.util.List.of(),
                            RevenueForecaster.ValidationMode.CURRENT_VINTAGE_RETROSPECTIVE);
                    var estimate=new AutomaticBaselineEstimator().estimate(input,evidence.read(scope,asOf),revenue).withContext(context);
                    result=estimate.projection();
                    repository.insertEstimated(versionId,input,result,estimate.freeze(context));
                }
            } else {
                if(newlyApproved) {
                    for(var cost:approval.assumptions().costs()) if(cost.replacesRecurringPatternId()!=null
                            && input.costComponents().stream().noneMatch(c->cost.replacesRecurringPatternId().equals(c.componentId())))
                        throw new IllegalArgumentException("Unmatched recurring replacement");
                    for(var payment:approval.assumptions().otherPayments()) if(payment.replacesSourceKey()!=null
                            && !payment.replacesSourceKey().startsWith("cfe_")) throw new IllegalArgumentException("Invalid public cash reference");
                }
                var base=java.time.YearMonth.from(asOf.atZone(java.time.ZoneId.of("Asia/Seoul")));
                boolean expired=approval.assumptions().effectiveFrom().isAfter(base.atDay(1))
                        || approval.assumptions().effectiveTo().isBefore(base.plusMonths(11).atEndOfMonth());
                ApprovedBaselineProjection projected;
                if(expired && !newlyApproved) {
                    var observed=new BaselineAssembler().assemble(input,new RevenueForecaster().forecast(asOf,input.salesDays(),Map.of()));
                    result=ApprovedBaselineMetadata.expired(observed,approval.assumptionVersion());
                    projected=new ApprovedBaselineProjection(result,java.util.List.of(),
                            new ApprovedBaselineProjection.Readiness(false,false,java.util.List.of("APPROVAL_PERIOD_EXPIRED")));
                } else {
                    projected=new ApprovedBaselineProjector().project(input,approval.assumptions(),newlyApproved);
                    result=ApprovedBaselineMetadata.apply(projected,approval);
                }
                var frozen=new FrozenApprovedBaseline(2,approval.assumptions(),approval.assumptionVersion(),approval.actorId(),approval.confirmedAt(),
                        context==null?null:context.userId(),context==null?null:context.requestId(),context==null?null:context.minimumReserveAmount(),
                        projected.readiness(),projected.futureCash());
                repository.insertApproved(versionId,input,result,frozen);
            }
        }
        if ("INITIAL_SYNC".equals(reason)) repository.insertDiagnostic(versionId,scope,result,"INITIAL_REPORT");
        return result;
    }

    /** Explicit application entry point. It reads only a previously frozen baseline. */
    @Transactional
    public BaselineProjection diagnose(long versionId,TwinScope scope,Instant asOf) {
        repository.requireScope(versionId,scope,asOf);
        var result=repository.find(versionId).orElseThrow(() -> new IllegalStateException("Frozen baseline unavailable"));
        repository.insertDiagnostic(versionId,scope,result,"DIAGNOSIS");
        return result;
    }
}
