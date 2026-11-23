package com.ssafy.apseogage.notification.alert.domain;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.util.List;
import java.util.ArrayList;
import java.util.Objects;
import java.time.YearMonth;
import java.math.MathContext;

public final class RiskPolicy {
    private RiskPolicy() {}
    public record Source(String scenarioId,long twinVersion,String previousResultId,String currentResultId,
        String beforeVerdict,String afterVerdict,Long beforeBalance,Long afterBalance,
        String beforeGap,String afterGap,String dedupKey) {}
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Change(String metric,Object before,Object after,String unit) {}
    public record Condition(String metric,String operator,Object value,String unit) {}
    public record Decision(String severity,List<Change> changes,List<Condition> conditions,BigDecimal changeRate) {}
    public static Decision evaluate(Source source,BigDecimal dropThreshold) {
        var changes=new ArrayList<Change>();
        var conditions=new ArrayList<Condition>();
        if(!Objects.equals(source.beforeVerdict(),source.afterVerdict()))
            changes.add(new Change("VERDICT",source.beforeVerdict(),source.afterVerdict(),"VERDICT"));
        if(!Objects.equals(source.beforeBalance(),source.afterBalance()))
            changes.add(new Change("MINIMUM_MONTH_END_BALANCE",source.beforeBalance(),source.afterBalance(),"KRW"));
        if(!Objects.equals(source.beforeGap(),source.afterGap()))
            changes.add(new Change("CASH_GAP",source.beforeGap(),source.afterGap(),"MONTH"));
        boolean critical=false;
        boolean warning=false;
        if(!Objects.equals(source.beforeVerdict(),source.afterVerdict())) {
            if("CASH_GAP".equals(source.afterVerdict())) critical=true;
            if("RESERVE_BREACH".equals(source.afterVerdict()) && !"CASH_GAP".equals(source.beforeVerdict())) warning=true;
            if(critical || warning) conditions.add(new Condition("VERDICT","CHANGED_TO",source.afterVerdict(),"VERDICT"));
        }
        if(source.afterGap()!=null && (source.beforeGap()==null || YearMonth.parse(source.afterGap()).isBefore(YearMonth.parse(source.beforeGap())))) {
            critical=true;
            conditions.add(new Condition("CASH_GAP",source.beforeGap()==null?"APPEARED":"MOVED_EARLIER",source.afterGap(),"MONTH"));
        }
        BigDecimal rate=null;
        if(source.beforeBalance()!=null && source.beforeBalance()>0 && source.afterBalance()!=null) {
            BigDecimal before=BigDecimal.valueOf(source.beforeBalance());
            BigDecimal delta=BigDecimal.valueOf(source.afterBalance()).subtract(before);
            rate=delta.divide(before,MathContext.DECIMAL128);
            // Compare products, never a rounded ratio, at the inclusive threshold.
            if(delta.negate().compareTo(before.multiply(dropThreshold))>=0) {
                warning=true;
                conditions.add(new Condition("MINIMUM_MONTH_END_BALANCE","RELATIVE_DROP_AT_LEAST",dropThreshold,"RATIO"));
            }
        }
        return new Decision(critical?"CRITICAL":warning?"WARNING":"NONE",List.copyOf(changes),List.copyOf(conditions),rate);
    }
}
