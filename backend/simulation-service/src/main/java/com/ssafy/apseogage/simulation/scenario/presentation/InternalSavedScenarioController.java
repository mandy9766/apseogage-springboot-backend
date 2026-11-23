package com.ssafy.apseogage.simulation.scenario.presentation;

import com.ssafy.apseogage.simulation.scenario.application.*;
import com.ssafy.apseogage.simulation.common.web.InternalContext;
import com.ssafy.apseogage.simulation.common.error.*;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("api")
@RequestMapping("/internal/scenarios")
public class InternalSavedScenarioController {
    private final SavedScenarioHistoryQuery query;
    private final PublicScenarioLifecycle lifecycle;
    private final SavedScenarioReevaluation reevaluation;
    public InternalSavedScenarioController(SavedScenarioHistoryQuery query,PublicScenarioLifecycle lifecycle,SavedScenarioReevaluation reevaluation) { this.query=query;this.lifecycle=lifecycle;this.reevaluation=reevaluation; }
    @GetMapping(params="status!=DRAFT")
    public Map<String,Object> list(InternalContext context,@RequestParam String status,
        @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,
        @RequestParam(defaultValue="true") boolean includeEvaluationSummary,@RequestParam(defaultValue="true") boolean includeCardTimeline) {
        if(!context.hasStore())throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        return query.list(new ScenarioStorageService.Scope(context.userId(),context.businessId(),context.storeId()),status,page,size,includeEvaluationSummary,includeCardTimeline);
    }
    public record SaveRequest(String name,String resultId,long expectedScenarioVersion) {}
    @PostMapping("/{scenarioId}/save")
    public Map<String,Object> save(InternalContext context,@PathVariable String scenarioId,@RequestBody SaveRequest body) {
        return lifecycle.save(scope(context),scenarioId,body.expectedScenarioVersion(),body.name(),body.resultId());
    }
    @PostMapping("/{scenarioId}/activate")
    public Map<String,Object> activate(InternalContext context,@PathVariable String scenarioId) { return lifecycle.activate(scope(context),scenarioId); }
    private static ScenarioStorageService.Scope scope(InternalContext context) {
        if(!context.hasStore())throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        return new ScenarioStorageService.Scope(context.userId(),context.businessId(),context.storeId());
    }    @PostMapping("/{scenarioId}/reevaluate")
    public org.springframework.http.ResponseEntity<Map<String,Object>> reevaluate(InternalContext context,@PathVariable String scenarioId,
        @RequestHeader("Idempotency-Key") String key,@RequestHeader("X-Request-Id") String requestId,@RequestBody SavedScenarioReevaluation.Request body) {
        if(!key.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}"))throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        var response=reevaluation.accept(scope(context),scenarioId,key.toLowerCase(java.util.Locale.ROOT),requestId,body);
        return org.springframework.http.ResponseEntity.status(response.status()).body(response.body());
    }}
