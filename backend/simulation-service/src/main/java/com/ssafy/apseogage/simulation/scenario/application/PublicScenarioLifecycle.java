package com.ssafy.apseogage.simulation.scenario.application;
import com.ssafy.apseogage.simulation.common.api.PublicId;
import com.ssafy.apseogage.simulation.common.error.*;
import com.ssafy.apseogage.simulation.scenario.infrastructure.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.node.NullNode;
@Service
public class PublicScenarioLifecycle {
    private final ScenarioLifecycleService lifecycle;private final JdbcScenarioVersionRepository versions;private final JdbcPublicScenarioSnapshotRepository snapshots;
    public PublicScenarioLifecycle(ScenarioLifecycleService lifecycle,JdbcScenarioVersionRepository versions,JdbcPublicScenarioSnapshotRepository snapshots){this.lifecycle=lifecycle;this.versions=versions;this.snapshots=snapshots;}
    @Transactional
    public Map<String,Object> save(ScenarioStorageService.Scope scope,String scenario,long expected,String name,String resultId) {
        // Lifecycle owns locking and exact current result validation; the extra read only forbids REEVALUATED on RES-01.
        var current=versions.current(scope.businessId(),scope.storeId(),scenario,false);
        if(current.versionNo()!=expected)throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        snapshots.requireFinal(scope.businessId(),scope.storeId(),current.versionId(),resultId);
        var saved=lifecycle.save(scope,scenario,expected,name,resultId);
        var snapshot=PublicId.generate(PublicId.Prefix.SNAPSHOT).value();
        snapshots.insert(current.scenarioId(),current.versionId(),resultId,snapshot,saved.scenario().name(),saved.savedAt());
        return Map.of("scenarioId",scenario,"name",saved.scenario().name(),"status","SAVED","scenarioVersion",saved.scenario().input().versionNo(),"snapshotId",snapshot,"resultId",resultId,"savedAt",saved.savedAt());
    }
    @Transactional
    public Map<String,Object> activate(ScenarioStorageService.Scope scope,String scenario) {
        var current=versions.current(scope.businessId(),scope.storeId(),scenario,false);
        if("ACTIVE".equals(current.status()))throw new BusinessException(ErrorCode.SCENARIO_ALREADY_ACTIVE);
        if(!"SAVED".equals(current.status()))throw new BusinessException(ErrorCode.SCENARIO_NOT_SAVED);
        var changed=lifecycle.activate(scope,scenario);
        return Map.of("scenarioId",scenario,"status","ACTIVE","activatedAt",changed.activatedAt(),"deactivatedScenario",changed.deactivatedScenarioId()==null?NullNode.instance:Map.of("scenarioId",changed.deactivatedScenarioId(),"status","SAVED"));
    }
}
