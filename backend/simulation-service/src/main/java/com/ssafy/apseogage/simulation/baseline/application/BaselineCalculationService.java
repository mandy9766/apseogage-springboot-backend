package com.ssafy.apseogage.simulation.baseline.application;

import com.ssafy.apseogage.simulation.baseline.infrastructure.BaselineCalculationRepository;
import com.ssafy.apseogage.simulation.common.config.KafkaConsumerErrorConfig.UnsupportedSchemaVersionException;
import com.ssafy.apseogage.simulation.common.error.*;
import com.ssafy.apseogage.simulation.common.event.*;
import com.ssafy.apseogage.simulation.engine.application.TwinSnapshotPort.*;
import com.ssafy.apseogage.simulation.engine.infrastructure.*;
import com.ssafy.apseogage.simulation.run.application.IdempotencyGuard;
import com.ssafy.apseogage.simulation.run.domain.ProcessedEvent;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/** Short durable acceptance; explicit retry verifies Financial outside a transaction. GET only reads. */
@Service
public class BaselineCalculationService {
    public static final String PROCESSOR="baseline-calculation";
    public static final String PROCESSOR_VERSION="1.0.0";
    private final BaselineCalculationRepository repository;
    private final IdempotencyGuard guard;
    private final TransactionTemplate transaction;
    private final RestTwinSnapshotClient financial;
    private final ObjectMapper mapper;

    public BaselineCalculationService(BaselineCalculationRepository repository,IdempotencyGuard guard,
            TransactionTemplate transaction,RestTwinSnapshotClient financial,ObjectMapper mapper) {
        this.repository=repository;this.guard=guard;this.transaction=transaction;this.financial=financial;this.mapper=mapper;
    }

    public void onTwinUpdated(EventEnvelope envelope,Map<String,Object> payload) {
        if(!envelope.isSupportedBy(EventEnvelope.CURRENT_SCHEMA_VERSION))
            throw new UnsupportedSchemaVersionException(envelope.eventType(),envelope.schemaVersion(),EventEnvelope.CURRENT_SCHEMA_VERSION);
        if(!Topics.FINANCIAL_TWIN_UPDATED.equals(envelope.eventType())) throw new IllegalArgumentException("Wrong baseline event type");
        if(!payload.containsKey("baselineCalculation")) return;
        if(!(payload.get("baselineCalculation") instanceof Map<?,?> context)) throw new IllegalArgumentException("Invalid baseline context");
        long business=positive(envelope.businessId()),store=positive(payload.get("storeId")),version=positive(payload.get("twinVersion"));
        long actor=positive(context.get("userId"));
        if(!Set.of(2L,3L).contains(ApprovedBaselineInputAdapter.integer(context.get("inputVersion")))
                || !(context.get("requestId") instanceof String request) || !request.matches("[A-Za-z0-9_.:-]{1,100}"))
            throw new IllegalArgumentException("Invalid baseline context");
        transaction.executeWithoutResult(tx -> {
            if(guard.claim(envelope,PROCESSOR,PROCESSOR_VERSION,ProcessedEvent.Mode.LIVE)) {
                var existing=repository.accept(business,store,version,actor,request);
                if(existing.userId()!=actor || !existing.requestId().equals(request))
                    throw new IllegalArgumentException("Baseline context conflict");
            }
        });
    }

    public Map<String,Object> result(long business,long store,long version) {
        scope(business,store,version);
        var found=repository.find(business,store,version);
        if(found.isEmpty()) return BaselineResult.empty(business,store,version);
        var row=found.get();
        Map<String,Object> result;
        if(row.resultJson()!=null) result=BaselineFrozenInput.read(row.resultJson(),mapper);
        else if(row.inputJson()!=null) {
            var input=BaselineFrozenInput.validate(BaselineFrozenInput.read(row.inputJson(),mapper),row,mapper);
            result=BaselineResult.metadata(row,input.adapted());
            BaselineFrozenInput.attachProvenance(result,input.json(),mapper);
        } else result=BaselineResult.empty(business,store,version);
        result.putIfAbsent("dataProvenance",BaselineFrozenInput.unknownProvenance());
        result.put("status",row.status());result.put("retryable",row.retryable());return result;
    }

    public Map<String,Object> retry(long business,long store,long version,long actor,String requestId) {
        scope(business,store,version);
        if(actor<=0) throw new BusinessException(ErrorCode.UNAUTHORIZED);
        var row=repository.find(business,store,version).orElseThrow(()->new BusinessException(ErrorCode.TWIN_NOT_READY));
        if(!"FAILED".equals(row.status())) return result(business,store,version);
        if(!row.retryable()) throw new BusinessException(ErrorCode.TWIN_NOT_READY);
        try {
            // Authorize with this request's actor, then validate the ORIGINAL frozen context and reserve.
            var body=financial.fetchBaselineBody(business,store,version,requestId,actor);
            var input=BaselineFrozenInput.validate(body,row,mapper);
            repository.retry(row,input.json(),input.hash());
        } catch(TwinUnavailableException unavailable) {throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);}
        catch(TwinNotFoundException | IllegalArgumentException invalid) {throw new BusinessException(ErrorCode.TWIN_NOT_READY);}
        return result(business,store,version);
    }

    /** Response tree preserves explicit contract nulls under the application NON_NULL mapper. */
    public tools.jackson.databind.JsonNode response(Map<String,Object> result) {
        return mapper.readTree(BaselineResult.json(result,mapper));
    }

    private static long positive(Object value) {
        long n=ApprovedBaselineInputAdapter.integer(value);if(n<=0)throw new IllegalArgumentException("Invalid baseline scope");return n;
    }
    private static void scope(long business,long store,long version) {
        if(business<=0 || store<=0 || version<=0)throw new BusinessException(ErrorCode.VALIDATION_ERROR);
    }
}
