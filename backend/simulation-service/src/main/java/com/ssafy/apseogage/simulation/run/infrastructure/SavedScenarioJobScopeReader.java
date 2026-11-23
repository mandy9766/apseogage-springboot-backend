package com.ssafy.apseogage.simulation.run.infrastructure;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
/** Exact persisted scope proof for business-shared saved-plan reevaluation jobs. */
public final class SavedScenarioJobScopeReader {
    private final JdbcTemplate jdbc;
    public SavedScenarioJobScopeReader(DataSource source){jdbc=new JdbcTemplate(source);}
    public boolean contains(String scenario,long business,long store){
        Long count=jdbc.queryForObject("""
            SELECT count(*) FROM simulation.scenario s
            WHERE s.public_id=? AND s.business_id=? AND s.store_id=? AND s.deleted_at IS NULL
              AND s.status IN ('SAVED','ACTIVE','ARCHIVED')
            """,Long.class,scenario,business,store);
        return count!=null && count==1;
    }
}
