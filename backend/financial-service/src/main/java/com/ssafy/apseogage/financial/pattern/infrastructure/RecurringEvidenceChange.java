package com.ssafy.apseogage.financial.pattern.infrastructure;

import java.time.OffsetDateTime;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Candidate writers share the recurring business lock before taking any row locks. */
@Component
public class RecurringEvidenceChange {
    private final JdbcClient jdbc;
    public RecurringEvidenceChange(JdbcClient jdbc) { this.jdbc = jdbc; }

    public void lockBusiness(long businessId) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended('recurring:' || CAST(:business AS text), 0))")
            .param("business", businessId).query(rs -> { rs.next(); return true; });
    }

    public boolean isObservedExpenditure(long eventId) {
        return jdbc.sql("""
            SELECT direction='OUT' AND flow_status='OBSERVED' AND affects_cash_balance
            FROM financial.cash_flow_event WHERE cash_flow_event_id=:id
            """).param("id",eventId).query(Boolean.class).single();
    }

    /** Called with the changed event locked, inside its audit transaction. */
    public void invalidate(long businessId, long storeId, long eventId, long changeId, OffsetDateTime now) {
        var ids = jdbc.sql("""
            SELECT p.recurring_pattern_id FROM financial.recurring_pattern p
            WHERE p.business_id=:business AND (p.store_id=:store OR p.store_id IS NULL)
              AND p.pattern_status<>'EXCLUDED'
              AND EXISTS (SELECT 1 FROM financial.recurring_pattern_event e
                          WHERE e.recurring_pattern_id=p.recurring_pattern_id AND e.cash_flow_event_id=:event)
            ORDER BY p.recurring_pattern_id FOR UPDATE OF p
            """).param("business",businessId).param("store",storeId).param("event",eventId)
            .query(Long.class).list();
        if (ids.isEmpty()) return;
        jdbc.sql("""
            INSERT INTO financial.recurring_pattern_evidence_change
              (recurring_pattern_id,transaction_classification_change_id,before_pattern,evidence_event_ids,changed_at)
            SELECT p.recurring_pattern_id,:change,to_jsonb(p),
              ARRAY(SELECT e.cash_flow_event_id FROM financial.recurring_pattern_event e
                    WHERE e.recurring_pattern_id=p.recurring_pattern_id ORDER BY e.cash_flow_event_id),:now
            FROM financial.recurring_pattern p WHERE p.recurring_pattern_id IN (:ids)
            """).param("ids",ids).param("change",changeId).param("now",now).update();
        jdbc.sql("""
            UPDATE financial.recurring_pattern SET pattern_status='DETECTED',needs_review=true,
              review_reason='EVIDENCE_CHANGED',updated_at=:now WHERE recurring_pattern_id IN (:ids)
            """).param("ids",ids).param("now",now).update();
    }

    public boolean hasEligibleEvidence(RecurringPatternEntity pattern, long requestedStoreId) {
        // The business lock excludes detection/one-time/AI candidate writers. Share locks
        // also serialize ordinary exclusion and rule undo, which only lock cash events.
        return !jdbc.sql("""
            SELECT c.cash_flow_event_id FROM financial.recurring_pattern_event e
              JOIN financial.cash_flow_event c ON c.cash_flow_event_id=e.cash_flow_event_id
              WHERE e.recurring_pattern_id=:id AND c.business_id=:business
                AND (c.store_id=:store OR c.store_id IS NULL)
                AND c.direction='OUT' AND c.flow_status='OBSERVED' AND c.affects_cash_balance
                AND c.occurred_at IS NOT NULL AND NOT c.is_one_time AND NOT c.is_excluded
              ORDER BY c.cash_flow_event_id FOR SHARE OF c
            """).param("id",pattern.getRecurringPatternId()).param("business",pattern.getBusinessId())
            .param("store",requestedStoreId).query(Long.class).list().isEmpty();
    }
}
