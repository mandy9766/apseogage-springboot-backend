package com.ssafy.apseogage.notification.alert.domain;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Explicit response records: no persistence identity or internal context is serialized. */
public final class AlertDtos {
    private AlertDtos() {}
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Thresholds(BigDecimal salesDropWarning,BigDecimal salesDropCritical,
        BigDecimal materialCostRatioRiseWarning,int settlementDelayDaysWarning,
        BigDecimal recurringCostRiseWarning,BigDecimal scenarioCashDropWarning,int cooldownMinutes) {}
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Preferences(boolean autoReevaluationEnabled,boolean inAppAlertEnabled,boolean pushEnabled,
        Thresholds thresholds,Instant updatedAt,Map<String,Boolean> typeSettings,
        @JsonInclude(JsonInclude.Include.NON_NULL) String appliedFrom) {}
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record RelatedRef(String type,String id,Boolean available) {}
    public record Evidence(String label,long amount) {}
    public record Amount(String label,long amount) {}
    public record AppliedRule(String version,List<RiskPolicy.Condition> conditions) {}
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Metrics(String verdict,Long minimumMonthEndBalance,String cashGap) {}
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record DetailSnapshot(Metrics previousValue,Metrics currentValue,
        @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal changeRate,List<String> causeEventIds,
        RelatedRef relatedRef,Object detector,List<Evidence> evidence,Long twinVersion,
        List<RiskPolicy.Change> changes,AppliedRule appliedRule,
        Amount anomalyPreviousValue,Amount anomalyCurrentValue,String scopeKey) {
        public DetailSnapshot(Metrics previousValue,Metrics currentValue,BigDecimal changeRate,List<String> causeEventIds,
            RelatedRef relatedRef,Object detector,List<Evidence> evidence,Long twinVersion,List<RiskPolicy.Change> changes,AppliedRule appliedRule) {
            this(previousValue,currentValue,changeRate,causeEventIds,relatedRef,detector,evidence,twinVersion,changes,appliedRule,null,null,null);
        }
    }
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Alert(String alertId,String type,String severity,String title,String body,
        @JsonInclude(JsonInclude.Include.NON_NULL) Amount previousValue,
        @JsonInclude(JsonInclude.Include.NON_NULL) Amount currentValue,
        @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal changeRate,List<String> causeEventIds,
        RelatedRef relatedRef,String dedupKey,boolean read,Instant createdAt) {}
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Detail(String alertId,String type,String severity,String title,String body,
        @JsonInclude(JsonInclude.Include.NON_NULL) Amount previousValue,
        @JsonInclude(JsonInclude.Include.NON_NULL) Amount currentValue,
        @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal changeRate,List<String> causeEventIds,
        RelatedRef relatedRef,String dedupKey,boolean read,Instant createdAt,Object detector,
        List<Evidence> evidence,Long twinVersion,List<RiskPolicy.Change> changes,AppliedRule appliedRule) {}
    public record Page(int number,int size,long totalElements,long totalPages) {}
    public record AlertList(List<Alert> content,Page page,long unreadCount) {}
    public record ReadResult(String alertId,boolean read,long unreadCount) {}
    public record ReadAllResult(int updatedCount,long unreadCount) {}
    public record Policy(String version,Thresholds thresholds) {}
}
