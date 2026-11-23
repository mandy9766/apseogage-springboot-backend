package com.ssafy.apseogage.simulation.scenario.infrastructure;
import com.ssafy.apseogage.simulation.common.error.*;
import java.time.OffsetDateTime;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.stereotype.Repository;
@Repository
public class JdbcPublicScenarioSnapshotRepository {
    private final NamedParameterJdbcTemplate jdbc;
    public JdbcPublicScenarioSnapshotRepository(DataSource source){jdbc=new NamedParameterJdbcTemplate(source);}
    public void requireFinal(long business,long store,long version,String result) {
        var type=jdbc.query("""
            SELECT u.result_type FROM simulation.simulation_result r
            JOIN simulation.simulation_run u ON u.simulation_run_id=r.simulation_run_id
            JOIN simulation.simulation_job j ON j.simulation_job_id=u.simulation_job_id
            WHERE r.public_id=:result AND u.scenario_version_id=:version AND j.business_id=:business AND j.store_id=:store
            """,Map.of("result",result,"version",version,"business",business,"store",store),(rs,row)->rs.getString(1)).stream().findFirst().orElseThrow(()->new BusinessException(ErrorCode.RESULT_NOT_FOUND));
        if("PREVIEW".equals(type))throw new BusinessException(ErrorCode.PREVIEW_RESULT_NOT_SAVABLE);
        if(!"FINAL".equals(type))throw new BusinessException(ErrorCode.RESULT_NOT_FOUND);
    }
    public void insert(long scenario,long version,String result,String snapshot,String name,OffsetDateTime savedAt) {
        int rows=jdbc.update("""
            INSERT INTO simulation.scenario_saved_snapshot(public_id,scenario_id,scenario_version_id,simulation_result_id,name,saved_at)
            SELECT :snapshot,:scenario,:version,r.simulation_result_id,:name,:at FROM simulation.simulation_result r
            JOIN simulation.simulation_run u ON u.simulation_run_id=r.simulation_run_id
            WHERE r.public_id=:result AND u.scenario_version_id=:version
            """,new MapSqlParameterSource("snapshot",snapshot).addValue("scenario",scenario).addValue("version",version)
                .addValue("result",result).addValue("name",name).addValue("at",savedAt));
        if(rows!=1)throw new BusinessException(ErrorCode.RESULT_NOT_FOUND);
    }
}
