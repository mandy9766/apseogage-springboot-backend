package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.financial.transaction.domain.RecurrenceRule;
import com.ssafy.apseogage.financial.twin.domain.PlannedCashProjector;
import com.ssafy.apseogage.financial.twin.domain.BaselineInput.ScheduledCash;
import java.time.*;
import org.junit.jupiter.api.Test;

class PlannedCashProjectorTest {
    private static final ZoneId SEOUL=ZoneId.of("Asia/Seoul");
    private final PlannedCashProjector projector=new PlannedCashProjector();
    private Instant asOf(LocalDate date) { return date.atTime(15,30).atZone(SEOUL).toInstant(); }
    @Test void monthlyUsesCalendarEndIncludingLeapFebruaryAndInclusiveDates() {
        var from=LocalDate.of(2028,1,31);var through=LocalDate.of(2028,3,31);
        var rows=projector.project("cfe_a","OUT",300,from,RecurrenceRule.monthly(31,from,through),asOf(from));
        assertThat(rows).extracting(r->r.dueAt().atZone(SEOUL).toLocalDate())
                .containsExactly(from,LocalDate.of(2028,2,29),through);
        assertThat(rows).allMatch(r->r.userPlanned() && r.pendingAt(asOf(from)));
    }
    @Test void noEndIsBoundedToTwelveMonthsWithoutHistoricalMonthlyOccurrences() {
        var today=LocalDate.of(2027,2,15);
        var rows=projector.project("cfe_b","IN",300,LocalDate.of(2020,1,1),RecurrenceRule.monthly(31,null,null),asOf(today));
        assertThat(rows).hasSize(12);
        assertThat(rows.getFirst().sourceKey()).isEqualTo("cfe_b:2027-02-28");
        assertThat(rows.getLast().sourceKey()).isEqualTo("cfe_b:2028-01-31");
        assertThat(projector.project("cfe_b","IN",300,today.plusYears(2),RecurrenceRule.monthly(31,null,null),asOf(today))).isEmpty();
    }
    @Test void passedMonthlyOccurrenceIsNotCarriedForwardAndFuturePeriodBoundsApply() {
        var today=LocalDate.of(2026,9,19);
        var rows=projector.project("cfe_c","IN",0,today,RecurrenceRule.monthly(1,today,LocalDate.of(2026,11,1)),asOf(today));
        assertThat(rows).extracting(ScheduledCash::sourceKey).containsExactly("cfe_c:2026-10-01","cfe_c:2026-11-01");
    }
    @Test void singlePastIsRetainedForResolutionWhileTodayHasDayPrecision() {
        var today=LocalDate.of(2026,9,19);
        var past=projector.project("cfe_d","OUT",1,today.minusDays(1),null,asOf(today)).getFirst();
        var current=projector.project("cfe_e","OUT",1,today,null,asOf(today)).getFirst();
        assertThat(past.pendingAt(asOf(today))).isFalse();
        assertThat(current.pendingAt(asOf(today))).isTrue();
        assertThatThrownBy(()->projector.project(null,"IN",1,today,null,asOf(today))).isInstanceOf(IllegalArgumentException.class);
    }
}
