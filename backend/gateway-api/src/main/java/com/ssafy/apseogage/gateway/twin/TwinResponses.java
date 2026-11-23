package com.ssafy.apseogage.gateway.twin;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.*;
import java.util.List;

/** Explicit public boundary; no private transport field or source primary key is serialized. */
public final class TwinResponses {
    private TwinResponses() {}
    @Schema(types={"null"},name="TwinNull") public static final class NullValue { private NullValue(){} }
    public record Intake(String reason, LocalDate baseDate) {}
    @Schema(name="TwinBaselineCalculation",requiredProperties={"status","retryable"})
    public record Calculation(@Schema(allowableValues={"NOT_REQUESTED","PENDING","RUNNING","SUCCEEDED","FAILED"}) String status,boolean retryable) {}
    @Schema(name="TwinBaselineReadiness",requiredProperties={"monthly","daily","limitations"})
    public record Readiness(boolean monthly,boolean daily,List<String> limitations) {}
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(name="TwinAssumptionSaveResponse",requiredProperties={"twinVersion","assumptions","rerunRequired","affectedScenarioIds","calculation","readiness"})
    public record SavedAssumptions(Long twinVersion,BaselineAssumptions assumptions,Boolean rerunRequired,
        @Schema(types={"null"}) Object affectedScenarioIds,Calculation calculation,Readiness readiness) {}
    @JsonIgnoreProperties(ignoreUnknown=true) @Schema(name="TwinAcceptanceResponse")
    public record Acceptance(String jobId,String type,String status,String retryOfJobId) {}
    @JsonIgnoreProperties(ignoreUnknown=true) public record JobEnvelope(Long storeId, JobSource job) {}
    @JsonIgnoreProperties(ignoreUnknown=true) public record AcceptanceEnvelope(Long storeId, Acceptance job) {}
    @JsonIgnoreProperties(ignoreUnknown=true) public record JobSource(String jobId,String type,String status,String stage,Integer progressPercent,
        Boolean retryable,String errorCode,String errorMessage,VersionRef resultRef,String retryOfJobId,String requestId,
        OffsetDateTime createdAt,OffsetDateTime startedAt,OffsetDateTime completedAt,OffsetDateTime updatedAt) {}
    @JsonIgnoreProperties(ignoreUnknown=true) public record VersionRef(Long twinVersion) {}
    @Schema(name="TwinJobError",requiredProperties={"code","message"})
    public record JobError(String code,String message) {}
    @Schema(name="TwinResultRef",requiredProperties={"type","twinVersion"})
    public record ResultRef(String type,Long twinVersion) {}
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(name="TwinJobResponse") public record Job(String jobId,String requestId,String type,String status,Integer progress,
        String phase,String unit,Long processedCount,Long totalCount,OffsetDateTime updatedAt,boolean retryable,
        @Schema(implementation=Object.class,anyOf={JobError.class,NullValue.class}) JobError error,
        @Schema(implementation=Object.class,anyOf={ResultRef.class,NullValue.class}) ResultRef resultRef,
        OffsetDateTime startedAt,OffsetDateTime finishedAt,boolean staleTwin) {}
    @JsonIgnoreProperties(ignoreUnknown=true) @JsonInclude(JsonInclude.Include.ALWAYS)
    public record DataRange(LocalDate from,LocalDate to,Long months) {}
    @JsonIgnoreProperties(ignoreUnknown=true) public record Confidence(String level,String reason,List<String> insufficientAreas) {}
    @JsonIgnoreProperties(ignoreUnknown=true) public record Frequency(String type,Integer dayOfMonth,Integer intervalValue) {}
    @JsonIgnoreProperties(ignoreUnknown=true) @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Recurring(String patternId,@Schema(nullable=true,types={"string","null"}) String label,String category,@Schema(nullable=true,types={"integer","null"}) Long amount,
        @Schema(nullable=true,types={"integer","null"}) Long averageAmount,Frequency frequency,LocalDate effectiveFrom,LocalDate effectiveTo,String source,
        @Schema(nullable=true,types={"string","null"},format="date",description="기준 시각 이후 첫 발생일(월 주기만). 조회 안내용") LocalDate nextExpectedAt) {}
    @JsonIgnoreProperties(ignoreUnknown=true) @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Scheduled(String scheduledCashflowId,String direction,String category,
        @Schema(nullable=true,types={"integer","null"}) Long amount,OffsetDateTime expectedAt,String source,String reconciliationStatus,
        @Schema(nullable=true,types={"string","null"},description="동결된 거래처 표시명. 없으면 null") String displayName,
        @Schema(nullable=true,types={"string","null"},description="동결된 원본 설명. V37 이전 버전은 null") String description,
        @Schema(nullable=true,types={"string","null"},description="정산 예정의 결제 채널. CARD | DELIVERY | EASY_PAY. 사용자 예정·V40 이전 버전은 null") String paymentChannel) {}
    @JsonIgnoreProperties(ignoreUnknown=true) @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Versions(String classificationVersion,String patternVersion,String forecastVersion,String schemaVersion) {}
    @JsonIgnoreProperties(ignoreUnknown=true) @JsonInclude(JsonInclude.Include.ALWAYS)
    public record ActualMonth(String month,@Schema(nullable=true,types={"integer","null"}) Long cashIn,
        @Schema(nullable=true,types={"integer","null"}) Long cashOut,
        @Schema(nullable=true,types={"integer","null"}) Long netCashFlow,String dataStatus) {}
    @JsonIgnoreProperties(ignoreUnknown=true) public record DiagnosticAvailability(String actualCashFlow,String currentCashBalance,
        String remainingFixedCost,String taxReserve,String availableCash) {}
    /** 한 분류의 월평균 지출. {@code category} 는 TransactionCategory 14개 중 하나이며 {@code UNKNOWN} 을 포함한다. */
    @JsonIgnoreProperties(ignoreUnknown=true) @Schema(name="TwinDiagnosticCategoryAmount")
    public record CategoryAmount(String category,Long monthlyAverage,Integer transactionCount) {}
    @JsonIgnoreProperties(ignoreUnknown=true) @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(name="TwinDiagnostic") public record Diagnostic(OffsetDateTime analysisStart,OffsetDateTime analysisEnd,Long transactionCount,
        Long recurringPatternCount,Long unclassifiedCount,@Schema(nullable=true,types={"integer","null"}) Long actualCashIn,
        @Schema(nullable=true,types={"integer","null"}) Long actualCashOut,
        @Schema(nullable=true,types={"integer","null"}) Long actualNetCashFlow,
        @Schema(nullable=true,types={"integer","null"}) Long monthlyAverageCashIn,
        @Schema(nullable=true,types={"integer","null"}) Long monthlyAverageCashOut,
        // monthlyAverageCashIn/Out 과 같은 완결 월 집합·같은 분모다. 두 평균의 차와 최대 1원 어긋날 수 있다.
        @Schema(nullable=true,types={"integer","null"}) Long monthlyAverageNetCashFlow,Integer eligibleMonthCount,
        // 같은 완결 월 창이라 합이 monthlyAverageCashOut 이다 (원 단위 반올림 오차 제외).
        @Schema(nullable=true) List<CategoryAmount> monthlyAverageCashOutByCategory,
        @Schema(nullable=true,types={"integer","null"}) Long currentCashBalance,
        String cashBalanceCoverage,@Schema(nullable=true,types={"integer","null"}) Long remainingFixedCost,
        @Schema(nullable=true,types={"integer","null"}) Long taxReserve,
        @Schema(nullable=true,types={"integer","null"}) Long availableCash,
        List<ActualMonth> analyzedMonths,List<ActualMonth> completedComparisonMonths,DiagnosticAvailability availability) {}
    @JsonIgnoreProperties(ignoreUnknown=true) @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(name="TwinViewResponse") public record Twin(String businessId,String storeId,Long twinVersion,OffsetDateTime asOf,
        LocalDate baseDate,String availability,Boolean simulationReady,List<String> limitations,OffsetDateTime createdAt,
        @Schema(nullable=true,types={"integer","null"}) Long currentCash,DataRange dataRange,Confidence confidence,List<Recurring> recurringOutflows,
        List<Recurring> recurringInflows,List<Scheduled> scheduledCashflows,@Schema(types={"null"}) Object settlementPattern,
        @Schema(implementation=Object.class,anyOf={BaselineAssumptions.class,NullValue.class}) BaselineAssumptions assumptions,
        Versions versions,OffsetDateTime sourceWatermark,Diagnostic diagnostic,Readiness readiness,Calculation calculation,
        EstimatedAssumptions estimatedAssumptions,EstimationProvenance estimationProvenance,
        @Schema(description="엔진이 아는 기준일 다음 날부터 30일 안의 주요 예정 항목. 표시 전용이며 계산 입력·대체 선택 대상이 아니다")
        List<UpcomingEstimated> upcomingEstimatedCashflows) {}
    /** 동결된 기본 예상의 예정 항목 한 줄. 공개 ID 가 없어 scheduledCashflows(cfe_) 와 섞지 않는다 (S15P21A308-493). */
    @JsonIgnoreProperties(ignoreUnknown=true)
    @Schema(name="TwinUpcomingEstimatedCashflow",requiredProperties={"date","direction","amount","kind","label"})
    public record UpcomingEstimated(LocalDate date,@Schema(allowableValues={"IN","OUT"}) String direction,long amount,
        @Schema(allowableValues={"LOAN_REPAYMENT","CARD_BILL","TAX","SCHEDULED_EXPENSE","SETTLEMENT"}) String kind,String label) {}
    @JsonIgnoreProperties(ignoreUnknown=true) public record TrainingPeriod(LocalDate from,LocalDate through) {}
    @JsonIgnoreProperties(ignoreUnknown=true) public record DataQuality(String revenueCoverage,Boolean currentMonthComplete,
        String costCoverage,String cashCoverage) {}
    @JsonIgnoreProperties(ignoreUnknown=true) public record ValidationFold(String month,long actualRevenue,long predictedRevenue,
        LocalDate trainingFrom,LocalDate trainingThrough) {}
    @JsonIgnoreProperties(ignoreUnknown=true) public record ModelValidation(String model,List<ValidationFold> folds,
        BigDecimal mae,BigDecimal wape,Integer horizonMonths) {
        public ModelValidation(String model,List<ValidationFold> folds,BigDecimal mae,BigDecimal wape) {this(model,folds,mae,wape,1);}
        public ModelValidation {
            if(horizonMonths==null)horizonMonths=1;
            if(!List.of(1,3,12).contains(horizonMonths))throw new IllegalArgumentException("Invalid validation horizon");
        }
    }
    public enum AssumptionOrigin { SYSTEM_ESTIMATED, SOURCE_DOCUMENTED, USER_CONFIRMED }
    @JsonIgnoreProperties(ignoreUnknown=true)
    public record EstimateSource(String sourceRef,OffsetDateTime observedAt) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    public record EstimateEvidence(String itemId,AssumptionOrigin origin,String method,List<EstimateSource> sourceRefs,List<String> limitations) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    public record EstimationProvenance(int inputVersion,AssumptionOrigin origin,List<EstimateEvidence> evidence,String scheduleMode) {
        public EstimationProvenance(int inputVersion,AssumptionOrigin origin,List<EstimateEvidence> evidence) {this(inputVersion,origin,evidence,null);}
        public EstimationProvenance {
            String supported=evidence!=null && evidence.stream().anyMatch(e->"source-schedules".equals(e.itemId()) && e.origin()==AssumptionOrigin.SOURCE_DOCUMENTED)
                    ?"SOURCE_DOCUMENTED":"UNKNOWN";
            if(scheduleMode==null)scheduleMode=supported;
            if(!supported.equals(scheduleMode))throw new IllegalArgumentException("Schedule mode lacks matching frozen evidence");
        }
    }
    @JsonIgnoreProperties(ignoreUnknown=true)
    public record EstimatedRevenue(BaselineAssumptions.SourceScope sourceScope,BigDecimal monthlyGrowthRate,
            java.util.Map<Integer,BigDecimal> seasonality,List<LocalDate> closedDates,BaselineAssumptions.CurrentDay currentDay) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    public record EstimatedAssumptions(int schemaVersion,LocalDate effectiveFrom,LocalDate effectiveTo,EstimatedRevenue revenue,
            List<BaselineAssumptions.Cost> costs,List<BaselineAssumptions.Receipt> receipts,List<BaselineAssumptions.Payment> otherPayments,
            Long taxReserveAmount) {}
    @JsonIgnoreProperties(ignoreUnknown=true) public record ProvenanceDataset(String datasetVersion,String manifestHash) {}
    @JsonIgnoreProperties(ignoreUnknown=true) public record DataProvenance(List<String> kinds,boolean testDataBased,List<ProvenanceDataset> datasets) {
        public static DataProvenance unknown(){return new DataProvenance(List.of("UNKNOWN"),false,List.of());}
    }
    @JsonIgnoreProperties(ignoreUnknown=true) public record HeldCardEvidence(String evidenceKey,String sourceId,String kind,long amount,
        LocalDate date,String status,boolean billed,String paymentStatus,String provenance,
        @Schema(nullable=true) String datasetVersion,@Schema(nullable=true) String manifestHash) {
        public HeldCardEvidence {
            if(provenance==null) provenance="EDUCATIONAL_PROVIDER";
            boolean fixture="TEST_FIXTURE".equals(provenance) && datasetVersion!=null && !datasetVersion.isBlank()
                && manifestHash!=null && manifestHash.matches("[a-f0-9]{64}");
            boolean real="EDUCATIONAL_PROVIDER".equals(provenance) && datasetVersion==null && manifestHash==null;
            if(!fixture && !real) throw new IllegalArgumentException("Invalid held-card evidence provenance");
        }
    }
    @JsonIgnoreProperties(ignoreUnknown=true) public record ForecastBasis(OffsetDateTime asOf,String baseMonth,String modelVersion,
        String assumptionVersion,TrainingPeriod trainingPeriod,String model,List<ModelValidation> validation,String selectionReason,
        String sourceScope,DataQuality dataQuality,List<String> limitations,DataProvenance dataProvenance,List<HeldCardEvidence> heldCardEvidence) {
        public ForecastBasis(OffsetDateTime asOf,String baseMonth,String modelVersion,String assumptionVersion,TrainingPeriod trainingPeriod,String model,
                List<ModelValidation> validation,String selectionReason,String sourceScope,DataQuality dataQuality,List<String> limitations) {
            this(asOf,baseMonth,modelVersion,assumptionVersion,trainingPeriod,model,validation,selectionReason,sourceScope,dataQuality,limitations,DataProvenance.unknown(),List.of());
        }
        public ForecastBasis {dataProvenance=dataProvenance==null?DataProvenance.unknown():dataProvenance;heldCardEvidence=heldCardEvidence==null?List.of():List.copyOf(heldCardEvidence);}
    }
    @JsonIgnoreProperties(ignoreUnknown=true) @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Summary(@Schema(nullable=true,types={"integer","null"}) Long endingBalance) {}
    @JsonIgnoreProperties(ignoreUnknown=true) @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(name="TwinCostComponent") public record CostComponent(String componentId,String driver,String category,
        @Schema(nullable=true,types={"integer","null"}) Long amount,BigDecimal rate,LocalDate effectiveFrom,LocalDate effectiveTo,String source) {}
    @JsonIgnoreProperties(ignoreUnknown=true) @JsonInclude(JsonInclude.Include.ALWAYS)
    public record OperatingExpense(String month,@Schema(nullable=true,types={"integer","null"}) Long amount,String dataStatus,
        List<String> componentIds,List<String> excludedComponentIds) {}
    @JsonIgnoreProperties(ignoreUnknown=true) public record MonthlyStatus(String revenue,String cost,String cash) {}
    @JsonIgnoreProperties(ignoreUnknown=true) @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(name="TwinMonthly") public record Monthly(String month,@Schema(nullable=true,types={"integer","null"}) Long revenue,
        @Schema(nullable=true,types={"integer","null"}) Long cost,@Schema(nullable=true,types={"integer","null"}) Long cashIn,
        @Schema(nullable=true,types={"integer","null"}) Long cashOut,@Schema(nullable=true,types={"integer","null"}) Long netCashFlow,
        @Schema(nullable=true,types={"integer","null"}) Long endingBalance,MonthlyStatus dataStatus,String confidence,List<String> assumptions) {}
    @JsonIgnoreProperties(ignoreUnknown=true) @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(name="TwinCurrentMonthBasis") public record CurrentMonthBasis(String month,@Schema(nullable=true,types={"integer","null"}) Long monthStartBalance,
        OffsetDateTime actualThrough,@Schema(nullable=true,types={"integer","null"}) Long actualCashIn,
        @Schema(nullable=true,types={"integer","null"}) Long actualCashOut,
        @Schema(nullable=true,types={"integer","null"}) Long expectedCashIn,
        @Schema(nullable=true,types={"integer","null"}) Long expectedCashOut,String dataStatus) {}
    @JsonIgnoreProperties(ignoreUnknown=true) @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(name="TwinBaselineResponse") public record Baseline(String businessId,String storeId,Long twinVersion,OffsetDateTime asOf,
        LocalDate baseDate,String availability,Boolean simulationReady,List<String> limitations,String baselineId,String baseMonth,
        ForecastBasis forecastBasis,String engineVersion,@Schema(nullable=true,types={"integer","null"}) Long minimumReserveAmount,Summary summary,
        @Schema(implementation=Object.class,anyOf={DailyRisk.class,NullValue.class}) DailyRisk dailyRisk,
        @Schema(implementation=Object.class,anyOf={MonthlyRisk.class,NullValue.class}) MonthlyRisk monthlyRisk,
        List<CostComponent> costComponents,List<OperatingExpense> baselineOperatingExpenseMonthly,
        List<Monthly> monthly,@Schema(nullable=true,types={"array","null"}) List<Daily> daily,CurrentMonthBasis currentMonthBasis,String notice,
        @Schema(implementation=Object.class,anyOf={BaselineAssumptions.class,NullValue.class}) BaselineAssumptions assumptions,Readiness readiness,Calculation calculation,
        Integer inputVersion,EstimatedAssumptions estimatedAssumptions,EstimationProvenance estimationProvenance) {}
    @JsonIgnoreProperties(ignoreUnknown=true) @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(name="TwinRiskBasis",requiredProperties={"from","to","resolution","limitations"})
    public record RiskBasis(String from,String to,String resolution,List<String> limitations) {}
    @JsonIgnoreProperties(ignoreUnknown=true) @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(name="TwinMonthlyRisk",requiredProperties={"riskBasis","minimumMonthEndBalance","minimumMonthEndBalanceMonth","firstCashGapMonth","firstReserveBreachMonth","reserveBreachMonthCount","maximumMonthEndShortfall","minimumGoalMargin","cashGapRecoveryMonth","reserveRecoveryMonth"})
    public record MonthlyRisk(RiskBasis riskBasis,long minimumMonthEndBalance,String minimumMonthEndBalanceMonth,
        @Schema(types={"string","null"}) String firstCashGapMonth,@Schema(types={"string","null"}) String firstReserveBreachMonth,int reserveBreachMonthCount,long maximumMonthEndShortfall,
        @Schema(types={"null"}) Object minimumGoalMargin,@Schema(types={"string","null"}) String cashGapRecoveryMonth,@Schema(types={"string","null"}) String reserveRecoveryMonth) {}
    @JsonIgnoreProperties(ignoreUnknown=true) @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(name="TwinDailyRisk",requiredProperties={"riskBasis","minimumReserveAmount","firstCashGapAt","firstReserveBreachAt","minimumBalance","minimumBalanceAt","maximumShortfall","minimumReserveMargin","cashGapRecoveryAt","reserveRecoveryAt"})
    public record DailyRisk(RiskBasis riskBasis,long minimumReserveAmount,@Schema(types={"string","null"}) String firstCashGapAt,@Schema(types={"string","null"}) String firstReserveBreachAt,
        long minimumBalance,String minimumBalanceAt,long maximumShortfall,long minimumReserveMargin,
        @Schema(types={"string","null"}) String cashGapRecoveryAt,@Schema(types={"string","null"}) String reserveRecoveryAt) {}
    @JsonIgnoreProperties(ignoreUnknown=true) @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(name="TwinDaily",requiredProperties={"date","startingBalance","cashIn","cashOut","endingBalance","confidence"})
    public record Daily(LocalDate date,long startingBalance,long cashIn,long cashOut,long endingBalance,String confidence) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    @Schema(name="TwinMonthDetailSummary",requiredProperties={"cashIn","cashOut","netCashFlow","transactionCount"})
    public record MonthDetailSummary(long cashIn,long cashOut,long netCashFlow,long transactionCount) {}
    @JsonIgnoreProperties(ignoreUnknown=true) @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(name="TwinMonthDetailItem",requiredProperties={"id","date","direction","amount","category","displayName"})
    public record MonthDetailItem(@Schema(types={"string","null"}) String id,LocalDate date,String direction,long amount,
        @Schema(types={"string","null"}) String category,@Schema(types={"string","null"}) String displayName) {}
    @JsonIgnoreProperties(ignoreUnknown=true) @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(name="TwinMonthDetailResponse",requiredProperties={"twinVersion","month","asOf","dataStatus","summary","page","size","totalElements","totalPages","items"})
    public record MonthDetail(long twinVersion,String month,OffsetDateTime asOf,String dataStatus,MonthDetailSummary summary,
        int page,int size,long totalElements,long totalPages,List<MonthDetailItem> items) {}
}
