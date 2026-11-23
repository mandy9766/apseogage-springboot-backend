package com.ssafy.apseogage.simulation.card.domain;

import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import static com.ssafy.apseogage.simulation.common.error.ErrorCode.*;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Input checks only: an empty issue list does not establish Twin/cost/Engine eligibility. */
public final class CardExecutionValidator {
    private CardExecutionValidator() {}

    /** Supplied by the trusted snapshot reader, never inferred from a draft's missing fields. */
    public enum InputOrigin { CURRENT, LEGACY }
    public record Issue(ErrorCode code, String field) {}

    public static List<Issue> validate(CardSnapshot card, YearMonth baseMonth, InputOrigin origin) {
        Objects.requireNonNull(card, "card");
        Objects.requireNonNull(baseMonth, "fixed Twin baseMonth");
        Objects.requireNonNull(origin, "verified input origin");
        if (!card.enabled()) return List.of();

        var issues = new LinkedHashSet<Issue>();
        var active = card.effects().stream().filter(e -> !Boolean.FALSE.equals(e.enabled())).toList();
        if (active.isEmpty()) issues.add(new Issue(INCOMPLETE_CARD_EXISTS, "effects"));
        else {
            try {
                // Validate a copy so disabled legacy values do not block execution; never rewrite the stored list.
                CardInputValidator.validateValues(card.toBuilder().effects(active).build());
            } catch (BusinessException ex) {
                issues.add(new Issue(ex.errorCode(), "card"));
            }
        }
        for (String field : CardInputValidator.missingFields(card)) {
            var code = origin == InputOrigin.LEGACY && legacyMetadata(field)
                    ? LEGACY_CARD_RECONFIRMATION_REQUIRED : INCOMPLETE_CARD_EXISTS;
            issues.add(new Issue(code, field));
        }
        if (card.allowedMonthStart() != null || card.allowedMonthEnd() != null) {
            // Legacy range/list precedence is unresolved. Do not silently discard a stored constraint.
            issues.add(new Issue(origin == InputOrigin.LEGACY ? LEGACY_CARD_RECONFIRMATION_REQUIRED
                    : INCOMPLETE_CARD_EXISTS, "allowedMonthRangeReview"));
        }
        // BR-047 · OQ-059 D3: an effect starting or running past the window is not an error — those months are not calculated.
        checkRuns(card, baseMonth, issues);
        return List.copyOf(issues);
    }

    private static boolean legacyMetadata(String field) {
        if (Set.of("runDurationMonths", "scheduleMode").contains(field)) return true;
        int dot = field.indexOf('.');
        return field.startsWith("effects[") && dot >= 0 && Set.of("enabled", "effectRole", "direction",
                "valueOperation", "scope", "changeCause", "periodAnchor", "startOffsetMonths", "durationMonths",
                "rateBasis", "effectTypeReview", "unitReview").contains(field.substring(dot + 1));
    }

    private static void checkRuns(CardSnapshot card, YearMonth baseMonth, Set<Issue> issues) {
        var allowed = new HashSet<YearMonth>();
        for (var month : card.allowedMonths()) if (month.month() != null) allowed.add(month.month());
        Integer duration = card.runDurationMonths();
        if (duration != null && (duration < 1 || duration > 12)) issues.add(new Issue(INVALID_EXECUTION_MONTHS, "runDurationMonths"));
        // BR-047: one run per card. Legacy repeated runs must be re-saved as candidates.
        if (card.executionMonths().size() > 1) issues.add(new Issue(INVALID_EXECUTION_MONTHS, "executionMonths"));
        for (int i = 0; i < card.executionMonths().size(); i++) {
            var month = card.executionMonths().get(i).month();
            String field = "executionMonths[" + i + "].month";
            if (month == null) {
                issues.add(new Issue(INCOMPLETE_CARD_EXISTS, field));
                continue;
            }
            long offset = ChronoUnit.MONTHS.between(baseMonth, month);
            if (offset < 0 || offset >= 12
                    // 잠근 카드는 후보 밖 달에 둘 수 있다 (BR-041, 2026-09-25) — 탐색은 잠긴 카드를 고정으로 둔다.
                    || ("AUTO_PLACED".equals(card.scheduleMode()) && !card.locked() && !allowed.isEmpty() && !allowed.contains(month))) {
                issues.add(new Issue(INVALID_EXECUTION_MONTHS, field));
            }
        }
    }
}
