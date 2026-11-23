package com.ssafy.apseogage.financial.anomaly.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** Approved anomaly-1.0 rules. Comparisons use exact decimal multiplication; no floating money. */
public final class AnomalyRules {
    private AnomalyRules() {}
    public static BigDecimal mean(List<Long> values) {
        return values.stream().map(BigDecimal::valueOf).reduce(BigDecimal.ZERO,BigDecimal::add)
                .divide(BigDecimal.valueOf(values.size()),12,RoundingMode.HALF_UP);
    }
    public static BigDecimal median(List<Long> values) {
        var sorted=values.stream().sorted().toList(); int n=sorted.size();
        return BigDecimal.valueOf(sorted.get(n/2)).add(BigDecimal.valueOf(sorted.get((n-1)/2))).divide(BigDecimal.valueOf(2));
    }
    public static BigDecimal change(long before,long after) {
        return before==0?null:BigDecimal.valueOf(after).subtract(BigDecimal.valueOf(before))
            .divide(BigDecimal.valueOf(before).abs(),8,RoundingMode.HALF_UP);
    }
    public static boolean sales(List<Long> samples,long actual,BigDecimal threshold) {
        if(samples.size()<3 || actual<0)return false;
        BigDecimal sum=samples.stream().map(BigDecimal::valueOf).reduce(BigDecimal.ZERO,BigDecimal::add);
        return sum.signum()>0 && BigDecimal.valueOf(actual).multiply(BigDecimal.valueOf(samples.size()))
            .compareTo(sum.multiply(BigDecimal.ONE.add(threshold)))<=0;
    }
    public static boolean material(long oldCost,long oldSales,long cost,long sales,BigDecimal threshold) {
        if(oldSales<=0 || sales<=0 || oldCost<0 || cost<0)return false;
        return BigDecimal.valueOf(cost).multiply(BigDecimal.valueOf(oldSales))
            .subtract(BigDecimal.valueOf(oldCost).multiply(BigDecimal.valueOf(sales)))
            .compareTo(threshold.multiply(BigDecimal.valueOf(oldSales)).multiply(BigDecimal.valueOf(sales)))>=0;
    }
    public static boolean large(List<Long> samples,long amount,BigDecimal multiplier) {
        return samples.size()>=10 && amount>=100000 && median(samples).signum()>0
            && BigDecimal.valueOf(amount).compareTo(median(samples).multiply(multiplier))>=0;
    }
    public static boolean increased(long before,long after,BigDecimal threshold) {
        return before>0 && BigDecimal.valueOf(after).compareTo(BigDecimal.valueOf(before).multiply(BigDecimal.ONE.add(threshold)))>=0;
    }
    public static boolean forecast(long expected,long actual,BigDecimal threshold) {
        return expected!=0 && actual<expected && BigDecimal.valueOf(expected).subtract(BigDecimal.valueOf(actual))
            .compareTo(BigDecimal.valueOf(expected).abs().multiply(threshold))>=0;
    }
}
