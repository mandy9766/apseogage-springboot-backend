package com.ssafy.apseogage.financial.twin.application;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.ssafy.apseogage.financial.common.error.*;
import com.ssafy.apseogage.financial.twin.domain.*;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class TwinAssumptionService {
    private final TwinVersionWriter writer;
    public TwinAssumptionService(TwinVersionWriter writer){this.writer=writer;}
    public record Calculation(String status,boolean retryable) {}
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Saved(long twinVersion,ApprovedBaselineAssumptions assumptions,boolean rerunRequired,List<String> affectedScenarioIds,
            Calculation calculation,ApprovedBaselineProjection.Readiness readiness) {}
    public Saved save(TwinScope scope,long actorId,long expectedVersion,UUID idempotencyKey,long minimumReserveAmount,
            ApprovedBaselineAssumptions assumptions,String requestId) {
        if(scope==null || scope.isShared() || expectedVersion<=0 || idempotencyKey==null || assumptions==null)
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        try {
            return writer.saveAssumptions(scope,expectedVersion,idempotencyKey,assumptions,
                    new TwinCaptureContext(actorId,requestId,minimumReserveAmount));
        } catch(IllegalArgumentException | ArithmeticException e) {throw new BusinessException(ErrorCode.VALIDATION_ERROR);}
    }
}
