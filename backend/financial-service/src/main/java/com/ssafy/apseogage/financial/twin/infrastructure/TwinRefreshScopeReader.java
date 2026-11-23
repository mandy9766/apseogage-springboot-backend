package com.ssafy.apseogage.financial.twin.infrastructure;

import com.ssafy.apseogage.financial.twin.domain.TwinScope;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Financial 소유 자료로만 범위를 찾는다. 삭제·제외로 입력이 빈 Twin도 재검사한다. */
@Repository
public class TwinRefreshScopeReader {
    private final JdbcClient jdbc;

    public TwinRefreshScopeReader(JdbcClient jdbc) { this.jdbc = jdbc; }

    private static final String SCOPES = """
                WITH source_scopes AS (
                    SELECT business_id, store_id FROM financial.financial_twin
                    UNION SELECT business_id, store_id FROM financial.cash_flow_event
                    UNION SELECT business_id, store_id FROM financial.financial_account WHERE verification_status = 'VERIFIED'
                    UNION SELECT business_id, store_id FROM financial.recurring_pattern WHERE pattern_status IN ('CONFIRMED', 'MODIFIED')
                ), scopes AS (
                    SELECT business_id, store_id FROM source_scopes
                    UNION SELECT business_id, NULL::bigint FROM source_scopes
                )
                """;

    public Optional<TwinScope> last() {
        return jdbc.sql(SCOPES + "SELECT business_id, store_id FROM scopes ORDER BY business_id DESC, COALESCE(store_id, 0) DESC LIMIT 1")
                .query((rs, n) -> new TwinScope(rs.getLong("business_id"), (Long) rs.getObject("store_id"))).optional();
    }

    public List<TwinScope> after(long business, long store, TwinScope upper, int limit) {
        return jdbc.sql(SCOPES + """
                SELECT business_id, store_id FROM scopes
                WHERE (business_id, COALESCE(store_id, 0)) > (:business, :store)
                  AND (business_id, COALESCE(store_id, 0)) <= (:upperBusiness, :upperStore)
                ORDER BY business_id, COALESCE(store_id, 0) LIMIT :limit
                """).param("business", business).param("store", store).param("limit", limit)
                .param("upperBusiness", upper.businessId()).param("upperStore", upper.storeId() == null ? 0 : upper.storeId())
                .query((rs, n) -> new TwinScope(rs.getLong("business_id"), (Long) rs.getObject("store_id"))).list();
    }
}
