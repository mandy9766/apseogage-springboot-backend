package com.ssafy.apseogage.simulation.optimization.application;

import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import com.ssafy.apseogage.simulation.optimization.domain.PlacementSchedule;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Additive CARD-07 material assembled exclusively from the calculation's immutable inputs. */
public record PlacementApproval(Source source, OperatingPolicy operatingPolicy, List<Move> moves) {
    public record Source(long scenarioVersion, long twinVersion, String engineVersion, String policyVersion) {}
    public record Move(String cardId, String scheduleMode, List<String> executionMonths,
                       List<String> allowedMonths, int runDurationMonths) {}

    public static PlacementApproval of(long scenarioVersion, long twinVersion, String engineVersion,
            OperatingPolicy policy, Map<String, String> assignments, Map<String, CardSnapshot> cards) {
        if (policy == null || engineVersion == null) return null;
        List<Move> moves = new ArrayList<>();
        for (var entry : assignments.entrySet()) {
            CardSnapshot card = cards.get(entry.getKey());
            if (card == null || card.locked() || !"AUTO_PLACED".equals(card.scheduleMode())
                    || card.runDurationMonths() == null) return null;
            YearMonth start = YearMonth.parse(entry.getValue());
            if (!PlacementSchedule.allowed(card, start)) return null;
            moves.add(new Move(card.cardId(), card.scheduleMode(),
                    PlacementSchedule.at(card, start).stream().map(YearMonth::toString).toList(),
                    card.allowedMonths().stream().map(CardSnapshot.AllowedMonth::month).distinct().sorted()
                            .map(YearMonth::toString).toList(), card.runDurationMonths()));
        }
        return new PlacementApproval(new Source(scenarioVersion, twinVersion, engineVersion, policy.policyVersion()),
                policy, List.copyOf(moves));
    }
}
