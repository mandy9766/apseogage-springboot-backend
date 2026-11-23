package com.ssafy.apseogage.simulation.scenario.infrastructure;

import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.scenario.domain.ScenarioSnapshot;
import com.ssafy.apseogage.simulation.scenario.domain.ScenarioSnapshot.*;
import com.ssafy.apseogage.simulation.scenario.domain.ScenarioCopyReferences;
import com.ssafy.apseogage.simulation.scenario.application.ScenarioStorageService.Summary;
import java.time.OffsetDateTime;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcScenarioRepository {
    private final NamedParameterJdbcTemplate jdbc;
    public JdbcScenarioRepository(DataSource source) { jdbc = new NamedParameterJdbcTemplate(source); }

    public record Stored(long scenarioId, long versionId, ScenarioSnapshot snapshot) {}
    public long insert(long business, long store, long user, String publicId, String name, Long source, OffsetDateTime now) {
        return jdbc.queryForObject("""
            INSERT INTO simulation.scenario(business_id,store_id,created_by_user_id,public_id,name,status,source_scenario_id,created_at,updated_at)
            VALUES(:business,:store,:user,:publicId,:name,'DRAFT',:source,:now,:now) RETURNING scenario_id
            """, new MapSqlParameterSource("business",business).addValue("store",store).addValue("user",user)
                .addValue("publicId",publicId).addValue("name",name).addValue("source",source).addValue("now",now),Long.class);
    }
    public void initialize(long scenario, long twin, String name, long user, OffsetDateTime now) {
        var params = new MapSqlParameterSource("scenario",scenario).addValue("twin",twin).addValue("name",name)
                .addValue("user",user).addValue("now",now);
        Long version = jdbc.queryForObject("""
            INSERT INTO simulation.scenario_version(scenario_id,base_twin_version_id,version_no,created_at,created_by_user_id,snapshot_name,horizon_months)
            VALUES(:scenario,:twin,1,:now,:user,:name,12) RETURNING scenario_version_id
            """,params,Long.class);
        pointToInitial(scenario,version);
    }
    public void pointToInitial(long scenario, long version) {
        if (jdbc.update("UPDATE simulation.scenario SET current_version_id=:version WHERE scenario_id=:scenario AND current_version_id IS NULL",
                Map.of("scenario",scenario,"version",version)) != 1) throw new IllegalStateException("Initial version already assigned");
    }
    public Stored read(long business, long store, String scenario, Long versionNo) {
        return jdbc.query("""
            SELECT s.scenario_id,s.public_id,s.name,s.status,s.created_at AS scenario_created_at,s.updated_at,
                   origin.public_id AS source_public_id,v.*
            FROM simulation.scenario s JOIN simulation.scenario_version v ON v.scenario_id=s.scenario_id
            LEFT JOIN simulation.scenario origin ON origin.scenario_id=s.source_scenario_id
            WHERE s.business_id=:business AND s.store_id=:store AND s.public_id=:scenario AND s.deleted_at IS NULL
            """ + (versionNo == null ? " AND v.scenario_version_id=s.current_version_id" : " AND v.version_no=:version"),
            new MapSqlParameterSource("business",business).addValue("store",store).addValue("scenario",scenario).addValue("version",versionNo),
            (rs,row)->new Stored(rs.getLong("scenario_id"),rs.getLong("scenario_version_id"),ScenarioSnapshot.builder()
                .scenarioId(rs.getString("public_id")).name(rs.getString("name")).status(rs.getString("status"))
                .sourceScenarioId(rs.getString("source_public_id")).createdAt(rs.getObject("scenario_created_at",OffsetDateTime.class))
                .updatedAt(rs.getObject("updated_at",OffsetDateTime.class))
                .input(new VersionInput(rs.getLong("version_no"),rs.getLong("base_twin_version_id"),rs.getString("snapshot_name"),
                    rs.getObject("horizon_months",Integer.class),rs.getString("operation_mode"),rs.getString("wizard_step"),
                    rs.getString("reserve_policy_type"),rs.getObject("reserve_floor_amount",Long.class),rs.getString("reserve_basis"),
                    rs.getObject("effective_reserve_amount",Long.class),rs.getString("reserve_source"),rs.getString("operating_policy"),
                    rs.getObject("created_at",OffsetDateTime.class),rs.getLong("created_by_user_id"))).build()))
                .stream().findFirst().orElseThrow(BusinessException::notFound);
    }
    public List<SearchPolicy> policies(long version) {
        return jdbc.query("SELECT * FROM simulation.search_policy WHERE scenario_version_id=:version ORDER BY search_policy_id",
            Map.of("version",version),(rs,row)->new SearchPolicy(rs.getString("fixed_conditions"),rs.getString("searchable_variables"),
                rs.getString("preferences"),rs.getString("excluded_options"),rs.getString("financial_constraints"),rs.getInt("max_candidates"),
                rs.getInt("max_retries"),rs.getString("reserve_policy_type"),rs.getObject("reserve_floor",Long.class),
                rs.getString("reserve_basis"),rs.getObject("created_at",OffsetDateTime.class)));
    }
    public List<Evaluation> evaluations(long scenario, long version) {
        return jdbc.query("""
            SELECT e.*,v.version_no,r.public_id AS result_public_id FROM simulation.scenario_evaluation e
            JOIN simulation.scenario_version v ON v.scenario_version_id=e.scenario_version_id AND v.scenario_id=e.scenario_id
            JOIN simulation.simulation_result r ON r.simulation_result_id=e.simulation_result_id
            WHERE e.scenario_id=:scenario AND e.scenario_version_id=:version ORDER BY e.evaluated_at DESC,e.scenario_evaluation_id DESC
            """, Map.of("scenario",scenario,"version",version),(rs,row)->new Evaluation(rs.getString("public_id"),
                rs.getLong("version_no"),rs.getString("result_public_id"),rs.getLong("twin_version_id"),rs.getString("evaluation_type"),
                rs.getString("trigger_type"),rs.getBoolean("is_current"),rs.getBoolean("is_stale"),rs.getObject("evaluated_at",OffsetDateTime.class),
                rs.getObject("latest_twin_version_id",Long.class),rs.getString("delta_summary")));
    }
    /** Caller holds the scenario lock; only the freshly inserted version may be named. */
    public void rename(long scenario,long newVersion,String name,OffsetDateTime now) {
        var params=new MapSqlParameterSource("scenario",scenario).addValue("version",newVersion).addValue("name",name).addValue("now",now);
        if(jdbc.update("UPDATE simulation.scenario SET name=:name,updated_at=:now WHERE scenario_id=:scenario AND deleted_at IS NULL",params)!=1)
            throw new IllegalStateException("Locked scenario disappeared");
        if(jdbc.update("""
            UPDATE simulation.scenario_version SET snapshot_name=:name WHERE scenario_version_id=:version AND scenario_id=:scenario
            AND NOT EXISTS (SELECT 1 FROM simulation.scenario WHERE current_version_id=:version)
            """,params)!=1) throw new IllegalStateException("Only a new version can be named");
    }
    public void delete(long scenario,OffsetDateTime now) {
        if(jdbc.update("UPDATE simulation.scenario SET deleted_at=:now,updated_at=:now WHERE scenario_id=:scenario AND deleted_at IS NULL",
                new MapSqlParameterSource("scenario",scenario).addValue("now",now))!=1) throw BusinessException.notFound();
    }
    /** Only called for the clone's freshly inserted, not-yet-current policy rows. */
    public void remapCopiedPolicies(long version,Map<String,String> ids) {
        var fields=List.of("fixed_conditions","searchable_variables","preferences","excluded_options","financial_constraints");
        var policies=jdbc.query("SELECT * FROM simulation.search_policy WHERE scenario_version_id=:version",Map.of("version",version),
                (rs,row)->{
                    var params=new MapSqlParameterSource("id",rs.getLong("search_policy_id")).addValue("version",version);
                    for(var field:fields) params.addValue(field,ScenarioCopyReferences.remap(rs.getString(field),ids));
                    return params;
                });
        for(var params:policies) {
            if(jdbc.update("""
                UPDATE simulation.search_policy SET fixed_conditions=CAST(:fixed_conditions AS jsonb),
                  searchable_variables=CAST(:searchable_variables AS jsonb),preferences=CAST(:preferences AS jsonb),
                  excluded_options=CAST(:excluded_options AS jsonb),financial_constraints=CAST(:financial_constraints AS jsonb)
                WHERE search_policy_id=:id AND scenario_version_id=:version
                  AND NOT EXISTS (SELECT 1 FROM simulation.scenario WHERE current_version_id=:version)
                """,params)!=1) throw new IllegalStateException("Only a newly copied policy can be remapped");
        }
    }
    private static final String LIST_FROM="""
        FROM simulation.scenario s JOIN simulation.scenario_version v
          ON v.scenario_version_id=s.current_version_id AND v.scenario_id=s.scenario_id
        WHERE s.business_id=:business AND s.store_id=:store AND s.deleted_at IS NULL
        """;
    private static String filter(String status) { return status==null ? " AND s.status<>'ARCHIVED'" : " AND s.status=:status"; }
    private static MapSqlParameterSource scope(long business,long store,String status) {
        return new MapSqlParameterSource("business",business).addValue("store",store).addValue("status",status);
    }
    public long count(long business,long store,String status) {
        return jdbc.queryForObject("SELECT count(*) "+LIST_FROM+filter(status),scope(business,store,status),Long.class);
    }
    public List<Summary> list(long business,long store,String status,int page,int size) {
        return jdbc.query("SELECT s.public_id,s.name,s.status,v.version_no,s.updated_at "+LIST_FROM+filter(status)
                +" ORDER BY s.updated_at DESC,s.scenario_id DESC LIMIT :size OFFSET :offset",
            scope(business,store,status).addValue("size",size).addValue("offset",(long)page*size),
            (rs,row)->new Summary(rs.getString("public_id"),rs.getString("name"),rs.getString("status"),
                rs.getLong("version_no"),rs.getObject("updated_at",OffsetDateTime.class)));
    }

    /**
     * ACTIVE 자동 재평가 대상 (BE-041 §구현범위 2-3, FR-RES-021 · BR-048).
     *
     * <p><b>사업장당 최대 1건이다.</b> 애플리케이션이 "여러 개면 어떻게 하나" 를 고민하지 않는다 —
     * {@code scenario_one_active_uq}(V1:475) 가 DB 에서 강제한다. 그래서 {@code Optional} 이다.
     *
     * <p>{@code storeId} 를 조건이 아니라 <b>결과</b>로 돌려준다. {@code FINANCIAL_TWIN_UPDATED} 는
     * 사업장 단위 이벤트라 Consumer 가 어느 매장인지 미리 알 수 없다 — payload 의 {@code storeId} 는
     * Twin 이 갱신된 매장이고, 재평가 대상은 그 사업장의 ACTIVE 계획이다.
     *
     * <p>{@code effectiveReserveAmount} 는 계약 §입력 Snapshot 의 "서버 확인 minimumReserveAmount" 다.
     * 자동 경로에는 값을 넘겨줄 요청자가 없어 저장된 값을 그대로 쓴다. 누락을 0 원으로 보정하지
     * 않는다 — {@code null} 을 그대로 올려 호출자가 판단한다.
     */
    public Optional<ActivePlan> findActive(long business) {
        return jdbc.query("""
            SELECT s.public_id,s.store_id,v.version_no,v.effective_reserve_amount
            FROM simulation.scenario s JOIN simulation.scenario_version v
              ON v.scenario_version_id=s.current_version_id AND v.scenario_id=s.scenario_id
            WHERE s.business_id=:business AND s.status='ACTIVE' AND s.deleted_at IS NULL
            """,
            new MapSqlParameterSource("business",business),
            (rs,row)->new ActivePlan(rs.getString("public_id"),rs.getLong("store_id"),
                rs.getLong("version_no"),rs.getObject("effective_reserve_amount",Long.class)))
            .stream().findFirst();
    }

    /** 자동 재평가 접수에 필요한 최소 정보만 뽑았다 (BE-041). */
    public record ActivePlan(String scenarioId, long storeId, long versionNo, Long effectiveReserveAmount) {}
}
