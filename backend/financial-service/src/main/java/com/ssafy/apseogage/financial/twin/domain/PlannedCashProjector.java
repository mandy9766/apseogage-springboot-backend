package com.ssafy.apseogage.financial.twin.domain;

import com.ssafy.apseogage.financial.transaction.domain.RecurrenceRule;
import com.ssafy.apseogage.financial.twin.domain.BaselineInput.*;
import java.time.*;
import java.util.*;

/** Expands only explicitly frozen user dates, without inferring revenue, costs or payment matches. */
public final class PlannedCashProjector {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    public List<ScheduledCash> project(String key, String direction, long amount, LocalDate plannedAt,
            RecurrenceRule recurrence, Instant asOf) {
        Objects.requireNonNull(plannedAt);
        if (key == null || !key.startsWith("cfe_")) throw new IllegalArgumentException("Missing planned public ID");
        if (recurrence == null) return List.of(flow(key, direction, amount, plannedAt));
        var today = asOf.atZone(SEOUL).toLocalDate();
        var base = YearMonth.from(today);
        var start = recurrence.effectiveFrom() == null ? plannedAt : recurrence.effectiveFrom();
        var result = new ArrayList<ScheduledCash>();
        for (int i=0; i<12; i++) {
            var month = base.plusMonths(i);
            var date = month.atDay(Math.min(recurrence.dayOfMonth(), month.lengthOfMonth()));
            if (date.isBefore(today) || date.isBefore(start)
                    || recurrence.effectiveTo() != null && date.isAfter(recurrence.effectiveTo())) continue;
            result.add(flow(key + ":" + date, direction, amount, date));
        }
        return List.copyOf(result);
    }

    private ScheduledCash flow(String key, String direction, long amount, LocalDate date) {
        return new ScheduledCash(key, direction, amount, date.atStartOfDay(SEOUL).toInstant(), Reconciliation.UNMATCHED, true);
    }
}
