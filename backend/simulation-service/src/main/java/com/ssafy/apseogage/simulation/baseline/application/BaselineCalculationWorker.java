package com.ssafy.apseogage.simulation.baseline.application;

import com.ssafy.apseogage.simulation.baseline.infrastructure.BaselineCalculationRepository;
import com.ssafy.apseogage.simulation.baseline.infrastructure.BaselineCalculationRepository.Row;
import com.ssafy.apseogage.simulation.engine.application.TwinSnapshotPort.*;
import com.ssafy.apseogage.simulation.engine.infrastructure.RestTwinSnapshotClient;
import java.time.Duration;
import java.util.UUID;
import org.slf4j.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/** Independent scheduled worker; Kafka only commits queue acceptance. Expired leases are reclaimable. */
@Component
@ConditionalOnProperty(name="apseogage.kafka.consumer.enabled",havingValue="true",matchIfMissing=true)
@ConditionalOnProperty(name="apseogage.baseline.worker.enabled",havingValue="true",matchIfMissing=true)
public class BaselineCalculationWorker {
    private static final Logger log=LoggerFactory.getLogger(BaselineCalculationWorker.class);
    private static final Duration LEASE=Duration.ofSeconds(30);
    private final UUID owner=UUID.randomUUID();
    private final BaselineCalculationRepository repository;
    private final RestTwinSnapshotClient financial;
    private final ObjectMapper mapper;

    public BaselineCalculationWorker(BaselineCalculationRepository repository,RestTwinSnapshotClient financial,ObjectMapper mapper) {
        this.repository=repository;this.financial=financial;this.mapper=mapper;
    }
    @Scheduled(fixedDelayString="${apseogage.baseline.worker.poll-delay-ms:1000}")
    public void poll() {
        try {runNext();} catch(RuntimeException unavailable) {
            log.warn("Baseline queue processing interrupted causeType={}",unavailable.getClass().getSimpleName());
        }
    }
    public void runNext() {repository.claim(owner,LEASE).ifPresent(this::execute);}

    public void execute(Row row) {
        try {
            var body=row.inputJson()==null
                    ? financial.fetchBaselineBody(row.businessId(),row.storeId(),row.twinVersion(),row.requestId(),row.userId())
                    : BaselineFrozenInput.read(row.inputJson(),mapper);
            var frozen=BaselineFrozenInput.validate(body,row,mapper);
            if(!repository.freeze(row,frozen.json(),frozen.hash())) return;
            var result=BaselineResult.calculate(row,frozen.adapted(),mapper);
            BaselineFrozenInput.attachProvenance(result,frozen.json(),mapper);
            repository.succeed(row,BaselineResult.json(result,mapper));
        } catch(TwinUnavailableException unavailable) {repository.fail(row,"TWIN_UNAVAILABLE",true);}
        catch(TwinNotFoundException | IllegalArgumentException | ArithmeticException invalid) {repository.fail(row,"INVALID_BASELINE_INPUT",false);}
        catch(RuntimeException failure) {repository.fail(row,"ENGINE_FAILED",true);}
    }
}
