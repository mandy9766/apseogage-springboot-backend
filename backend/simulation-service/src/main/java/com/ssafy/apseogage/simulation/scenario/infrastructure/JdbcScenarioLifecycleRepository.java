package com.ssafy.apseogage.simulation.scenario.infrastructure;

import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.scenario.infrastructure.JdbcScenarioVersionRepository.Version;
import java.time.OffsetDateTime;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** Writes only simulation-owned rows, inside the lifecycle application's transaction. */
@Repository
public class JdbcScenarioLifecycleRepository {
    private final NamedParameterJdbcTemplate jdbc;
    public JdbcScenarioLifecycleRepository(DataSource source) { jdbc=new NamedParameterJdbcTemplate(source); }
    public record FinalResult(long resultId,long runId,long twinVersionId,OffsetDateTime completedAt) {}

    public void lockBusiness(long businessId) {
        // Shared by both Simulation instances. Take this before any scenario row lock.
        // Hash collisions only serialize unrelated businesses; they cannot weaken the unique constraint.
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended('simulation.scenario.lifecycle:' || CAST(:business AS text),0))",
                Map.of("business",businessId),(rs,row)->true);
    }

    /**
     * BE-039 §핵심설계 7 (OQ-047 ⑤) — Twin 동일성 검사는 {@code FINAL} 에만 건다.
     * {@code REEVALUATED} 는 정의상 저장 당시보다 더 최신(다른) Twin 으로 돌기 때문에,
     * 그 조건을 그대로 두면 재평가 결과는 영원히 여기 걸리지 않는다. {@code PREVIEW} 거부(BR-016)와
     * 사업장·매장 소유 검증은 그대로 유지한다.
     *
     * <p>BE-035 리뷰 H-2 — {@code run_type='CANDIDATE'}(Optimization 후보 결과, 채택되지 않은
     * 가정 배치)는 제외한다. 그 {@code res_} ID를 그대로 이 시나리오의 저장 결과로 붙이면
     * 사용자가 선택하지 않은 가정을 확정 결과처럼 저장하게 된다 — 개선안 채택은 별도 승인
     * 흐름을 거쳐야 한다(sim.md "즉시 원본 계획을 덮어쓰지 않는다").
     */
    public FinalResult finalResult(long business,long store,long version,String resultId) {
        record Candidate(FinalResult result,String type) {}
        var candidate=jdbc.query("""
                SELECT r.simulation_result_id,u.simulation_run_id,u.twin_version_id,u.completed_at,u.result_type
                FROM simulation.simulation_result r
                JOIN simulation.simulation_run u ON u.simulation_run_id=r.simulation_run_id
                JOIN simulation.simulation_job j ON j.simulation_job_id=u.simulation_job_id
                JOIN simulation.scenario_version v ON v.scenario_version_id=u.scenario_version_id
                WHERE r.public_id=:result AND u.scenario_version_id=:version
                  AND j.business_id=:business AND j.store_id=:store
                  AND u.status='SUCCEEDED' AND j.status='SUCCEEDED' AND u.completed_at IS NOT NULL
                  AND (u.result_type<>'FINAL' OR u.twin_version_id=v.base_twin_version_id)
                  AND u.run_type<>'CANDIDATE'
                """,new MapSqlParameterSource("result",resultId).addValue("version",version)
                    .addValue("business",business).addValue("store",store),
                (rs,row)->new Candidate(new FinalResult(rs.getLong("simulation_result_id"),rs.getLong("simulation_run_id"),
                    rs.getLong("twin_version_id"),rs.getObject("completed_at",OffsetDateTime.class)),rs.getString("result_type")))
                .stream().findFirst().orElseThrow(()->new BusinessException(ErrorCode.RESULT_NOT_FOUND));
        // BE-044(OQ-046 ②) 결정으로 PREVIEW 행을 만드는 경로가 없어 현재 도달하지 않는다.
        // 저장 정책이 바뀌면 다시 쓰인다 — 지우지 않는다 (BR-016).
        if("PREVIEW".equals(candidate.type())) throw new BusinessException(ErrorCode.PREVIEW_RESULT_NOT_SAVABLE);
        // BE-039 §구현범위 9 (OQ-047 ⑤) — REEVALUATED 도 허용한다. 저장 경로가 FINAL 만 허용하면
        // 재평가 결과를 시나리오에 붙일 수 없다.
        if(!"FINAL".equals(candidate.type()) && !"REEVALUATED".equals(candidate.type()))
            throw new BusinessException(ErrorCode.RESULT_NOT_FOUND);
        return candidate.result();
    }

    public void save(Version current,String name,FinalResult result,String evaluationId,OffsetDateTime now) {
        jdbc.update("UPDATE simulation.scenario_evaluation SET is_current=false WHERE scenario_id=:scenario AND is_current",
                Map.of("scenario",current.scenarioId()));
        jdbc.update("""
                INSERT INTO simulation.scenario_evaluation
                  (scenario_id,scenario_version_id,simulation_run_id,simulation_result_id,twin_version_id,
                   evaluation_type,trigger_type,is_current,evaluated_at,created_at,public_id,is_stale)
                VALUES (:scenario,:version,:run,:result,:twin,'SAVED_SNAPSHOT','USER',true,:evaluated,:now,:public,false)
                """,new MapSqlParameterSource("scenario",current.scenarioId()).addValue("version",current.versionId())
                .addValue("run",result.runId()).addValue("result",result.resultId()).addValue("twin",result.twinVersionId())
                .addValue("evaluated",result.completedAt()).addValue("now",now).addValue("public",evaluationId));
        jdbc.update("UPDATE simulation.scenario SET status='SAVED',name=:name,updated_at=:now WHERE scenario_id=:scenario",
                new MapSqlParameterSource("name",name).addValue("now",now).addValue("scenario",current.scenarioId()));
    }

    public String savedResultId(Version current) {
        return jdbc.query("""
                SELECT r.public_id FROM simulation.scenario_evaluation e
                JOIN simulation.simulation_result r ON r.simulation_result_id=e.simulation_result_id
                JOIN simulation.simulation_run u ON u.simulation_run_id=r.simulation_run_id
                WHERE e.scenario_id=:scenario AND e.scenario_version_id=:version AND e.evaluation_type='SAVED_SNAPSHOT'
                  AND e.simulation_run_id=u.simulation_run_id AND e.twin_version_id=u.twin_version_id
                ORDER BY e.created_at,e.scenario_evaluation_id LIMIT 1
                """,Map.of("scenario",current.scenarioId(),"version",current.versionId()),(rs,row)->rs.getString("public_id"))
                .stream().findFirst().orElseThrow(()->new BusinessException(ErrorCode.RESULT_NOT_FOUND));
    }

    public String releaseActive(long businessId,OffsetDateTime now) {
        return jdbc.query("""
                UPDATE simulation.scenario SET status='SAVED',updated_at=:now
                WHERE business_id=:business AND status='ACTIVE' RETURNING public_id
                """,new MapSqlParameterSource("business",businessId).addValue("now",now),(rs,row)->rs.getString("public_id"))
                .stream().findFirst().orElse(null);
    }
    public void activate(long scenarioId,OffsetDateTime now) {
        jdbc.update("UPDATE simulation.scenario SET status='ACTIVE',activated_at=:now,updated_at=:now WHERE scenario_id=:scenario",
                new MapSqlParameterSource("scenario",scenarioId).addValue("now",now));
    }
    public void archive(long scenarioId,OffsetDateTime now) {
        jdbc.update("UPDATE simulation.scenario SET status='ARCHIVED',archived_at=:now,updated_at=:now WHERE scenario_id=:scenario",
                new MapSqlParameterSource("scenario",scenarioId).addValue("now",now));
    }
}
