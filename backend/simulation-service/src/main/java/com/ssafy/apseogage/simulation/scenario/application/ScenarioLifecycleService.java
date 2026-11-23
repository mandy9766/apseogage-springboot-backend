package com.ssafy.apseogage.simulation.scenario.application;

import com.ssafy.apseogage.simulation.common.api.PublicId;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.scenario.application.ScenarioStorageService.Scope;
import com.ssafy.apseogage.simulation.scenario.domain.ScenarioSnapshot;
import com.ssafy.apseogage.simulation.scenario.infrastructure.JdbcScenarioLifecycleRepository;
import com.ssafy.apseogage.simulation.scenario.infrastructure.JdbcScenarioVersionRepository;
import java.time.Clock;
import java.time.OffsetDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** BE-043 internal use cases; not a public HTTP contract. */
@Service
public class ScenarioLifecycleService {
    public record Saved(ScenarioSnapshot scenario, String evaluationId, String resultId, OffsetDateTime savedAt) {}
    public record Activated(ScenarioSnapshot scenario, String deactivatedScenarioId, OffsetDateTime activatedAt) {}

    private final JdbcScenarioLifecycleRepository lifecycle;
    private final JdbcScenarioVersionRepository versions;
    private final ScenarioStorageService storage;
    private final Clock clock;

    public ScenarioLifecycleService(JdbcScenarioLifecycleRepository lifecycle, JdbcScenarioVersionRepository versions,
            ScenarioStorageService storage, Clock clock) {
        this.lifecycle=lifecycle; this.versions=versions; this.storage=storage; this.clock=clock;
    }

    @Transactional
    public Saved save(Scope scope, String scenarioId, long expectedVersion, String name, String resultId) {
        lifecycle.lockBusiness(scope.businessId());
        var current=versions.current(scope.businessId(),scope.storeId(),scenarioId,true);
        if(current.versionNo()!=expectedVersion) throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        requireStatus(current,"DRAFT");
        String clean=name==null ? "" : name.strip();
        if(clean.isEmpty() || clean.codePointCount(0,clean.length())>40) throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        var result=lifecycle.finalResult(scope.businessId(),scope.storeId(),current.versionId(),resultId);
        var now=OffsetDateTime.now(clock);
        var evaluationId=PublicId.generate(PublicId.Prefix.SCENARIO_EVALUATION).value();
        lifecycle.save(current,clean,result,evaluationId,now);
        return new Saved(storage.read(scope,scenarioId),evaluationId,resultId,now);
    }

    @Transactional
    public Activated activate(Scope scope, String scenarioId) {
        lifecycle.lockBusiness(scope.businessId());
        var current=versions.current(scope.businessId(),scope.storeId(),scenarioId,true);
        requireStatus(current,"SAVED");
        // A malformed legacy SAVED row must not become a dashboard goal without a FINAL result.
        var resultId=lifecycle.savedResultId(current);
        lifecycle.finalResult(scope.businessId(),scope.storeId(),current.versionId(),resultId);
        var now=OffsetDateTime.now(clock);
        var previous=lifecycle.releaseActive(scope.businessId(),now);
        lifecycle.activate(current.scenarioId(),now);
        return new Activated(storage.read(scope,scenarioId),previous,now);
    }

    @Transactional
    public ScenarioSnapshot archive(Scope scope, String scenarioId) {
        lifecycle.lockBusiness(scope.businessId());
        var current=versions.current(scope.businessId(),scope.storeId(),scenarioId,true);
        requireStatus(current,"SAVED");
        lifecycle.archive(current.scenarioId(),OffsetDateTime.now(clock));
        return storage.read(scope,scenarioId);
    }

    private void requireStatus(JdbcScenarioVersionRepository.Version version,String expected) {
        // Domain validation only. RES-specific HTTP status/error mapping awaits the READY contract.
        if(!expected.equals(version.status())) throw new BusinessException(ErrorCode.VALIDATION_ERROR);
    }
}
