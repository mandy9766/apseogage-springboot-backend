package com.ssafy.apseogage.financial.twin.infrastructure;

import java.time.*;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Reads only immutable cash-flow copies; never joins the live transaction table. */
@Repository
public class TwinMonthDetailRepository {
    private final JdbcClient jdbc;
    public TwinMonthDetailRepository(JdbcClient jdbc){this.jdbc=jdbc;}

    public record Totals(long cashIn,long cashOut,long transactionCount) {}
    public record Row(String id,Instant occurredAt,String direction,long amount,String category,String displayName) {}

    public Totals totals(long versionId,Instant from,Instant until,Instant asOf) {
        return jdbc.sql("""
            SELECT COALESCE(SUM(amount) FILTER (WHERE direction='IN'),0) cash_in,
                   COALESCE(SUM(amount) FILTER (WHERE direction='OUT'),0) cash_out,
                   COUNT(*) transaction_count
              FROM financial.financial_twin_cash_flow
             WHERE twin_version_id=:id AND flow_status='OBSERVED' AND affects_cash_balance=true
               AND (category IS NULL OR category<>'INTERNAL_TRANSFER')
               AND occurred_at>=:from AND occurred_at<:until AND occurred_at<=:asOf
               AND source_known_at<=:asOf
            """).param("id",versionId).param("from",at(from)).param("until",at(until)).param("asOf",at(asOf))
            .query((rs,n)->new Totals(rs.getLong(1),rs.getLong(2),rs.getLong(3))).single();
    }

    public long count(long versionId,Instant from,Instant until,Instant asOf,String direction) {
        return jdbc.sql("""
            SELECT COUNT(*) FROM financial.financial_twin_cash_flow
             WHERE twin_version_id=:id AND flow_status='OBSERVED' AND affects_cash_balance=true
               AND (category IS NULL OR category<>'INTERNAL_TRANSFER')
               AND occurred_at>=:from AND occurred_at<:until AND occurred_at<=:asOf
               AND source_known_at<=:asOf AND (:direction='ALL' OR direction=:direction)
            """).param("id",versionId).param("from",at(from)).param("until",at(until)).param("asOf",at(asOf))
            .param("direction",direction).query(Long.class).single();
    }

    public List<Row> page(long versionId,Instant from,Instant until,Instant asOf,String direction,long offset,int size) {
        return jdbc.sql("""
            SELECT source_public_id,occurred_at,direction,amount,category,display_name
              FROM financial.financial_twin_cash_flow
             WHERE twin_version_id=:id AND flow_status='OBSERVED' AND affects_cash_balance=true
               AND (category IS NULL OR category<>'INTERNAL_TRANSFER')
               AND occurred_at>=:from AND occurred_at<:until AND occurred_at<=:asOf
               AND source_known_at<=:asOf AND (:direction='ALL' OR direction=:direction)
             ORDER BY occurred_at DESC,source_public_id ASC NULLS LAST,twin_cash_flow_id ASC
             LIMIT :size OFFSET :offset
            """).param("id",versionId).param("from",at(from)).param("until",at(until)).param("asOf",at(asOf))
            .param("direction",direction).param("size",size).param("offset",offset)
            .query((rs,n)->new Row(rs.getString(1),rs.getObject(2,OffsetDateTime.class).toInstant(),
                rs.getString(3),rs.getLong(4),rs.getString(5),rs.getString(6))).list();
    }
    private static OffsetDateTime at(Instant value){return value.atOffset(ZoneOffset.UTC);}
}
