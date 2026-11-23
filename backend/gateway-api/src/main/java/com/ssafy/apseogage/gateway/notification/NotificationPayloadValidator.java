package com.ssafy.apseogage.gateway.notification;

import com.ssafy.apseogage.gateway.notification.NotificationResponses.*;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.Set;
import tools.jackson.databind.JsonNode;

/** Validate JSON token types before binding: Jackson's scalar coercion must not create valid-looking success. */
final class NotificationPayloadValidator {
    private NotificationPayloadValidator() {}
    static boolean publicId(String value,String prefix) { return value!=null && value.matches(prefix+"[0-9A-HJKMNP-TV-Z]{26}"); }
    static void validate(JsonNode n,Class<?> type,String requestedId,Integer requestedPage,Integer requestedSize) {
        object(n);
        if(type==AlertList.class) {
            array(field(n,"content"));for(JsonNode item:n.get("content")) alert(item);
            JsonNode p=field(n,"page");object(p);long number=count(p,"number",Integer.MAX_VALUE);long size=count(p,"size",100);require(size>=1);
            require(requestedPage!=null&&requestedSize!=null&&number==requestedPage&&size==requestedSize);
            long total=count(p,"totalElements",Long.MAX_VALUE),pages=count(p,"totalPages",Long.MAX_VALUE);
            require(pages==total/size+(total%size==0?0:1));require(n.get("content").size()<=size && n.get("content").size()<=total);
            count(n,"unreadCount",Long.MAX_VALUE);
        } else if(type==Detail.class) {
            alert(n);require(text(n,"alertId").equals(requestedId));
            JsonNode detector=field(n,"detector");if(!detector.isNull()) detector(detector);
            array(field(n,"evidence"));for(JsonNode item:n.get("evidence")) amount(item);
            JsonNode version=field(n,"twinVersion");if(!version.isNull()) require(integer(version)>=1);
            array(field(n,"changes"));for(JsonNode item:n.get("changes")) change(item);
            JsonNode rule=field(n,"appliedRule");object(rule);text(rule,"version");array(field(rule,"conditions"));for(JsonNode item:rule.get("conditions")) condition(item);
        } else if(type==ReadResult.class) {
            require(publicId(text(n,"alertId"),"alt_") && text(n,"alertId").equals(requestedId));require(bool(n,"read"));count(n,"unreadCount",Long.MAX_VALUE);
        } else if(type==ReadAllResult.class) {
            count(n,"updatedCount",Integer.MAX_VALUE);count(n,"unreadCount",Long.MAX_VALUE);
        } else if(type==Preferences.class || type==PreferenceUpdate.class) {
            bool(n,"autoReevaluationEnabled");bool(n,"inAppAlertEnabled");require(!bool(n,"pushEnabled"));
            // Older Notification versions may omit this additive field during a rolling upgrade.
            if(n.has("typeSettings")) {
                JsonNode settings=n.get("typeSettings");object(settings);
                require(settings.size()==AlertType.values().length);
                for(AlertType alertType:AlertType.values()) bool(settings,alertType.name());
            }
            JsonNode updated=field(n,"updatedAt");if(!updated.isNull()) timestamp(updated);
            JsonNode t=field(n,"thresholds");object(t);
            for(String key:Set.of("salesDropWarning","materialCostRatioRiseWarning","recurringCostRiseWarning","scenarioCashDropWarning")) number(field(t,key));
            JsonNode critical=field(t,"salesDropCritical");if(!critical.isNull())number(critical);
            count(t,"settlementDelayDaysWarning",Integer.MAX_VALUE);count(t,"cooldownMinutes",Integer.MAX_VALUE);
            if(type==PreferenceUpdate.class) require(text(n,"appliedFrom").equals("NEXT_DETECTION"));
        } else throw new IllegalArgumentException("Unsupported notification response");
    }
    private static void alert(JsonNode n) {
        object(n);require(publicId(text(n,"alertId"),"alt_"));enumeration(n,"type",AlertType.class);enumeration(n,"severity",Severity.class);
        text(n,"title");text(n,"body");text(n,"dedupKey");bool(n,"read");timestamp(field(n,"createdAt"));
        for(String key:Set.of("previousValue","currentValue")) if(n.has(key))amount(n.get(key));
        if(n.has("changeRate")) number(n.get("changeRate"));
        array(field(n,"causeEventIds"));for(JsonNode event:n.get("causeEventIds")) require(publicId(string(event),"cfe_"));
        JsonNode ref=field(n,"relatedRef");
        if(!ref.isNull()) {
            object(ref);ReferenceType type=enumeration(ref,"type",ReferenceType.class);
            String prefix=switch(type){case SCENARIO->"scn_";case SIMULATION_RESULT->"res_";case TRANSACTION->"cfe_";};
            require(publicId(text(ref,"id"),prefix));JsonNode available=field(ref,"available");require(available.isNull()||available.isBoolean());
        }
    }
    private static void amount(JsonNode n) { object(n);text(n,"label");integer(field(n,"amount")); }
    private static void detector(JsonNode n) {
        object(n);text(n,"name");text(n,"version");if(n.has("baselineWindow"))text(n,"baselineWindow");
        if(n.has("minimumSamples"))count(n,"minimumSamples",Integer.MAX_VALUE);
        if(n.has("sampleCount"))count(n,"sampleCount",Integer.MAX_VALUE);
        if(n.has("exceptionRule")) {array(n.get("exceptionRule"));for(JsonNode item:n.get("exceptionRule"))string(item);}
        if(n.has("threshold")) { JsonNode t=n.get("threshold");object(t);for(String key:Set.of("warning","critical"))if(t.has(key))number(t.get(key)); }
    }
    private static void change(JsonNode n) {
        object(n);Metric metric=enumeration(n,"metric",Metric.class);String unit=text(n,"unit");
        require(unit.equals(switch(metric){case VERDICT->"VERDICT";case MINIMUM_MONTH_END_BALANCE,SALES_AMOUNT,SETTLEMENT_AMOUNT,RECURRING_COST,EXPENSE_AMOUNT,NET_CASHFLOW->"KRW";case MATERIAL_COST_RATIO->"RATIO";case SETTLEMENT_DELAY_DAYS->"DAYS";case CASH_GAP->"MONTH";}));
        metricValue(metric,field(n,"before"));metricValue(metric,field(n,"after"));
    }
    private static void metricValue(Metric metric,JsonNode value) {
        if(value.isNull()) { require(metric!=Metric.VERDICT);return; }
        switch(metric) {
            case VERDICT -> require(Set.of("SAFE","RESERVE_BREACH","CASH_GAP").contains(string(value)));
            case MINIMUM_MONTH_END_BALANCE,SALES_AMOUNT,SETTLEMENT_AMOUNT,RECURRING_COST,EXPENSE_AMOUNT,NET_CASHFLOW -> integer(value);
            case MATERIAL_COST_RATIO -> number(value);
            case SETTLEMENT_DELAY_DAYS -> require(integer(value)>=0);
            case CASH_GAP -> month(value);
        }
    }
    private static void condition(JsonNode n) {
        object(n);Metric metric=enumeration(n,"metric",Metric.class);Operator operator=enumeration(n,"operator",Operator.class);
        String unit=text(n,"unit");JsonNode value=field(n,"value");
        switch(operator) {
            case GREATER_THAN_OR_EQUAL,LESS_THAN_OR_EQUAL,NOT_EQUAL -> {
                require(!Set.of(Metric.VERDICT,Metric.CASH_GAP,Metric.MINIMUM_MONTH_END_BALANCE).contains(metric));
                if(metric==Metric.MATERIAL_COST_RATIO) {require(unit.equals("RATIO"));number(value);}
                else if(metric==Metric.SETTLEMENT_DELAY_DAYS) {require(unit.equals("DAYS"));require(integer(value)>=0);}
                else {require(unit.equals("KRW")||unit.equals("RATIO"));if(unit.equals("KRW"))integer(value);else number(value);}
            }
            case CHANGED_TO -> { require(metric==Metric.VERDICT && unit.equals("VERDICT"));require(!value.isNull());metricValue(metric,value); }
            case APPEARED,MOVED_EARLIER -> { require(metric==Metric.CASH_GAP && unit.equals("MONTH"));month(value); }
            case RELATIVE_DROP_AT_LEAST -> { require(metric==Metric.MINIMUM_MONTH_END_BALANCE && unit.equals("RATIO"));number(value);require(value.decimalValue().signum()>0); }
        }
    }
    private static void month(JsonNode n) { String value=string(n);require(value.matches("[0-9]{4}-[0-9]{2}"));YearMonth.parse(value); }
    private static void timestamp(JsonNode n) { OffsetDateTime.parse(string(n)); }
    private static long count(JsonNode n,String key,long max) { long v=integer(field(n,key));require(v>=0&&v<=max);return v; }
    private static long integer(JsonNode n) { require(n.isIntegralNumber()&&n.canConvertToLong());return n.longValue(); }
    private static void number(JsonNode n) { require(n.isNumber());require(Double.isFinite(n.doubleValue())); }
    private static boolean bool(JsonNode n,String key) { JsonNode value=field(n,key);require(value.isBoolean());return value.booleanValue(); }
    private static String text(JsonNode n,String key) { return string(field(n,key)); }
    private static String string(JsonNode n) { require(n.isString()&&!n.asText().isBlank());return n.asText(); }
    private static JsonNode field(JsonNode n,String key) { require(n.has(key));return n.get(key); }
    private static void object(JsonNode n) { require(n!=null&&n.isObject()); }
    private static void array(JsonNode n) { require(n.isArray()); }
    private static <E extends Enum<E>> E enumeration(JsonNode n,String key,Class<E> type) { return Enum.valueOf(type,text(n,key)); }
    private static void require(boolean value) { if(!value)throw new IllegalArgumentException("Invalid notification response"); }
}
