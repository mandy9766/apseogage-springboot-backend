package com.ssafy.apseogage.financial.twin.infrastructure;

import com.ssafy.apseogage.financial.transaction.domain.RecurrenceRule;
import com.ssafy.apseogage.financial.twin.domain.BaselineInput.ScheduledCash;
import com.ssafy.apseogage.financial.twin.domain.PlannedCashProjector;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

@Repository
public class PlannedCashSnapshotReader {
    private final JdbcClient jdbc;
    private final ObjectMapper json;
    public PlannedCashSnapshotReader(JdbcClient jdbc, ObjectMapper json) { this.jdbc=jdbc; this.json=json; }

    public List<ScheduledCash> read(long versionId, Instant asOf) {
        return details(versionId,asOf).stream().map(PlannedFlow::cash).toList();
    }

    public record PlannedFlow(ScheduledCash cash, String category, String displayName, String description) {}

    public List<PlannedFlow> details(long versionId, Instant asOf) {
        return jdbc.sql("""
                SELECT source_public_id, direction, amount, expected_at, planned_schedule::text, category, display_name, description
                FROM financial.financial_twin_cash_flow
                WHERE twin_version_id=:version AND flow_status='PLANNED' AND source_type='USER'
                  AND planned_schedule IS NOT NULL AND affects_cash_balance=true AND source_known_at<=:asOf
                  AND (category IS NULL OR category<>'INTERNAL_TRANSFER')
                ORDER BY source_cash_flow_event_id
                """).param("version",versionId).param("asOf",asOf.atOffset(ZoneOffset.UTC))
                .query((rs,n)->{
                    var schedule=json.readTree(rs.getString(5));
                    if (!schedule.has("recurrence")) throw new IllegalArgumentException("Uncaptured planned recurrence");
                    var recurrence=schedule.get("recurrence");
                    var rule=recurrence.isNull()?null:json.treeToValue(recurrence,RecurrenceRule.class);
                    var category=rs.getString(6);
                    var displayName=rs.getString(7);
                    var description=rs.getString(8);
                    return new PlannedCashProjector().project(rs.getString(1),rs.getString(2),rs.getLong(3),
                            rs.getObject(4,OffsetDateTime.class).atZoneSameInstant(ZoneId.of("Asia/Seoul")).toLocalDate(),rule,asOf)
                            .stream().map(cash->new PlannedFlow(cash,category,displayName,description)).toList();
                }).list().stream().flatMap(List::stream).toList();
    }
}
