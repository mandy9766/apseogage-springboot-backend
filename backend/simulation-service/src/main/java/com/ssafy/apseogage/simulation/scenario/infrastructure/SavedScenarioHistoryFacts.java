package com.ssafy.apseogage.simulation.scenario.infrastructure;

import java.time.OffsetDateTime;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** Read only Simulation-owned saved-event timestamps; computation time is a different fact. */
@Repository
public class SavedScenarioHistoryFacts {
    private final NamedParameterJdbcTemplate jdbc;
    public SavedScenarioHistoryFacts(DataSource source) { jdbc=new NamedParameterJdbcTemplate(source); }
    public OffsetDateTime savedAt(long business,long store,String scenario,long version) {
        return jdbc.query("""
            SELECT e.created_at FROM simulation.scenario s
            JOIN simulation.scenario_version v ON v.scenario_id=s.scenario_id
            JOIN simulation.scenario_evaluation e ON e.scenario_id=s.scenario_id AND e.scenario_version_id=v.scenario_version_id
            WHERE s.business_id=:business AND s.store_id=:store AND s.public_id=:scenario
              AND s.deleted_at IS NULL AND v.version_no=:version AND e.evaluation_type='SAVED_SNAPSHOT'
            ORDER BY e.created_at DESC,e.scenario_evaluation_id DESC LIMIT 1
            """,Map.of("business",business,"store",store,"scenario",scenario,"version",version),
            (rs,row)->rs.getObject("created_at",OffsetDateTime.class)).stream().findFirst().orElse(null);
    }
    public String snapshotId(long business,long store,String scenario,long version) {
        return jdbc.query("""
            SELECT p.public_id FROM simulation.scenario_saved_snapshot p
            JOIN simulation.scenario s ON s.scenario_id=p.scenario_id
            JOIN simulation.scenario_version v ON v.scenario_version_id=p.scenario_version_id
            WHERE s.business_id=:business AND s.store_id=:store AND s.public_id=:scenario AND v.version_no=:version AND s.deleted_at IS NULL
            """,Map.of("business",business,"store",store,"scenario",scenario,"version",version),(rs,row)->rs.getString(1)).stream().findFirst().orElse(null);
    }}
