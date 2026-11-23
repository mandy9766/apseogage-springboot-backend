package com.ssafy.apseogage.simulation.run.presentation;
import com.ssafy.apseogage.simulation.common.web.InternalContext;
import com.ssafy.apseogage.simulation.common.error.*;
import com.ssafy.apseogage.simulation.scenario.application.*;
import com.ssafy.apseogage.simulation.run.application.SimulationJobQuery;
import jakarta.validation.Valid;import jakarta.validation.constraints.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
@RestController @Profile("api")
public class PublicSimulationExecutionController {
    private final com.ssafy.apseogage.simulation.run.application.SimulationJobRetry retry;private final ScenarioSimulationExecution execution;private final SimulationJobQuery query;
    public PublicSimulationExecutionController(ScenarioSimulationExecution e,SimulationJobQuery q,com.ssafy.apseogage.simulation.run.application.SimulationJobRetry r){execution=e;query=q;retry=r;}
    public record Request(@NotNull @Positive Long scenarioVersion,@NotNull @Positive Long twinVersion,
        @NotNull @Min(12) @Max(12) Integer horizonMonths,@NotNull @PositiveOrZero Long minimumReserve){}
    public record ReplayRequest(@NotNull @Positive Long scenarioVersion,@NotNull @Positive Long twinVersion,
        @NotNull @Min(12) @Max(12) Integer horizonMonths){}
    @PostMapping("/internal/scenarios/{scenarioId}/simulation-replays")
    public ResponseEntity<InternalSimulationJobController.IntakeResponse> replay(InternalContext c,@PathVariable String scenarioId,
        @RequestHeader("Idempotency-Key") String key,@Valid @RequestBody ReplayRequest body){
        if(!c.hasStore())throw BusinessException.notFound();
        var existing=execution.replay(new ScenarioStorageService.Scope(c.userId(),c.businessId(),c.storeId()),scenarioId,key,body.scenarioVersion(),body.twinVersion(),body.horizonMonths());
        return existing.map(result->ResponseEntity.ok(InternalSimulationJobController.IntakeResponse.of(result)))
            .orElseGet(()->ResponseEntity.noContent().build());
    }    @PostMapping("/internal/scenarios/{scenarioId}/simulations")
    public ResponseEntity<InternalSimulationJobController.IntakeResponse> submit(InternalContext c,@PathVariable String scenarioId,
        @RequestHeader("Idempotency-Key") String key,@RequestHeader("X-Request-Id") String requestId,@Valid @RequestBody Request body){
        if(!c.hasStore())throw BusinessException.notFound();
        var result=execution.submit(new ScenarioStorageService.Scope(c.userId(),c.businessId(),c.storeId()),scenarioId,key,requestId,
            body.scenarioVersion(),body.twinVersion(),body.horizonMonths(),body.minimumReserve());
        return ResponseEntity.status(result.reused()?200:202).body(InternalSimulationJobController.IntakeResponse.of(result));
    }
    @PostMapping("/internal/public-simulation-jobs/{jobId}/retry")
    public ResponseEntity<InternalSimulationJobController.IntakeResponse> retry(InternalContext c,@PathVariable String jobId,
        @RequestHeader("Idempotency-Key") String key,@RequestHeader("X-Request-Id") String requestId){
        var owned=job(c,jobId);if(!c.matchesStore(owned.storeId()))throw new BusinessException(ErrorCode.JOB_NOT_FOUND);
        var result=retry.retry(c.businessId(),jobId,key,requestId);
        return ResponseEntity.status(result.reused()?200:202).body(InternalSimulationJobController.IntakeResponse.of(result));
    }
    @GetMapping("/internal/public-simulation-jobs/{jobId}")
    public SimulationJobQuery.ScopedJob job(InternalContext c,@PathVariable String jobId){
        return query.findOwned(c.userId(),c.businessId(),jobId).orElseThrow(()->new BusinessException(ErrorCode.JOB_NOT_FOUND));
    }
}
