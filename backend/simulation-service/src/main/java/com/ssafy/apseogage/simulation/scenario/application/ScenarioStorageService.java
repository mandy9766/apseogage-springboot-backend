package com.ssafy.apseogage.simulation.scenario.application;

import com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardSnapshotRepository;
import com.ssafy.apseogage.simulation.scenario.infrastructure.*;
import com.ssafy.apseogage.simulation.scenario.domain.ScenarioSnapshot;
import com.ssafy.apseogage.simulation.common.api.PublicId;
import com.ssafy.apseogage.simulation.common.error.*;
import java.time.*;
import java.util.List;
import java.util.Set;
import java.util.HashMap;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class ScenarioStorageService {
    /** Caller must resolve authenticated scope and Twin ownership before invoking this internal service. */
    public record Scope(long userId, long businessId, long storeId) {
        public Scope { if(userId<=0 || businessId<=0 || storeId<=0) throw new IllegalArgumentException("Positive authenticated scope required"); }
    }
    public record DraftBasis(long businessId, long storeId, long twinVersionId) {}
    private final JdbcScenarioRepository scenarios;
    private final JdbcScenarioVersionRepository versions;
    private final JdbcCardSnapshotRepository cards;
    private final Clock clock;
    public ScenarioStorageService(JdbcScenarioRepository scenarios, JdbcScenarioVersionRepository versions,
            JdbcCardSnapshotRepository cards, Clock clock) {
        this.scenarios=scenarios; this.versions=versions; this.cards=cards; this.clock=clock;
    }
    @Transactional
    public ScenarioSnapshot create(Scope scope, String name, DraftBasis basis) {
        String clean = name(name);
        if(basis==null || basis.twinVersionId()<=0) throw new BusinessException(ErrorCode.TWIN_NOT_READY);
        if(basis.businessId()!=scope.businessId() || basis.storeId()!=scope.storeId()) throw BusinessException.notFound();
        var now=OffsetDateTime.now(clock);
        var id=PublicId.generate(PublicId.Prefix.SCENARIO).value();
        long scenario=scenarios.insert(scope.businessId(),scope.storeId(),scope.userId(),id,clean,null,now);
        scenarios.initialize(scenario,basis.twinVersionId(),clean,scope.userId(),now);
        return read(scope,id);
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public ScenarioSnapshot read(Scope scope, String scenarioId) { return snapshot(scope,scenarioId,null); }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public ScenarioSnapshot readVersion(Scope scope, String scenarioId, long versionNo) { return snapshot(scope,scenarioId,versionNo); }
    public record Summary(String scenarioId,String name,String status,long versionNo,OffsetDateTime updatedAt) {}
    public record Page(List<Summary> content,long total,int page,int size) {
        public Page { content=List.copyOf(content); }
    }
    @Transactional
    public ScenarioSnapshot rename(Scope scope,String scenarioId,long expectedVersion,String name) {
        var previous=versions.current(scope.businessId(),scope.storeId(),scenarioId,true);
        if(previous.versionNo()!=expectedVersion) throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        if(!"DRAFT".equals(previous.status())) throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        var clean=name(name);
        var now=OffsetDateTime.now(clock);
        var next=versions.copy(previous,scope.userId(),now);
        for(var card:cards.findAll(previous.versionId())) cards.insert(next.versionId(),card,now);
        scenarios.rename(previous.scenarioId(),next.versionId(),clean,now);
        versions.advance(previous,next,now);
        return read(scope,scenarioId);
    }
    @Transactional
    public ScenarioSnapshot copy(Scope scope,String scenarioId,String name) {
        var previous=versions.current(scope.businessId(),scope.storeId(),scenarioId,true);
        if("ARCHIVED".equals(previous.status())) throw new BusinessException(ErrorCode.ARCHIVED_COPY_NOT_ALLOWED);
        if(!Set.of("SAVED","ACTIVE").contains(previous.status())) throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        var source=scenarios.read(scope.businessId(),scope.storeId(),scenarioId,null).snapshot();
        var sourceName=source.name();
        var clean=name(name==null ? sourceName.substring(0,sourceName.offsetByCodePoints(0,Math.min(36,sourceName.codePointCount(0,sourceName.length()))))+" 복사본" : name);
        var now=OffsetDateTime.now(clock);
        var publicId=PublicId.generate(PublicId.Prefix.SCENARIO).value();
        long target=scenarios.insert(scope.businessId(),scope.storeId(),scope.userId(),publicId,clean,previous.scenarioId(),now);
        var next=versions.copyTo(previous,target,clean,scope.userId(),now);
        var ids=new HashMap<String,String>();
        for(var card:cards.findAll(previous.versionId())) {
            var newId=PublicId.generate(PublicId.Prefix.CARD).value();
            ids.put(card.cardId(),newId);
            var copied=card.toBuilder().cardId(newId)
                .effects(card.effects().stream().map(effect->{
                    var effectId=PublicId.generate(PublicId.Prefix.CARD_EFFECT).value();
                    return effect.toBuilder().effectId(effectId).build();
                }).toList()).build();
            cards.insert(next.versionId(),copied,now);
        }
        scenarios.remapCopiedPolicies(next.versionId(),ids);
        scenarios.pointToInitial(target,next.versionId());
        return read(scope,publicId);
    }
    @Transactional
    public void delete(Scope scope,String scenarioId) {
        var current=versions.current(scope.businessId(),scope.storeId(),scenarioId,true);
        if("ACTIVE".equals(current.status())) throw new BusinessException(ErrorCode.ACTIVE_SCENARIO_NOT_DELETABLE);
        scenarios.delete(current.scenarioId(),OffsetDateTime.now(clock));
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page list(Scope scope,String status,int page,int size) {
        if(page<0 || size<1 || size>100 || (status!=null && !Set.of("DRAFT","SAVED","ACTIVE","ARCHIVED").contains(status)))
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        long count=scenarios.count(scope.businessId(),scope.storeId(),status);
        return new Page(scenarios.list(scope.businessId(),scope.storeId(),status,page,size),count,page,size);
    }
    private ScenarioSnapshot snapshot(Scope scope,String scenarioId,Long versionNo) {
        var stored=scenarios.read(scope.businessId(),scope.storeId(),scenarioId,versionNo);
        return stored.snapshot().toBuilder().cards(cards.findAll(stored.versionId()))
                .searchPolicies(scenarios.policies(stored.versionId())).evaluations(scenarios.evaluations(stored.scenarioId(),stored.versionId())).build();
    }
    private static String name(String value) {
        if(value==null) throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        var clean=value.strip();
        if(clean.isEmpty() || clean.codePointCount(0,clean.length())>40) throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        return clean;
    }
}
