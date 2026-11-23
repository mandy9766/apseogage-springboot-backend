package com.ssafy.apseogage.financial.pattern.infrastructure;

import com.ssafy.apseogage.financial.pattern.domain.*;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Reads Financial-owned normalized evidence; no provider data is sent to the AI. */
@Component
public class RecurringDetectionReader {
    private final JdbcTemplate jdbc;
    public RecurringDetectionReader(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Evidence(CashFlowSample sample, String userCategory, boolean userDecided) {}
    public record Rule(String type, String merchant, String direction, String category,
                       boolean excluded, String scope) {}

    /** Serializes creation too: a row lock alone cannot lock a candidate that does not exist yet. */
    public void lockBusiness(long businessId) {
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended('recurring:' || CAST(? AS text), 0))",
                rs -> { }, businessId);
    }

    public List<Evidence> read(long businessId, Long storeId, LocalDate baseDate) {
        return jdbc.query("""
            SELECT cash_flow_event_id, business_id, store_id, amount,
                   (occurred_at AT TIME ZONE 'Asia/Seoul')::date AS occurred_on,
                   counterparty_name_normalized, description, category,
                   classification_source, user_confirmed
            FROM financial.cash_flow_event
            WHERE business_id=? AND store_id IS NOT DISTINCT FROM CAST(? AS bigint)
              AND direction='OUT' AND flow_status='OBSERVED' AND affects_cash_balance
              AND NOT is_excluded AND NOT is_one_time AND occurred_at IS NOT NULL
              AND (occurred_at AT TIME ZONE 'Asia/Seoul')::date <= ?
            ORDER BY cash_flow_event_id FOR SHARE
            """, (rs, n) -> new Evidence(new CashFlowSample(rs.getLong("cash_flow_event_id"),
                    rs.getLong("business_id"), (Long) rs.getObject("store_id"), Direction.OUT,
                    rs.getLong("amount"), rs.getObject("occurred_on", LocalDate.class),
                    rs.getString("counterparty_name_normalized"), rs.getString("description"),
                    true, true, false), rs.getString("category"),
                    rs.getBoolean("user_confirmed") || "USER_INPUT".equals(rs.getString("classification_source"))),
                businessId, storeId, baseDate);
    }

    public List<Rule> rules(long businessId, Long storeId) {
        return jdbc.query("""
            SELECT rule_type, merchant_name_normalized, direction, category, is_excluded, apply_scope
            FROM financial.classification_rule
            WHERE business_id=? AND (store_id IS NULL OR store_id=CAST(? AS bigint)) AND rule_status='ACTIVE'
            ORDER BY classification_rule_id FOR SHARE
            """, (rs, n) -> new Rule(rs.getString("rule_type"), rs.getString("merchant_name_normalized"),
                    rs.getString("direction"), rs.getString("category"), rs.getBoolean("is_excluded"),
                    rs.getString("apply_scope")), businessId, storeId);
    }
}
