package com.ssafy.apseogage.simulation.scenario.infrastructure;

import com.ssafy.apseogage.simulation.scenario.application.ScenarioDraftAdmission.Created;
import com.ssafy.apseogage.simulation.scenario.application.ScenarioStorageService.Scope;
import java.time.OffsetDateTime;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcDraftAdmissionRepository {
    public record Entry(String requestHash,Created created) {}
    public record OwnedScenario(long versionNo,String status) {}
    private final NamedParameterJdbcTemplate jdbc;
    public JdbcDraftAdmissionRepository(DataSource source) { jdbc=new NamedParameterJdbcTemplate(source); }
    private Map<String,Object> params(Scope s) {
        var p=new HashMap<String,Object>();p.put("user",s.userId());p.put("business",s.businessId());p.put("store",s.storeId());return p;
    }
    /** Held until creation and receipt both commit; hash collisions only serialize unrelated scopes. */
    public void lock(Scope s) {
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(:scope,0))",
            Map.of("scope","draft:"+s.userId()+":"+s.businessId()+":"+s.storeId()),rs -> { while(rs.next()) {} });
    }
    public Optional<Entry> find(Scope scope,String key) {
        var p=params(scope);p.put("key",key);
        return jdbc.query("""
            SELECT * FROM simulation.scenario_draft_receipt
            WHERE user_id=:user AND business_id=:business AND store_id=:store AND idempotency_key=:key
            """,p,(rs,n)->new Entry(rs.getString("request_hash"),new Created(rs.getString("scenario_public_id"),
                rs.getString("name"),1,rs.getLong("twin_version_no"),12,rs.getObject("created_at",OffsetDateTime.class))))
            .stream().findFirst();
    }
    public boolean hasDraft(Scope scope) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM simulation.scenario WHERE created_by_user_id=:user
                AND business_id=:business AND store_id=:store AND status='DRAFT' AND deleted_at IS NULL)
            """,params(scope),Boolean.class));
    }
    public void save(Scope scope,String key,String hash,Created value) {
        var p=params(scope);p.put("key",key);p.put("hash",hash);p.put("id",value.scenarioId());
        p.put("name",value.name());p.put("twin",value.baseTwinVersion());p.put("at",value.createdAt());
        jdbc.update("""
            INSERT INTO simulation.scenario_draft_receipt(user_id,business_id,store_id,idempotency_key,
                request_hash,scenario_public_id,name,twin_version_no,created_at)
            VALUES(:user,:business,:store,:key,:hash,:id,:name,:twin,:at)
            """,p);
    }
    private static final String OWN_DRAFT="""
        FROM simulation.scenario s JOIN simulation.scenario_version v ON v.scenario_version_id=s.current_version_id
        WHERE s.created_by_user_id=:user AND s.business_id=:business AND s.store_id=:store
          AND s.status='DRAFT' AND s.deleted_at IS NULL
        """;
    public void requireOwnedDraft(Scope scope,String id,boolean lock) {
        var p=params(scope);p.put("id",id);
        var rows=jdbc.query("SELECT s.scenario_id "+OWN_DRAFT+" AND s.public_id=:id"+(lock?" FOR UPDATE OF s":""),p,(rs,n)->rs.getLong(1));
        if(rows.isEmpty())throw com.ssafy.apseogage.simulation.common.error.BusinessException.notFound();
    }
    public OwnedScenario requireOwnedScenario(Scope scope,String id,boolean lock) {
        var p=params(scope);p.put("id",id);
        record Pointer(long scenarioId,long versionId,String status) {}
        // Lock the mutable pointer first, then resolve its version in a fresh statement snapshot.
        // A joined FOR UPDATE can retain the pre-wait version id and lose that join after another editor commits.
        var pointer=jdbc.query("""
            SELECT s.scenario_id,s.current_version_id,s.status FROM simulation.scenario s
            WHERE s.created_by_user_id=:user AND s.business_id=:business AND s.store_id=:store
              AND s.public_id=:id AND s.deleted_at IS NULL
            """+(lock?" FOR UPDATE OF s":""),p,(rs,n)->new Pointer(rs.getLong("scenario_id"),rs.getLong("current_version_id"),rs.getString("status")))
            .stream().findFirst().orElseThrow(com.ssafy.apseogage.simulation.common.error.BusinessException::notFound);
        long version=jdbc.query("""
            SELECT version_no FROM simulation.scenario_version
            WHERE scenario_id=:scenario AND scenario_version_id=:version
            """,Map.of("scenario",pointer.scenarioId(),"version",pointer.versionId()),(rs,n)->rs.getLong("version_no"))
            .stream().findFirst().orElseThrow(com.ssafy.apseogage.simulation.common.error.BusinessException::notFound);
        return new OwnedScenario(version,pointer.status());
    }
    public com.ssafy.apseogage.simulation.scenario.application.ScenarioStorageService.Page drafts(Scope scope,int page,int size) {
        var p=params(scope);p.put("size",size);p.put("offset",(long)page*size);
        long count=jdbc.queryForObject("SELECT count(*) "+OWN_DRAFT,p,Long.class);
        var content=jdbc.query("SELECT s.public_id,s.name,s.status,v.version_no,s.updated_at "+OWN_DRAFT+
            " ORDER BY s.updated_at DESC,s.scenario_id DESC LIMIT :size OFFSET :offset",p,
            (rs,n)->new com.ssafy.apseogage.simulation.scenario.application.ScenarioStorageService.Summary(
                rs.getString("public_id"),rs.getString("name"),rs.getString("status"),rs.getLong("version_no"),rs.getObject("updated_at",OffsetDateTime.class)));
        return new com.ssafy.apseogage.simulation.scenario.application.ScenarioStorageService.Page(content,count,page,size);
    }}
