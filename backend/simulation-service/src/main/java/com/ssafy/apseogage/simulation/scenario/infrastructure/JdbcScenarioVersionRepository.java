package com.ssafy.apseogage.simulation.scenario.infrastructure;

import com.ssafy.apseogage.simulation.common.error.BusinessException;
import java.time.OffsetDateTime;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.stereotype.Repository;

/** Scenario-row serialization and immutable version copy inside the caller's transaction. */
@Repository
public class JdbcScenarioVersionRepository {
    private final NamedParameterJdbcTemplate jdbc;
    public JdbcScenarioVersionRepository(DataSource source) { jdbc = new NamedParameterJdbcTemplate(source); }
    public record Version(long scenarioId, long versionId, long versionNo, String status) {}

    /** Drafts belong to their creator; published plans retain business/store visibility. */
    public void requireDraftOwner(long user,long business,long store,String scenario) {
        var count=jdbc.queryForObject("""
            SELECT count(*) FROM simulation.scenario
            WHERE public_id=:scenario AND business_id=:business AND store_id=:store AND deleted_at IS NULL
              AND (status<>'DRAFT' OR created_by_user_id=:user)
            """,Map.of("user",user,"business",business,"store",store,"scenario",scenario),Long.class);
        if(count==null || count!=1)throw BusinessException.notFound();
    }
    public Version current(long business, long store, String scenario, boolean lock) {
        // Lock the pointer first, then read the version in a fresh statement snapshot.
        // A joined FOR UPDATE can lose its old-version join after waiting for another editor.
        record Pointer(long scenarioId, Long versionId, String status) {}
        var pointer = jdbc.query("""
                SELECT s.scenario_id,s.status,s.current_version_id FROM simulation.scenario s
                WHERE s.business_id=:business AND s.store_id=:store AND s.public_id=:scenario AND s.deleted_at IS NULL
                """ + (lock ? " FOR UPDATE OF s" : ""),
                Map.of("business",business,"store",store,"scenario",scenario),
                (rs,row)->new Pointer(rs.getLong("scenario_id"),rs.getObject("current_version_id",Long.class),rs.getString("status")))
                .stream().findFirst().orElseThrow(BusinessException::notFound);
        if (pointer.versionId()==null) throw BusinessException.notFound();
        return jdbc.query("""
                SELECT scenario_version_id,version_no FROM simulation.scenario_version
                WHERE scenario_id=:scenario AND scenario_version_id=:version
                """,Map.of("scenario",pointer.scenarioId(),"version",pointer.versionId()),
                (rs,row)->new Version(pointer.scenarioId(),rs.getLong("scenario_version_id"),rs.getLong("version_no"),pointer.status()))
                .stream().findFirst().orElseThrow(BusinessException::notFound);
    }
    /**
     * 저장된 v6 운영 유형 정책 JSON. 설정하지 않았으면 {@code null} 이다 (BE-044, CARD-08).
     *
     * <p>정책이 없는 것은 오류가 아니다 — 편집 중에는 아직 운영 유형을 고르지 않았을 수 있고,
     * 그때 미리보기는 목표선 없이({@code goalEvaluation=null}) 잔액 12칸만 그린다.
     */
    public String operatingPolicyJson(long versionId) {
        // findFirst() 를 쓰지 않는다 — 정책 미설정 행은 매핑 결과 자체가 null 이라
        // Optional.of(null) 로 NPE 가 난다. "행이 없다"와 "행은 있고 값이 null 이다"를
        // 여기서는 똑같이 null 로 돌려준다(둘 다 정책 없음).
        var rows = jdbc.query("SELECT operating_policy::text AS policy FROM simulation.scenario_version WHERE scenario_version_id=:version",
                Map.of("version",versionId),(rs,row)->rs.getString("policy"));
        return rows.isEmpty() ? null : rows.get(0);
    }
    public Version historical(long business, long store, String scenario, long versionNo) {
        return jdbc.query("""
                SELECT s.scenario_id,s.status,v.scenario_version_id,v.version_no
                FROM simulation.scenario s JOIN simulation.scenario_version v ON v.scenario_id=s.scenario_id
                WHERE s.business_id=:business AND s.store_id=:store AND s.public_id=:scenario AND v.version_no=:version AND s.deleted_at IS NULL
                """,Map.of("business",business,"store",store,"scenario",scenario,"version",versionNo),
                (rs,row)->new Version(rs.getLong("scenario_id"),rs.getLong("scenario_version_id"),
                    rs.getLong("version_no"),rs.getString("status")))
                .stream().findFirst().orElseThrow(BusinessException::notFound);
    }
    public Version copy(Version previous, long userId, OffsetDateTime now) {
        return copy(previous, userId, now, null);
    }

