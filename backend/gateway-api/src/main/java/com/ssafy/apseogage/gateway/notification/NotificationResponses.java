package com.ssafy.apseogage.gateway.notification;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/** Wire DTOs owned by Gateway. No persistence or service implementation types cross this boundary. */
public final class NotificationResponses {
    private NotificationResponses() {}
    public enum AlertType { SALES_DROP, MATERIAL_COST_RATIO_SPIKE, SETTLEMENT_AMOUNT_MISMATCH, SETTLEMENT_DELAY,
        RECURRING_COST_CHANGED, SCENARIO_SAFETY_MARGIN_DROPPED, LARGE_EXPENSE, FORECAST_DEVIATION, SCENARIO_RISK_CHANGED }
    public enum Severity { INFO, WARNING, CRITICAL }
    public enum ReferenceType { SCENARIO, SIMULATION_RESULT, TRANSACTION }
    public enum Metric { VERDICT, MINIMUM_MONTH_END_BALANCE, CASH_GAP, SALES_AMOUNT, MATERIAL_COST_RATIO, SETTLEMENT_AMOUNT, SETTLEMENT_DELAY_DAYS, RECURRING_COST, EXPENSE_AMOUNT, NET_CASHFLOW }
    public enum Unit { VERDICT, KRW, MONTH, RATIO, DAYS }
    public enum Operator { CHANGED_TO, APPEARED, MOVED_EARLIER, RELATIVE_DROP_AT_LEAST, GREATER_THAN_OR_EQUAL, LESS_THAN_OR_EQUAL, NOT_EQUAL }
    public enum AppliedFrom { NEXT_DETECTION }
    @Schema(types={"null"},name="NotificationNull")
    public static final class NullValue { private NullValue() {} }
    @Schema(name="NotificationReadRequest",requiredProperties={"read"},additionalProperties=Schema.AdditionalPropertiesValue.FALSE)
    public record ReadRequest(@Schema(allowableValues={"true"}) boolean read) {}
    @Schema(name="NotificationReadAllRequest",additionalProperties=Schema.AdditionalPropertiesValue.FALSE)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ReadAllRequest(@Schema(type="string",format="date-time") String before) {}
    @Schema(name="NotificationPreferenceRequest",requiredProperties={"autoReevaluationEnabled","inAppAlertEnabled"},additionalProperties=Schema.AdditionalPropertiesValue.FALSE)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PreferenceRequest(boolean autoReevaluationEnabled,boolean inAppAlertEnabled,@Schema(allowableValues={"false"},defaultValue="false") boolean pushEnabled,
        Map<AlertType,Boolean> typeSettings) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    @Schema(name="NotificationAmount",requiredProperties={"label","amount"})
    public record Amount(String label,long amount) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(name="NotificationRelatedRef",requiredProperties={"type","id","available"})
    public record RelatedRef(ReferenceType type,String id,@Schema(types={"boolean","null"}) Boolean available) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(name="NotificationAlert",requiredProperties={"alertId","type","severity","title","body","causeEventIds","relatedRef","dedupKey","read","createdAt"})
    public record Alert(String alertId,AlertType type,Severity severity,String title,String body,
        @JsonInclude(JsonInclude.Include.NON_NULL) Amount previousValue,
        @JsonInclude(JsonInclude.Include.NON_NULL) Amount currentValue,
        @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal changeRate,List<String> causeEventIds,
        @Schema(implementation=Object.class,anyOf={RelatedRef.class,NullValue.class}) RelatedRef relatedRef,
        String dedupKey,boolean read,OffsetDateTime createdAt) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    @Schema(name="NotificationPage",requiredProperties={"number","size","totalElements","totalPages"})
    public record Page(@Schema(minimum="0") int number,@Schema(minimum="1",maximum="100") int size,
        @Schema(minimum="0") long totalElements,@Schema(minimum="0") long totalPages) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    @Schema(name="NotificationAlertList",requiredProperties={"content","page","unreadCount"})
    public record AlertList(List<Alert> content,Page page,@Schema(minimum="0") long unreadCount) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(name="NotificationDetectorThreshold")
    public record DetectorThreshold(BigDecimal warning,BigDecimal critical) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(name="NotificationDetector",requiredProperties={"name","version"})
    public record Detector(String name,String version,String baselineWindow,Integer minimumSamples,DetectorThreshold threshold,Integer sampleCount,List<String> exceptionRule) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(name="NotificationChange",requiredProperties={"metric","before","after","unit"})
    public record Change(Metric metric,@Schema(types={"string","number","null"}) Object before,
        @Schema(types={"string","number","null"}) Object after,Unit unit) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    @Schema(name="NotificationCondition",requiredProperties={"metric","operator","value","unit"})
    public record Condition(Metric metric,Operator operator,@Schema(types={"string","number"}) Object value,Unit unit) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    @Schema(name="NotificationAppliedRule",requiredProperties={"version","conditions"})
    public record AppliedRule(String version,List<Condition> conditions) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(name="NotificationAlertDetail",requiredProperties={"alertId","type","severity","title","body","causeEventIds","relatedRef","dedupKey","read","createdAt","detector","evidence","twinVersion","changes","appliedRule"})
    public record Detail(String alertId,AlertType type,Severity severity,String title,String body,
        @JsonInclude(JsonInclude.Include.NON_NULL) Amount previousValue,
        @JsonInclude(JsonInclude.Include.NON_NULL) Amount currentValue,
        @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal changeRate,List<String> causeEventIds,
        @Schema(implementation=Object.class,anyOf={RelatedRef.class,NullValue.class}) RelatedRef relatedRef,
        String dedupKey,boolean read,OffsetDateTime createdAt,
        @Schema(implementation=Object.class,anyOf={Detector.class,NullValue.class}) Detector detector,
        List<Amount> evidence,@Schema(types={"integer","null"},minimum="1") Long twinVersion,List<Change> changes,AppliedRule appliedRule) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    @Schema(name="NotificationReadResult",requiredProperties={"alertId","read","unreadCount"})
    public record ReadResult(String alertId,@Schema(allowableValues={"true"}) boolean read,@Schema(minimum="0") long unreadCount) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    @Schema(name="NotificationReadAllResult",requiredProperties={"updatedCount","unreadCount"})
    public record ReadAllResult(@Schema(minimum="0") int updatedCount,@Schema(minimum="0") long unreadCount) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(name="NotificationThresholds",requiredProperties={"salesDropWarning","salesDropCritical","materialCostRatioRiseWarning","settlementDelayDaysWarning","recurringCostRiseWarning","scenarioCashDropWarning","cooldownMinutes"})
    public record Thresholds(BigDecimal salesDropWarning,@Schema(types={"number","null"}) BigDecimal salesDropCritical,
        BigDecimal materialCostRatioRiseWarning,int settlementDelayDaysWarning,BigDecimal recurringCostRiseWarning,
        BigDecimal scenarioCashDropWarning,int cooldownMinutes) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(name="NotificationPreferences",requiredProperties={"autoReevaluationEnabled","inAppAlertEnabled","pushEnabled","thresholds","updatedAt"})
    public record Preferences(boolean autoReevaluationEnabled,boolean inAppAlertEnabled,@Schema(allowableValues={"false"}) boolean pushEnabled,
        Thresholds thresholds,@Schema(types={"string","null"},format="date-time") OffsetDateTime updatedAt,
        @JsonInclude(JsonInclude.Include.NON_NULL) Map<AlertType,Boolean> typeSettings) {
        public Preferences(boolean autoReevaluationEnabled,boolean inAppAlertEnabled,boolean pushEnabled,
            Thresholds thresholds,OffsetDateTime updatedAt) {
            this(autoReevaluationEnabled,inAppAlertEnabled,pushEnabled,thresholds,updatedAt,null);
        }
    }
    @JsonIgnoreProperties(ignoreUnknown=true)
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @Schema(name="NotificationPreferenceUpdate",requiredProperties={"autoReevaluationEnabled","inAppAlertEnabled","pushEnabled","thresholds","updatedAt","appliedFrom"})
    public record PreferenceUpdate(boolean autoReevaluationEnabled,boolean inAppAlertEnabled,@Schema(allowableValues={"false"}) boolean pushEnabled,
        Thresholds thresholds,@Schema(types={"string","null"},format="date-time") OffsetDateTime updatedAt,AppliedFrom appliedFrom,
        @JsonInclude(JsonInclude.Include.NON_NULL) Map<AlertType,Boolean> typeSettings) {}
}
