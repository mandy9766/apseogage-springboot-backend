package com.ssafy.apseogage.financial.twin.infrastructure;

import com.ssafy.apseogage.financial.twin.domain.TwinScope;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.time.Instant;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

/** BE-019: 계산 입력의 변화만 감지한다. 조회 시각·재수집 시각·메모는 버전 증가 사유가 아니다. */
@Repository
public class TwinInputStateReader {
    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final DebtBalanceReader debt;
    private final BaselineInputReader baseline;
    private final Clock clock;

    public TwinInputStateReader(JdbcClient jdbc, ObjectMapper json, DebtBalanceReader debt,
            BaselineInputReader baseline, Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.debt = debt;
        this.baseline = baseline;
        this.clock = clock;
    }

    public record State(String fingerprint, String components, String accounts, Instant asOf) {}

    public State read(TwinScope scope) {
        return read(scope, clock.instant());
    }

    public State read(TwinScope scope, Instant capturedAt) {
        Instant asOf = capturedAt.truncatedTo(ChronoUnit.MICROS);
        // 행 순서와 timestamp 표현을 고정한다. 계좌번호·거래 상대방·설명 원문은 읽지 않는다.
        String accounts = rows(scope, """
                SELECT a.financial_account_id AS id, a.current_balance AS amount
                FROM financial.financial_account a WHERE a.verification_status = 'VERIFIED'
                """, "a", "a.financial_account_id");
        String flows = rows(scope, """
                SELECT e.cash_flow_event_id AS id, e.event_type, e.direction, e.amount, e.flow_status,
                       e.category, e.occurred_at AT TIME ZONE 'UTC' AS occurred_at,
                       e.expected_at AT TIME ZONE 'UTC' AS expected_at, e.affects_cash_balance, e.source_type,
                       e.classification_source, e.source_record_id, e.is_one_time, e.user_confirmed, e.recurrence_rule
                FROM financial.cash_flow_event e WHERE e.is_excluded = FALSE
                """, "e", "e.cash_flow_event_id");
        String corrections = rows(scope, """
                SELECT e.cash_flow_event_id AS id, e.category, e.is_excluded, e.user_confirmed, e.is_one_time
                FROM financial.cash_flow_event e WHERE e.classification_source = 'USER_INPUT'
                """, "e", "e.cash_flow_event_id");
        String patterns = rows(scope, """
                SELECT p.recurring_pattern_id AS id, p.public_id,
                       COALESCE(p.confirmed_category, p.suggested_category) AS category,
                       p.direction, p.frequency, p.interval_value,
                       COALESCE(p.confirmed_amount, p.average_amount) AS amount, p.expected_day,
                       p.pattern_status, (p.created_at AT TIME ZONE 'Asia/Seoul')::date AS effective_from,
                       p.ends_at AS effective_to
                FROM financial.recurring_pattern p WHERE p.pattern_status IN ('CONFIRMED', 'MODIFIED')
                """, "p", "p.recurring_pattern_id");
        String settlements = rows(scope, """
                SELECT s.settlement_expectation_id AS id, s.settlement_status,
                    (SELECT COALESCE(jsonb_agg(jsonb_build_array(m.actual_cash_flow_event_id,m.matched_amount,m.match_status)
                        ORDER BY m.settlement_match_id),'[]'::jsonb) FROM financial.settlement_match m
                        WHERE m.settlement_expectation_id=s.settlement_expectation_id) AS matches
                FROM financial.settlement_expectation s WHERE TRUE
                """, "s", "s.settlement_expectation_id");
        Map<String, String> components = new TreeMap<>();
        // Reuse capture projections: loan ownership is business-wide; held-card evidence is store-scoped.
        // Observation timestamps never enter the hash, but revision-bound public references do.
        components.put("debt", hash(json.writeValueAsString(debt.read(scope))));
        components.put("heldCards", hash(json.writeValueAsString(baseline.heldCards(scope, asOf))));
        components.put("accounts", hash(accounts));
        components.put("flows", hash(flows));
        components.put("corrections", hash(corrections));
        components.put("patterns", hash(patterns));
        components.put("settlements", hash(settlements));
        components.put("baselinePos", hash(rows(scope, """
                SELECT p.pos_daily_sales_id AS id,p.data_source_id,p.source_record_id,p.sales_date,p.payment_method,
                    p.net_sales_amount,p.is_business_day,p.store_id,
                    GREATEST(p.created_at,p.updated_at,s.received_at,s.updated_at) AT TIME ZONE 'UTC' AS known_at
                FROM financial.pos_daily_sales p LEFT JOIN financial.source_record s ON s.source_record_id=p.source_record_id
                WHERE TRUE
                """, "p", "p.pos_daily_sales_id")));
        // Twin assumptions are exact-scope, unlike shared cash/pattern inputs.
        String assumptions = jdbc.sql("""
                SELECT COALESCE(jsonb_agg(to_jsonb(a) ORDER BY a.id),'[]'::jsonb)::text FROM (
                  SELECT a.twin_assumption_id AS id,a.twin_version_id,a.assumption_type,a.value_type,a.amount_value,a.rate_value,a.text_value,
                    a.effective_from AT TIME ZONE 'UTC' AS effective_from,a.effective_to AT TIME ZONE 'UTC' AS effective_to,
                    a.assumption_source,a.created_at AT TIME ZONE 'UTC' AS created_at,a.created_by_user_id
                  FROM financial.financial_twin_assumption a
                  JOIN financial.financial_twin_version v ON v.twin_version_id=a.twin_version_id
                  JOIN financial.financial_twin t ON t.financial_twin_id=v.financial_twin_id
                  WHERE t.business_id=:businessId AND t.store_id IS NOT DISTINCT FROM CAST(:storeId AS BIGINT)
                ) a
                """).param("businessId",scope.businessId()).param("storeId",scope.storeId()).query(String.class).single();
        var approved=jdbc.sql("""
                SELECT a.assumption_version FROM financial.twin_approved_assumption a
                JOIN financial.financial_twin_version v USING(twin_version_id)
                JOIN financial.financial_twin t USING(financial_twin_id)
                WHERE t.business_id=:businessId AND t.store_id IS NOT DISTINCT FROM CAST(:storeId AS BIGINT)
                ORDER BY v.version_no DESC LIMIT 1
                """).param("businessId",scope.businessId()).param("storeId",scope.storeId()).query(String.class).optional();
        components.put("baselineAssumptions",approved.orElseGet(()->hash(assumptions)));
        components.put("baselineSettlementTerms",hash(rows(scope,"""
                SELECT concat(s.store_id,':',s.pos_source_id,':',s.bank_source_id) AS id,s.store_id,s.bank_source_id,s.version,s.status,s.approved_rate,s.approved_lag_days,
                    s.decided_at AT TIME ZONE 'UTC' AS decided_at,s.decided_by
                FROM financial.settlement_assumption s WHERE TRUE
                ""","s","s.pos_source_id,s.bank_source_id")));
        components.put("baselineModel", hash("baseline-input-v1/" + new com.ssafy.apseogage.financial.twin.domain.RevenueForecaster()
                .forecast(java.time.Instant.EPOCH,java.util.List.of(),Map.of()).modelVersion()));
        String encoded = json.writeValueAsString(components);
        return new State(hash(encoded), encoded, accounts, asOf);
    }

