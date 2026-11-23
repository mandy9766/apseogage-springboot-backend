package com.ssafy.apseogage.simulation.scenario.application;

import com.ssafy.apseogage.simulation.scenario.application.ScenarioStorageService.*;
import com.ssafy.apseogage.simulation.scenario.domain.ScenarioSnapshot;
import com.ssafy.apseogage.simulation.scenario.infrastructure.JdbcDraftAdmissionRepository;
import com.ssafy.apseogage.simulation.common.error.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class ScenarioDraftWorkspace {
    public record Detail(ScenarioSnapshot snapshot,long twinVersion) {}
    private final JdbcDraftAdmissionRepository repository;
    private final ScenarioStorageService storage;
    private final DraftTwinPort twins;
    public ScenarioDraftWorkspace(JdbcDraftAdmissionRepository repository,ScenarioStorageService storage,DraftTwinPort twins){
        this.repository=repository;this.storage=storage;this.twins=twins;
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page list(Scope scope,int page,int size){
        if(page<0 || size<1 || size>100)throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        return repository.drafts(scope,page,size);
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Detail read(Scope scope,String id){
        repository.requireOwnedDraft(scope,id,false);
        var snapshot=storage.read(scope,id);
        var basis=twins.reference(scope,snapshot.input().baseTwinVersionId());
        if(basis==null || basis.businessId()!=scope.businessId() || basis.storeId()!=scope.storeId()
            || basis.internalVersionId()!=snapshot.input().baseTwinVersionId() || basis.versionNo()<=0)
            throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
        return new Detail(snapshot,basis.versionNo());
    }
    @Transactional
    public void discard(Scope scope,String id){
        discard(scope,id,null);
    }
    @Transactional
    public void discard(Scope scope,String id,Long expectedVersion){
        repository.lock(scope);
        var owned=repository.requireOwnedScenario(scope,id,true);
        if(expectedVersion!=null && (expectedVersion!=owned.versionNo() || !"DRAFT".equals(owned.status())))
            throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        storage.delete(scope,id);
    }
    @Transactional
    public ScenarioSnapshot copy(Scope scope,String id,String name,boolean useLatestTwin){
        validateCopy(name,useLatestTwin);
        repository.lock(scope);
        repository.requireOwnedScenario(scope,id,true);
        if(repository.hasDraft(scope))throw new BusinessException(ErrorCode.SCENARIO_DRAFT_LIMIT_EXCEEDED);
        return storage.copy(scope,id,name);
    }
    private static void validateCopy(String name,boolean useLatestTwin){
        if(useLatestTwin)throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        if(name!=null){
            var clean=name.strip();
            if(clean.isEmpty() || clean.codePointCount(0,clean.length())>40)throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
    }
}
