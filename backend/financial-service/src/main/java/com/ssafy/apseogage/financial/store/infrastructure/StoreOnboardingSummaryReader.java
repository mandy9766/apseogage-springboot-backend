package com.ssafy.apseogage.financial.store.infrastructure;

import com.ssafy.apseogage.financial.store.application.StoreOnboardingSummaryService.Summary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class StoreOnboardingSummaryReader {
    private final JdbcClient jdbc;

    public StoreOnboardingSummaryReader(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** One database snapshot; shared sources apply, but shared Twins cannot complete a store. */
    public Summary read(long businessId, long storeId) {
        return jdbc.sql("""
                SELECT count(*)::integer AS data_source_count,
                       coalesce(bool_or(ds.source_type = 'POS'), false) AS pos_linked,
                       (SELECT max(v.version_no)
                          FROM financial.financial_twin t
                          JOIN financial.financial_twin_version v
                            ON v.financial_twin_id = t.financial_twin_id
                         WHERE t.business_id = :businessId AND t.store_id = :storeId) AS twin_version
                  FROM financial.data_source ds
                 WHERE ds.business_id = :businessId
                   AND (ds.store_id = :storeId OR ds.store_id IS NULL)
                   AND ds.connection_status IN ('CONNECTED', 'PARTIAL')
                """)
                .param("businessId", businessId)
                .param("storeId", storeId)
                .query((rs, row) -> new Summary(rs.getInt("data_source_count"),
                        rs.getBoolean("pos_linked"), rs.getObject("twin_version", Long.class)))
                .single();
    }
}
