package com.ssafy.apseogage.financial.twin.domain;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class SeasonalRevenueModelTest {
    private static final LocalDate ORIGIN=LocalDate.of(2026,9,1);
    private static Map<LocalDate,RevenueForecaster.SalesDay> series(boolean seasonal) {
        var result=new TreeMap<LocalDate,RevenueForecaster.SalesDay>();
        for(var day=ORIGIN.minusYears(2);day.isBefore(ORIGIN);day=day.plusDays(1)) {
            boolean open=day.getDayOfWeek()!=DayOfWeek.MONDAY;
            long amount=!open?0:(seasonal && day.getMonthValue()>=6 && day.getMonthValue()<=8?200_000:100_000);
            result.put(day,new RevenueForecaster.SalesDay(day,amount,true,open,day.plusDays(1).atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant()));
        }
        return result;
    }
    @Test void learnsSeasonAndClosureWithoutGeneratorConstants() {
        var fit=SeasonalRevenueModel.fit(series(true),ORIGIN).orElseThrow();
        assertThat(fit.daily().apply(LocalDate.of(2027,7,6))).isCloseTo(new BigDecimal("200000"),within(new BigDecimal("2")));
        assertThat(fit.daily().apply(LocalDate.of(2027,1,5))).isCloseTo(new BigDecimal("100000"),within(new BigDecimal("2")));
        assertThat(fit.daily().apply(LocalDate.of(2027,7,5))).isZero();
    }
    @Test void flatSeriesHasNoInventedAnnualWave() {
        var fit=SeasonalRevenueModel.fit(series(false),ORIGIN).orElseThrow();
        assertThat(fit.daily().apply(LocalDate.of(2027,1,5))).isEqualByComparingTo(fit.daily().apply(LocalDate.of(2027,7,6)));
    }
    @Test void excludesFutureAndLateKnownObservations() {
        var original=series(true);var dirty=new TreeMap<>(original);
        dirty.put(ORIGIN.plusMonths(1),new RevenueForecaster.SalesDay(ORIGIN.plusMonths(1),999999999,true,true,Instant.EPOCH));
        assertThat(SeasonalRevenueModel.fit(dirty,ORIGIN).orElseThrow().daily().apply(ORIGIN.plusMonths(10)))
            .isEqualByComparingTo(SeasonalRevenueModel.fit(original,ORIGIN).orElseThrow().daily().apply(ORIGIN.plusMonths(10)));
        original.replaceAll((d,v)->new RevenueForecaster.SalesDay(d,v.revenue(),true,v.open(),ORIGIN.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant()));
        assertThat(SeasonalRevenueModel.fit(original,ORIGIN)).isEmpty();
    }
    @Test void missingDaysCannotBecomeClosuresOrAnnualEvidence() {
        var incomplete=series(true);incomplete.entrySet().removeIf(e->e.getKey().getDayOfWeek()==DayOfWeek.MONDAY);
        assertThat(SeasonalRevenueModel.fit(incomplete,ORIGIN)).isEmpty();
        var shortHistory=series(true);shortHistory.keySet().removeIf(d->d.isBefore(ORIGIN.minusMonths(11)));
        assertThat(SeasonalRevenueModel.fit(shortHistory,ORIGIN)).isEmpty();
    }
    @Test void scalesRecentLevelWithoutDoublingRecentSummer() {
        var input=series(true);input.replaceAll((d,v)->new RevenueForecaster.SalesDay(d,d.isBefore(ORIGIN.minusYears(1))?v.revenue():v.revenue()*2,v.complete(),v.open(),v.knownAt()));
        var fit=SeasonalRevenueModel.fit(input,ORIGIN).orElseThrow();
        assertThat(fit.daily().apply(LocalDate.of(2027,1,5))).isCloseTo(new BigDecimal("200000"),within(new BigDecimal("2")));
    }
    @Test void forecasterComparesSeasonalCandidateOnCommonOrigins() {
        var days=new ArrayList<>(series(true).values());
        var result=new RevenueForecaster().forecastDaily(ORIGIN.atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant(),days,Map.of(),null,List.of());
        assertThat(result.forecast().validation()).extracting(RevenueForecaster.ModelValidation::model).contains("SEASONAL_WEEKDAY");
        assertThat(result.forecast().model()).isEqualTo("SEASONAL_WEEKDAY");
        assertThat(result.days()).filteredOn(d->d.date().getDayOfWeek()==DayOfWeek.MONDAY).allSatisfy(d->assertThat(d.remainingRevenue()).isZero());
        assertThat(result.forecast().validation()).extracting(RevenueForecaster.ModelValidation::horizonMonths).contains(1,3,12);
        assertThat(result.forecast().validation()).filteredOn(v->v.horizonMonths()==12).allSatisfy(v->assertThat(v.folds()).hasSize(1));
    }
    @Test void liveNoonFitAcceptsYesterdayFirstKnownThisMorningOnMonthBoundary() {
        var days=series(true);
        var yesterday=ORIGIN.minusDays(1);
        var original=days.get(yesterday);
        var noon=ORIGIN.atTime(12,0).atZone(ZoneId.of("Asia/Seoul")).toInstant();
        days.put(yesterday,new RevenueForecaster.SalesDay(yesterday,original.revenue(),true,original.open(),
            ORIGIN.atTime(9,0).atZone(ZoneId.of("Asia/Seoul")).toInstant()));

        var result=new RevenueForecaster().forecast(noon,new ArrayList<>(days.values()),Map.of());
        assertThat(result.model()).isEqualTo("SEASONAL_WEEKDAY");
        assertThat(result.limitations()).contains("SEASONAL_PATTERN_ESTIMATED_FROM_OBSERVATIONS");
    }
    @Test void liveNoonFitRejectsYesterdayFirstKnownAfterAsOf() {
        var days=series(true);
        var yesterday=ORIGIN.minusDays(1);
        var original=days.get(yesterday);
        var noon=ORIGIN.atTime(12,0).atZone(ZoneId.of("Asia/Seoul")).toInstant();
        days.put(yesterday,new RevenueForecaster.SalesDay(yesterday,original.revenue(),true,original.open(),
            ORIGIN.atTime(13,0).atZone(ZoneId.of("Asia/Seoul")).toInstant()));

        var result=new RevenueForecaster().forecast(noon,new ArrayList<>(days.values()),Map.of());
        assertThat(result.validation()).extracting(RevenueForecaster.ModelValidation::model).doesNotContain("SEASONAL_WEEKDAY");
        assertThat(result.limitations()).doesNotContain("SEASONAL_PATTERN_ESTIMATED_FROM_OBSERVATIONS");
    }
    @Test void approvedGrowthDoesNotDiscloseUnusedSeasonalPattern() {
        var result=new RevenueForecaster().forecastDaily(ORIGIN.atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant(),
            new ArrayList<>(series(true).values()),Map.of(),new BigDecimal("0.1"),List.of()).forecast();
        assertThat(result.validation()).extracting(RevenueForecaster.ModelValidation::model).contains("SEASONAL_WEEKDAY");
        assertThat(result.model()).isEqualTo("USER_APPROVED_RECENT_LEVEL");
        assertThat(result.limitations()).contains("APPROVED_GROWTH_NOT_HISTORICALLY_VALIDATED")
            .doesNotContain("SEASONAL_PATTERN_ESTIMATED_FROM_OBSERVATIONS","ANNUAL_PATTERN_LIMITED_HISTORY");
    }
    @Test void explicitSeasonalityDoesNotStackOnLearnedSeasonality() {
        var result=new RevenueForecaster().forecast(ORIGIN.atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant(),
            new ArrayList<>(series(true).values()),Map.of(7,new BigDecimal("1.1")));
        assertThat(result.model()).isNotEqualTo("SEASONAL_WEEKDAY");
        assertThat(result.validation()).extracting(RevenueForecaster.ModelValidation::model).doesNotContain("SEASONAL_WEEKDAY");
    }
    @Test void leapMonthUsesActualCalendarAndRemainsDeterministic() {
        var fit=SeasonalRevenueModel.fit(series(false),ORIGIN).orElseThrow();
        long total=0;
        for(var day=LocalDate.of(2028,2,1);day.getMonthValue()==2;day=day.plusDays(1))
            total+=fit.daily().apply(day).setScale(0,java.math.RoundingMode.HALF_UP).longValueExact();
        assertThat(total).isEqualTo(2_500_000);
        assertThat(SeasonalRevenueModel.fit(new HashMap<>(series(false)),ORIGIN).orElseThrow().daily().apply(ORIGIN))
            .isEqualByComparingTo(fit.daily().apply(ORIGIN));
    }
}