    /**
     * {@code operatingPolicyJson}이 있으면 그 값으로 새 버전의 {@code operating_policy}를 덮어쓰고,
     * 없으면(널) 이전 버전 값을 그대로 이월한다 — BE-032, CARD-07이 정책을 함께 승인할 때만 override한다.
     * override 문자열은 {@link com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy#toJson()}이
     * 만들며, {@code scenario_version_operating_policy_ck}가 형식을 최종 방어한다.
     */
    public Version copy(Version previous, long userId, OffsetDateTime now, String operatingPolicyJson) {
        var params = new MapSqlParameterSource("old",previous.versionId()).addValue("user",userId).addValue("now",now)
                .addValue("policy",operatingPolicyJson);
        Long id = jdbc.queryForObject("""
                INSERT INTO simulation.scenario_version
                (scenario_id,base_twin_version_id,version_no,operation_mode,wizard_step,created_at,created_by_user_id,
                 reserve_policy_type,reserve_floor_amount,reserve_basis,effective_reserve_amount,reserve_source,operating_policy,snapshot_name,horizon_months)
                SELECT scenario_id,base_twin_version_id,version_no+1,operation_mode,wizard_step,:now,:user,
                 reserve_policy_type,reserve_floor_amount,reserve_basis,effective_reserve_amount,reserve_source,
                 COALESCE(CAST(:policy AS jsonb),operating_policy),
                 (SELECT name FROM simulation.scenario WHERE scenario_id=simulation.scenario_version.scenario_id),horizon_months
                FROM simulation.scenario_version WHERE scenario_version_id=:old
                RETURNING scenario_version_id
                """,params,Long.class);
        copyPolicies(previous.versionId(),id);
        return new Version(previous.scenarioId(),id,Math.addExact(previous.versionNo(),1),previous.status());
    }
    public Version copyTo(Version previous, long scenarioId, String name, long userId, OffsetDateTime now) {
        Long id = jdbc.queryForObject("""
                INSERT INTO simulation.scenario_version
                (scenario_id,base_twin_version_id,version_no,operation_mode,wizard_step,created_at,created_by_user_id,
                 reserve_policy_type,reserve_floor_amount,reserve_basis,effective_reserve_amount,reserve_source,operating_policy,snapshot_name,horizon_months)
                SELECT :scenario,base_twin_version_id,1,operation_mode,wizard_step,:now,:user,
                 reserve_policy_type,reserve_floor_amount,reserve_basis,effective_reserve_amount,reserve_source,operating_policy,:name,horizon_months
                FROM simulation.scenario_version WHERE scenario_version_id=:old
                RETURNING scenario_version_id
                """,new MapSqlParameterSource("old",previous.versionId()).addValue("scenario",scenarioId).addValue("name",name)
                    .addValue("user",userId).addValue("now",now),Long.class);
        copyPolicies(previous.versionId(),id);
        return new Version(scenarioId,id,1,"DRAFT");
    }
    private void copyPolicies(long old, long next) {
        jdbc.update("""
                INSERT INTO simulation.search_policy
                (scenario_version_id,fixed_conditions,searchable_variables,preferences,excluded_options,financial_constraints,
                 max_candidates,max_retries,created_at,reserve_policy_type,reserve_floor,reserve_basis)
                SELECT :next,fixed_conditions,searchable_variables,preferences,excluded_options,financial_constraints,
                 max_candidates,max_retries,created_at,reserve_policy_type,reserve_floor,reserve_basis
                FROM simulation.search_policy WHERE scenario_version_id=:old
                """,Map.of("old",old,"next",next));
    }
    public void advance(Version previous, Version next, OffsetDateTime now) {
        int updated = jdbc.update("""
                UPDATE simulation.scenario SET current_version_id=:next,updated_at=:now
                WHERE scenario_id=:scenario AND current_version_id=:old
                """,new MapSqlParameterSource("next",next.versionId()).addValue("old",previous.versionId())
                .addValue("scenario",previous.scenarioId()).addValue("now",now));
        if (updated != 1) throw new IllegalStateException("Scenario version pointer changed during locked transaction");
    }
}
