package com.ssafy.apseogage.simulation.scenario.application;

import com.ssafy.apseogage.simulation.scenario.application.ScenarioStorageService.Scope;
import com.ssafy.apseogage.simulation.scenario.infrastructure.JdbcDraftAdmissionRepository;
import com.ssafy.apseogage.simulation.common.error.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.HexFormat;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** SCN-02: preserve one draft per authenticated user/business/store and replay its creation receipt. */
@Service
public class ScenarioDraftAdmission {
    public record Request(String name,Integer horizonMonths,Long baseTwinVersion) {}
    public record Created(String scenarioId,String name,long scenarioVersion,long baseTwinVersion,
        int horizonMonths,OffsetDateTime createdAt) {}
    public record Result(Created created,boolean reused) {}
    private final JdbcDraftAdmissionRepository admissions;
    private final ScenarioStorageService storage;
    private final DraftTwinPort twins;
    private final Clock clock;
    public ScenarioDraftAdmission(JdbcDraftAdmissionRepository admissions,ScenarioStorageService storage,
        DraftTwinPort twins,Clock clock) {
        this.admissions=admissions;this.storage=storage;this.twins=twins;this.clock=clock;
    }
    @Transactional
    public Result create(Scope scope,String key,Request request) {
        if(key==null || !key.matches("[A-Za-z0-9_-]{8,128}")) invalid();
        String hash=fingerprint(request);
        admissions.lock(scope);
        var prior=admissions.find(scope,key);
        if(prior.isPresent()) {
            if(!prior.get().requestHash().equals(hash)) throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
            return new Result(prior.get().created(),true);
        }
        if(admissions.hasDraft(scope)) throw new BusinessException(ErrorCode.SCENARIO_DRAFT_LIMIT_EXCEEDED);
        var basis=twins.resolve(scope,request.baseTwinVersion());
        if(basis==null || basis.internalVersionId()<=0 || basis.versionNo()<=0) throw new BusinessException(ErrorCode.TWIN_NOT_READY);
        if(basis.businessId()!=scope.businessId() || basis.storeId()!=scope.storeId()) throw BusinessException.notFound();
        if(request.baseTwinVersion()!=null && request.baseTwinVersion()!=basis.versionNo())
            throw new BusinessException(ErrorCode.VERSION_CONFLICT);
        var saved=storage.create(scope,request.name().strip(),
            new ScenarioStorageService.DraftBasis(scope.businessId(),scope.storeId(),basis.internalVersionId()));
        var created=new Created(saved.scenarioId(),request.name().strip(),1,basis.versionNo(),12,
            saved.createdAt()==null?OffsetDateTime.now(clock):saved.createdAt());
        admissions.save(scope,key,hash,created);
        return new Result(created,false);
    }
    public String fingerprint(Request request) {
        if(request==null || request.name()==null || request.name().strip().isEmpty()
            || request.name().strip().codePointCount(0,request.name().strip().length())>40
            || request.horizonMonths()!=null && request.horizonMonths()!=12
            || request.baseTwinVersion()!=null && request.baseTwinVersion()<=0) invalid();
        String name=request.name().strip();
        String canonical=name.length()+":"+name+"|12|"+request.baseTwinVersion();
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8))); }
        catch(java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
    private static void invalid() { throw new BusinessException(ErrorCode.VALIDATION_ERROR); }
}
