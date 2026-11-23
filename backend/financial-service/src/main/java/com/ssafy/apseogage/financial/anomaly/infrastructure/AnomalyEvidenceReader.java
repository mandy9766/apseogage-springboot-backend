package com.ssafy.apseogage.financial.anomaly.infrastructure;

import com.ssafy.apseogage.financial.twin.domain.*;
import com.ssafy.apseogage.financial.twin.domain.BaselineInput.PosObservation;
import java.time.*;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

/** Only Financial-owned rows, read inside the writer's repeatable-read capture transaction. */
@Repository
public class AnomalyEvidenceReader {
    public static final ZoneId KST=ZoneId.of("Asia/Seoul");
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    public AnomalyEvidenceReader(JdbcTemplate jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
    public record Cash(String id,LocalDate date,String direction,long amount,String category) {}
    public record MerchantExpense(String id,LocalDate date,long amount,String merchant) {}
    public record Recurring(String id,long before,long current) {}
    public record Settlement(String id,String cashId,long expected,Long matched,LocalDate due,String status) {}
    public record Facts(List<PosObservation> pos,List<Cash> cash,List<Recurring> recurring,List<Settlement> settlements,
        boolean currentMonthCovered,boolean previousMonthCovered,Long priorForecast,List<MerchantExpense> merchantExpenses) {
        public Facts(List<PosObservation> pos,List<Cash> cash,List<Recurring> recurring,List<Settlement> settlements,
            boolean currentMonthCovered,boolean previousMonthCovered,Long priorForecast) {
            this(pos,cash,recurring,settlements,currentMonthCovered,previousMonthCovered,priorForecast,List.of());
        }
    }

    public Facts read(TwinScope scope,long version,Instant asOf) {
        LocalDate today=asOf.atZone(KST).toLocalDate();
        YearMonth month=YearMonth.from(today).minusMonths(1);
        String snapshot=jdbc.queryForObject("SELECT input_snapshot::text FROM financial.financial_twin_baseline WHERE twin_version_id=?",String.class,version);
        var root=json.readTree(snapshot); var observed=root.has("observation")?root.get("observation"):root;
        BaselineInput input=json.treeToValue(observed,BaselineInput.class);
        if(input.businessId()!=scope.businessId() || !Objects.equals(input.storeId(),scope.storeId()))throw new IllegalArgumentException("Anomaly snapshot scope mismatch");
        var cash=jdbc.query("""
            SELECT f.source_public_id,f.occurred_at,f.direction,f.amount,f.category
            FROM financial.financial_twin_cash_flow f JOIN financial.cash_flow_event e ON e.cash_flow_event_id=f.source_cash_flow_event_id
            WHERE f.twin_version_id=? AND e.business_id=? AND e.store_id=?
              AND f.flow_status='OBSERVED' AND f.affects_cash_balance AND f.source_type='BANK'
              AND f.source_known_at<=? AND f.occurred_at<? AND f.occurred_at>=?
              AND f.classification_source<>'UNCLASSIFIED' AND f.user_confirmed AND f.category NOT IN ('UNKNOWN','UNCLASSIFIED','INTERNAL_TRANSFER') AND f.event_type<>'INTERNAL_TRANSFER'
            ORDER BY f.occurred_at,f.source_public_id
            """,(r,n)->new Cash(r.getString(1),r.getObject(2,OffsetDateTime.class).atZoneSameInstant(KST).toLocalDate(),r.getString(3),r.getLong(4),r.getString(5)),
            version,scope.businessId(),scope.storeId(),at(asOf),at(today.atStartOfDay(KST).toInstant()),at(month.minusMonths(1).atDay(1).atStartOfDay(KST).toInstant()));
        // Compare only the same confirmed pattern in the immediately previous frozen version.
        var recurring=jdbc.query("""
            SELECT p.source_pattern_public_id,old.average_amount,p.average_amount
            FROM financial.financial_twin_pattern p
            JOIN financial.recurring_pattern source ON source.recurring_pattern_id=p.source_recurring_pattern_id
            JOIN financial.financial_twin_version current ON current.twin_version_id=p.twin_version_id
            JOIN financial.financial_twin_pattern old ON old.source_recurring_pattern_id=p.source_recurring_pattern_id
              AND old.twin_version_id=(SELECT v.twin_version_id FROM financial.financial_twin_version v
                WHERE v.financial_twin_id=current.financial_twin_id AND v.version_no<current.version_no ORDER BY v.version_no DESC LIMIT 1)
            WHERE p.twin_version_id=? AND source.business_id=? AND source.store_id=? AND p.direction='OUT'
              AND old.category IS NOT DISTINCT FROM p.category AND old.direction='OUT' AND p.frequency='MONTHLY' AND old.frequency=p.frequency AND p.interval_value=1 AND old.interval_value=1
            """,(r,n)->new Recurring(r.getString(1),r.getLong(2),r.getLong(3)),version,scope.businessId(),scope.storeId());
        var settlements=jdbc.query("""
            SELECT s.public_id,e.public_id,s.expected_net_amount,m.matched,s.expected_settlement_at,s.settlement_status
            FROM financial.settlement_expectation s JOIN financial.cash_flow_event e ON e.cash_flow_event_id=s.cash_flow_event_id
              AND e.business_id=s.business_id AND e.store_id=s.store_id
            LEFT JOIN LATERAL(SELECT sum(sm.matched_amount)::bigint matched FROM financial.settlement_match sm
                WHERE sm.business_id=s.business_id AND sm.settlement_expectation_id=s.settlement_expectation_id AND sm.match_status<>'UNMATCHED') m ON true
            WHERE s.business_id=? AND s.store_id=? AND NOT e.is_excluded AND s.updated_at<=? AND e.updated_at<=?
              AND s.expected_settlement_at IS NOT NULL AND s.settlement_status<>'MATCHED'
            ORDER BY s.settlement_expectation_id
            """,(r,n)->new Settlement(r.getString(1),r.getString(2),r.getLong(3),(Long)r.getObject(4),
            r.getObject(5,OffsetDateTime.class).atZoneSameInstant(KST).toLocalDate(),r.getString(6)),scope.businessId(),scope.storeId(),at(asOf),at(asOf));
        return new Facts(input.posObservations(),cash,recurring,settlements,covered(scope,month,asOf),covered(scope,month.minusMonths(1),asOf),forecast(scope,month),merchantExpenses(scope,version,asOf));
    }
    // Compare observed withdrawals by the frozen counterparty name, without treating an AI
    // category suggestion as user confirmation. CopyCashFlows already omits excluded events.
    private List<MerchantExpense> merchantExpenses(TwinScope scope,long version,Instant asOf) {
        LocalDate today=asOf.atZone(KST).toLocalDate();
        return jdbc.query("""
            SELECT f.source_public_id,f.occurred_at,f.amount,btrim(f.display_name)
            FROM financial.financial_twin_cash_flow f
            JOIN financial.cash_flow_event e ON e.cash_flow_event_id=f.source_cash_flow_event_id
            WHERE f.twin_version_id=? AND e.business_id=? AND e.store_id=?
              AND f.flow_status='OBSERVED' AND f.affects_cash_balance AND f.source_type='BANK'
              AND f.direction='OUT' AND f.amount>0 AND NULLIF(btrim(f.display_name),'') IS NOT NULL
              AND f.source_known_at<=? AND f.occurred_at<? AND f.occurred_at>=?
              AND f.event_type<>'INTERNAL_TRANSFER'
              AND COALESCE(f.category,'UNKNOWN') NOT IN ('INTERNAL_TRANSFER','OWNER_WITHDRAWAL','LOAN','LOAN_PRINCIPAL','LOAN_INTEREST','DEBT_PRINCIPAL','FINANCE_COST','CARD_PAYMENT')
            ORDER BY f.occurred_at,f.source_public_id
            """,(r,n)->new MerchantExpense(r.getString(1),r.getObject(2,OffsetDateTime.class).atZoneSameInstant(KST).toLocalDate(),r.getLong(3),r.getString(4)),
            version,scope.businessId(),scope.storeId(),at(asOf),at(today.atStartOfDay(KST).toInstant()),
            at(today.minusDays(29).atStartOfDay(KST).toInstant()));
    }
    private boolean covered(TwinScope scope,YearMonth month,Instant asOf) {
        var from=month.atDay(1).atStartOfDay(KST).toOffsetDateTime(); var through=month.plusMonths(1).atDay(1).atStartOfDay(KST).toOffsetDateTime();
        // A common account cannot be allocated to this store without an approved attribution.
        if(Boolean.TRUE.equals(jdbc.queryForObject("""
          SELECT EXISTS(SELECT 1 FROM financial.data_source WHERE business_id=? AND store_id IS NULL AND source_type='BANK_ACCOUNT')
            OR EXISTS(SELECT 1 FROM financial.cash_flow_event WHERE business_id=? AND store_id IS NULL
              AND source_type='BANK' AND flow_status='OBSERVED' AND NOT is_excluded AND occurred_at>=? AND occurred_at<?)
          """,Boolean.class,scope.businessId(),scope.businessId(),from,through)))return false;
        // An explicit completed collection interval is necessary; a first/last transaction is not coverage.
        Boolean complete=jdbc.queryForObject("""
          SELECT count(*)>0 AND bool_and(COALESCE(connection_status='CONNECTED' AND last_error_code IS NULL
            AND collection_start_at<=? AND collection_end_at>=? AND updated_at<=?,false))
          FROM financial.data_source WHERE business_id=? AND store_id=? AND source_type='BANK_ACCOUNT'
          """,Boolean.class,from,through,at(asOf),scope.businessId(),scope.storeId());
        if(!Boolean.TRUE.equals(complete))return false;
        return Boolean.FALSE.equals(jdbc.queryForObject("""
          SELECT EXISTS(SELECT 1 FROM financial.cash_flow_event WHERE business_id=? AND store_id=? AND NOT is_excluded
            AND flow_status='OBSERVED' AND source_type='BANK' AND occurred_at>=? AND occurred_at<?
            AND (category IS NULL OR category IN ('UNKNOWN','UNCLASSIFIED') OR classification_source='UNCLASSIFIED' OR NOT user_confirmed))
          """,Boolean.class,scope.businessId(),scope.storeId(),from,through));
    }
    private record Forecast(String snapshot,boolean monthlyReady) {}
    private Long forecast(TwinScope scope,YearMonth month) {
        var snapshots=jdbc.query("""
          SELECT b.forecast_snapshot::text,
            b.input_snapshot #> '{approvedBaseline,readiness,monthly}' = 'true'::jsonb
          FROM financial.financial_twin_baseline b
          JOIN financial.financial_twin_version v USING(twin_version_id) JOIN financial.financial_twin t USING(financial_twin_id)
          WHERE t.business_id=? AND t.store_id=? AND v.as_of_at<? AND b.schema_version=2
          AND NOT EXISTS(SELECT 1 FROM financial.financial_twin_cash_flow f
            LEFT JOIN financial.cash_flow_event e ON e.cash_flow_event_id=f.source_cash_flow_event_id
            WHERE f.twin_version_id=v.twin_version_id AND (e.store_id IS NULL OR e.store_id<>t.store_id))
          AND NOT EXISTS(SELECT 1 FROM financial.financial_twin_pattern p
            LEFT JOIN financial.recurring_pattern r ON r.recurring_pattern_id=p.source_recurring_pattern_id
            WHERE p.twin_version_id=v.twin_version_id AND (r.store_id IS NULL OR r.store_id<>t.store_id))
          ORDER BY v.as_of_at DESC,v.version_no DESC LIMIT 1
          """,(r,n)->new Forecast(r.getString(1),r.getBoolean(2)),scope.businessId(),scope.storeId(),month.atDay(1).atStartOfDay(KST).toOffsetDateTime());
        // Observation coverage is not forecast readiness. Approved calculations can have
        // incomplete historical cash coverage; actual-month completeness is checked separately.
        // Do not fall back to an older forecast when the last eligible snapshot is not ready.
        if(snapshots.isEmpty() || !snapshots.getFirst().monthlyReady())return null;
        var projection=json.readValue(snapshots.getFirst().snapshot(),BaselineProjection.class);
        if(projection.monthlyBaseline()==null)return null;
        return projection.monthlyBaseline().stream().filter(m->month.toString().equals(m.month()) && m.cashIn()!=null && m.cashOut()!=null)
          .map(m->Math.subtractExact(m.cashIn(),m.cashOut())).findFirst().orElse(null);
    }
    public static OffsetDateTime at(Instant instant){return instant.atOffset(ZoneOffset.UTC);}
}
