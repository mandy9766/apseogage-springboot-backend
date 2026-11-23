package com.ssafy.apseogage.simulation.optimization.domain;

import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.List;

/** The candidate month anchors the complete frozen execution pattern, never a replacement single run. */
public final class PlacementSchedule {
    private PlacementSchedule() {}

    public static List<YearMonth> at(CardSnapshot card, YearMonth firstMonth) {
        var original = card.distinctExecutionMonths();
        if (original.isEmpty()) return List.of(firstMonth);
        long shift = ChronoUnit.MONTHS.between(original.getFirst(), firstMonth);
        return original.stream().map(month -> month.plusMonths(shift)).toList();
    }

    public static boolean allowed(CardSnapshot card, YearMonth firstMonth) {
        var allowed = card.allowedMonths().stream().map(CardSnapshot.AllowedMonth::month).toList();
        var months = at(card, firstMonth);
        if (!allowed.containsAll(months)) return false;
        int duration = card.runDurationMonths() == null ? 1 : card.runDurationMonths();
        for (int i = 1; i < months.size(); i++) {
            if (ChronoUnit.MONTHS.between(months.get(i - 1), months.get(i)) < duration) return false;
        }
        return true;
    }
}
