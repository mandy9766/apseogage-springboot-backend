package com.ssafy.apseogage.financial.twin.domain;

import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Multiplicative month/weekday levels. Fits observations only, never fixture rules. */
final class SeasonalRevenueModel {
    private static final ZoneId SEOUL=ZoneId.of("Asia/Seoul");
    private SeasonalRevenueModel() {}

    static Optional<RevenueModels.Fit> fit(Map<LocalDate,RevenueForecaster.SalesDay> known,LocalDate origin) {
        return fit(known,origin,origin.atStartOfDay(SEOUL).toInstant());
    }

    static Optional<RevenueModels.Fit> fit(Map<LocalDate,RevenueForecaster.SalesDay> known,LocalDate origin,Instant cutoff) {
        LocalDate end=YearMonth.from(origin).atDay(1).minusDays(1);
        int months=0;
        for(int back=0;back<24;back++) {
            var month=YearMonth.from(end).minusMonths(back);boolean complete=true;
            for(var date=month.atDay(1);!date.isAfter(month.atEndOfMonth());date=date.plusDays(1)) {
                var day=known.get(date);
                if(day==null || !day.complete() || day.knownAt().isAfter(cutoff) || day.revenue()<0
                    || !day.open() && day.revenue()!=0) {complete=false;break;}
            }
            if(!complete)break;
            months++;
        }
        if(months<12)return Optional.empty();
        // Full twelve-month blocks prevent a partial year's seasonal mix from appearing as growth.
        int years=months/12;LocalDate start=YearMonth.from(end).minusMonths(years*12L-1).atDay(1);
        var samples=new ArrayList<Sample>();
        for(var date=start;!date.isAfter(end);date=date.plusDays(1)) {
            var day=known.get(date);
            if(day.open())samples.add(new Sample(date,Math.toIntExact(ChronoUnit.MONTHS.between(YearMonth.from(start),YearMonth.from(date))/12),BigDecimal.valueOf(day.revenue())));
        }
        if(samples.isEmpty())return Optional.empty();
        BigDecimal[] annual=ones(years),season=ones(12),weekday=ones(7);
        // Alternating group means adjust monthly levels for weekday composition and annual level.
        for(int pass=0;pass<24;pass++) {
            for(int y=0;y<years;y++) {
                BigDecimal sum=BigDecimal.ZERO;int n=0;
                for(var s:samples)if(s.year()==y){sum=sum.add(divide(s.value(),season[s.month()].multiply(weekday[s.weekday()])));n++;}
                if(n==0 || sum.signum()<=0)return Optional.empty();
                annual[y]=divide(sum,BigDecimal.valueOf(n));
            }
            for(int m=0;m<12;m++) {
                BigDecimal sum=BigDecimal.ZERO;int n=0;
                for(var s:samples)if(s.month()==m){sum=sum.add(divide(s.value(),annual[s.year()].multiply(weekday[s.weekday()])));n++;}
                if(n==0 || sum.signum()<=0)return Optional.empty();
                season[m]=divide(sum,BigDecimal.valueOf(n));
            }
            for(int w=0;w<7;w++) {
                BigDecimal sum=BigDecimal.ZERO;int n=0;
                for(var s:samples)if(s.weekday()==w){sum=sum.add(divide(s.value(),annual[s.year()].multiply(season[s.month()])));n++;}
                // No historical open observation: leave neutral until recent closure is attested below.
                weekday[w]=n==0?BigDecimal.ONE:divide(sum,BigDecimal.valueOf(n));
                if(weekday[w].signum()<=0)return Optional.empty();
            }
        }
        BigDecimal recent=BigDecimal.ZERO;int count=0;int[] seen=new int[7],open=new int[7];
        for(var date=origin.minusDays(56);date.isBefore(origin);date=date.plusDays(1)) {
            var day=known.get(date);
            if(day==null || !day.complete() || day.knownAt().isAfter(cutoff))return Optional.empty();
            int w=date.getDayOfWeek().getValue()-1;seen[w]++;
            if(day.open()) {open[w]++;recent=recent.add(divide(BigDecimal.valueOf(day.revenue()),season[date.getMonthValue()-1].multiply(weekday[w])));count++;}
        }
        if(count==0)return Optional.empty();
        BigDecimal level=divide(recent,BigDecimal.valueOf(count));
        return Optional.of(new RevenueModels.Fit(start,origin.minusDays(1),date->{
            int w=date.getDayOfWeek().getValue()-1;
            return seen[w]>=8 && open[w]==0?BigDecimal.ZERO:level.multiply(season[date.getMonthValue()-1]).multiply(weekday[w]);
        }));
    }
    private static BigDecimal[] ones(int n){var result=new BigDecimal[n];Arrays.fill(result,BigDecimal.ONE);return result;}
    private static BigDecimal divide(BigDecimal a,BigDecimal b){return RevenueModels.divide(a,b);}
    private record Sample(LocalDate date,int year,BigDecimal value){int month(){return date.getMonthValue()-1;}int weekday(){return date.getDayOfWeek().getValue()-1;}}
}