    public State withApproved(State state,String contentHash) {
        var components=new TreeMap<String,String>();
        json.readTree(state.components()).properties().forEach(e->components.put(e.getKey(),e.getValue().asString()));
        components.put("baselineAssumptions",contentHash);
        String encoded=json.writeValueAsString(components);
        return new State(hash(encoded),encoded,state.accounts(),state.asOf());
    }

    public String reason(String previousComponents, State current) {
        if (previousComponents == null) return "INITIAL_SYNC";
        var before = json.readTree(previousComponents);
        var after = json.readTree(current.components());
        if (!before.path("baselineAssumptions").equals(after.path("baselineAssumptions"))
                || !before.path("baselineSettlementTerms").equals(after.path("baselineSettlementTerms"))) return "ASSUMPTION_CHANGE";
        if (!before.path("patterns").equals(after.path("patterns"))
                || !before.path("corrections").equals(after.path("corrections"))) return "USER_CORRECTION";
        if (!before.path("settlements").equals(after.path("settlements"))) return "RECONCILIATION";
        return "INCREMENTAL_SYNC";
    }

    private String rows(TwinScope scope, String select, String alias, String order) {
        String query = "SELECT COALESCE(jsonb_agg(to_jsonb(inputs) ORDER BY inputs.id), '[]'::jsonb)::text FROM ("
                + select + " AND " + alias + ".business_id = :businessId AND (CAST(:storeId AS BIGINT) IS NULL OR "
                + alias + ".store_id = :storeId OR " + alias + ".store_id IS NULL) ORDER BY " + order + ") inputs";
        return jdbc.sql(query).param("businessId", scope.businessId()).param("storeId", scope.storeId())
                .query(String.class).single();
    }

    private static String hash(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is required", unavailable);
        }
    }
}
