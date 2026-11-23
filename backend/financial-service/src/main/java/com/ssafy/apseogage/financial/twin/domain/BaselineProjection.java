package com.ssafy.apseogage.financial.twin.domain;

import java.time.*;
import java.util.*;
import com.ssafy.apseogage.financial.twin.domain.BaselineInput.*;

/** Frozen output schema 1. Only selected fields are transported by FIN-I01. */
public record BaselineProjection(ForecastBasis forecastBasis, List<MonthlyBaseline> monthlyBaseline,
        List<CostComponent> costComponents, List<OperatingExpense> baselineOperatingExpenseMonthly,
        List<Profitability> profitabilityMonthly, Diagnostic diagnostic) {
    public BaselineProjection {
        monthlyBaseline = monthlyBaseline == null ? null : List.copyOf(monthlyBaseline);
        costComponents = List.copyOf(costComponents);
        baselineOperatingExpenseMonthly = List.copyOf(baselineOperatingExpenseMonthly);
        profitabilityMonthly = List.copyOf(profitabilityMonthly);
        if (monthlyBaseline != null) {
            if (monthlyBaseline.size() != 12 || baselineOperatingExpenseMonthly.size() != 12)
                throw new IllegalArgumentException("Baseline requires twelve months");
            YearMonth base = YearMonth.parse(forecastBasis.baseMonth());
            for (int i = 0; i < 12; i++) {
                String month = base.plusMonths(i).toString();
                if (!month.equals(monthlyBaseline.get(i).month()) || !month.equals(baselineOperatingExpenseMonthly.get(i).month()))
                    throw new IllegalArgumentException("Baseline month mismatch");
            }
        }
    }
    public record ForecastBasis(Instant asOf, String baseMonth, String modelVersion, String assumptionVersion,
            TrainingPeriod trainingPeriod, String model, List<RevenueForecaster.ModelValidation> validation,
            String selectionReason, String sourceScope, DataQuality dataQuality, List<String> limitations,
            DataProvenance dataProvenance,List<HeldCardEvidence> heldCardEvidence) {
        public ForecastBasis(Instant asOf,String baseMonth,String modelVersion,String assumptionVersion,TrainingPeriod trainingPeriod,String model,
                List<RevenueForecaster.ModelValidation> validation,String selectionReason,String sourceScope,DataQuality dataQuality,List<String> limitations) {
            this(asOf,baseMonth,modelVersion,assumptionVersion,trainingPeriod,model,validation,selectionReason,sourceScope,dataQuality,limitations,DataProvenance.unknown(),List.of());
        }
        public ForecastBasis {
            validation = List.copyOf(validation); limitations = List.copyOf(limitations);
            dataProvenance=dataProvenance==null?DataProvenance.unknown():dataProvenance;
            heldCardEvidence=heldCardEvidence==null?List.of():List.copyOf(heldCardEvidence);
        }
    }
    public record TrainingPeriod(LocalDate from, LocalDate through) {}
    public record DataQuality(Coverage revenueCoverage, boolean currentMonthComplete, Coverage costCoverage, Coverage cashCoverage) {}
    public record DataStatus(Coverage revenue, Coverage cost, Coverage cash) {}
    /**
     * {@code netCashFlow} 는 예상 매출 − 예상 비용이다. 둘 중 하나라도 모르면 {@code null}.
     * 월말 잔액({@code endingCash})과 다른 축이다 — 이쪽은 그 달의 들고남이다.
     */
    public record MonthlyBaseline(String month, Long revenue, Long cost, Long netCashFlow, Long cashIn, Long cashOut,
            Long remainingCashIn, Long remainingCashOut, DataStatus dataStatus, String confidence, List<String> assumptions) {
        public MonthlyBaseline { assumptions = List.copyOf(assumptions); }
    }
    public record OperatingExpense(String month, Long amount, Coverage dataStatus, List<String> componentIds, List<String> excludedComponentIds) {
        public OperatingExpense { componentIds = List.copyOf(componentIds); excludedComponentIds = List.copyOf(excludedComponentIds); }
    }
    public record Profitability(String month, Long variableCost, Long contributionMargin, Long operatingExpense, Long operatingResult, Long endingCash) {}
    public record ActualMonth(String month, long cashIn, long cashOut, long netCashFlow, Coverage dataStatus) {}
    /**
     * 한 분류의 <b>월평균</b> 지출. {@code category} 는 {@code TransactionCategory} 14개 중 하나이며
     * {@code UNKNOWN} 을 포함한다 — 미분류를 다른 분류에 섞거나 목록에서 빼면 분모가 조용히 줄어
     * 남은 분류의 비중이 부풀려진다. {@code transactionCount} 는 그 창의 건수다.
     */
    public record CategoryAmount(String category, long monthlyAverage, int transactionCount) {}
    /**
     * {@code monthlyAverage*} 넷은 모두 <b>완결 월</b>({@code eligibleMonthCount}) 창·같은 분모다.
     * 그래서 {@code monthlyAverageCashOutByCategory} 의 합이 {@code monthlyAverageCashOut} 이 된다
     * (원 단위 반올림 오차 제외). {@code transactionCount}·{@code unclassifiedCount} 는 그와 다른
     * <b>분석 기간</b>({@code analysisStart}..{@code analysisEnd}) 창이다.
     */
    public record Diagnostic(Instant analysisStart, Instant analysisEnd, int transactionCount, int recurringPatternCount,
            int unclassifiedCount, long actualCashIn, long actualCashOut, long actualNetCashFlow,
            Long monthlyAverageCashIn, Long monthlyAverageCashOut, Long monthlyAverageNetCashFlow,
            int eligibleMonthCount, List<CategoryAmount> monthlyAverageCashOutByCategory,
            long currentCashBalance,
            Coverage cashBalanceCoverage, Long remainingFixedCost, Long taxReserve, Long availableCash,
            List<ActualMonth> analyzedMonths, List<ActualMonth> completedComparisonMonths) {
        public Diagnostic { analyzedMonths = List.copyOf(analyzedMonths); completedComparisonMonths = List.copyOf(completedComparisonMonths);
            monthlyAverageCashOutByCategory = monthlyAverageCashOutByCategory == null ? null : List.copyOf(monthlyAverageCashOutByCategory); }
    }
}
