package com.ssafy.apseogage.gateway.transaction;

import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** Exact public request projection and fail-closed Financial response projection. */
final class PlannedCashFlowContract {
    private PlannedCashFlowContract() { }
    private static final Set<String> REQUEST=Set.of("direction","amount","plannedAt","category","description","recurrence");
    private static final Set<String> RULE=Set.of("frequency","interval","dayOfMonth","effectiveFrom","effectiveTo","invalidDayPolicy");
    private static BusinessException bad(){return new BusinessException(ErrorCode.VALIDATION_ERROR);}
    static BusinessException invalid(){return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);}
    private static String date(JsonNode node, boolean request){
        if(node==null||!node.isTextual()||!node.asText().matches("\\d{4}-\\d{2}-\\d{2}"))throw request?bad():invalid();
        try { LocalDate.parse(node.asText()); } catch(RuntimeException e) { throw request?bad():invalid(); }
        return node.asText();
    }
    private static long money(JsonNode node, boolean request){
        if(node==null||!node.isIntegralNumber()||!node.canConvertToLong()||node.longValue()<0)throw request?bad():invalid();
        return node.longValue();
    }
    private static String code(JsonNode node, Set<String> options, boolean request){
        if(node==null||!node.isTextual()||!options.contains(node.asText()))throw request?bad():invalid();
        return node.asText();
    }
    private static void keys(JsonNode node,Set<String> allowed,boolean request){
        if(node==null||!node.isObject()||!allowed.containsAll(node.propertyNames()))throw request?bad():invalid();
    }
    static ObjectNode request(JsonNode body,ObjectMapper mapper){
        keys(body,REQUEST,true);
        var out=mapper.createObjectNode();
        out.put("direction",code(body.get("direction"),Set.of("IN","OUT"),true));
        out.put("amount",money(body.get("amount"),true));
        out.put("plannedAt",date(body.get("plannedAt"),true));
        JsonNode category=body.get("category");
        if(category!=null&&!category.isNull())out.put("category",code(category,TransactionContract.CATEGORIES,true));
        JsonNode description=body.get("description");
        if(description!=null&&!description.isNull()){
            if(!description.isTextual()||description.asText().length()>255)throw bad();
            out.put("description",description.asText());
        }
        JsonNode rule=body.get("recurrence");
        if(rule!=null&&!rule.isNull()){
            keys(rule,RULE,true);
            var r=out.putObject("recurrence");
            String frequency=rule.hasNonNull("frequency")?code(rule.get("frequency"),Set.of("MONTHLY"),true):"MONTHLY";
            if(rule.has("frequency")&&rule.get("frequency").isNull())throw bad();
            r.put("frequency",frequency);
            JsonNode interval=rule.get("interval");
            if(interval!=null&&(!interval.isIntegralNumber()||!interval.canConvertToInt()||interval.intValue()!=1))throw bad();
            r.put("interval",1);
            JsonNode day=rule.get("dayOfMonth");
            if(day==null||!day.isIntegralNumber()||!day.canConvertToInt()||day.intValue()<1||day.intValue()>31)throw bad();
            r.put("dayOfMonth",day.intValue());
            String from=rule.hasNonNull("effectiveFrom")?date(rule.get("effectiveFrom"),true):out.get("plannedAt").asText();
            r.put("effectiveFrom",from);
            if(rule.hasNonNull("effectiveTo")){
                String to=date(rule.get("effectiveTo"),true);
                if(LocalDate.parse(to).isBefore(LocalDate.parse(from)))throw bad();
                r.put("effectiveTo",to);
            }
            String policy=rule.hasNonNull("invalidDayPolicy")?code(rule.get("invalidDayPolicy"),Set.of("LAST_CALENDAR_DAY"),true):"LAST_CALENDAR_DAY";
            if(rule.has("invalidDayPolicy")&&rule.get("invalidDayPolicy").isNull())throw bad();
            r.put("invalidDayPolicy",policy);
        }
        return out;
    }
    record Rule(String frequency,int interval,int dayOfMonth,String effectiveFrom,String effectiveTo,String invalidDayPolicy) { }
    record Item(String plannedId,String direction,long amount,String plannedAt,String category,String description,
                String flowStatus,Rule recurrence,boolean excluded,String createdAt,String updatedAt) { }
    static List<Item> list(JsonNode node){
        if(node==null||!node.isArray()||node.size()>10000)throw invalid();
        var items=new ArrayList<Item>();for(var item:node)items.add(item(item));return List.copyOf(items);
    }
    static Item item(JsonNode node){
        if(node==null||!node.isObject())throw invalid();
        String id=requiredText(node,"plannedId");if(!id.matches("cfe_[A-Za-z0-9]{1,64}"))throw invalid();
        String direction=code(node.get("direction"),Set.of("IN","OUT"),false);
        long amount=money(node.get("amount"),false);
        String plannedAt=date(node.get("plannedAt"),false);
        String category=code(node.get("category"),TransactionContract.CATEGORIES,false);
        String description=optionalText(node,"description");if(description!=null&&description.length()>255)throw invalid();
        code(node.get("flowStatus"),Set.of("PLANNED"),false);
        JsonNode rawRule=node.get("recurrence");Rule rule=null;
        if(rawRule!=null&&!rawRule.isNull()){
            keys(rawRule,RULE,false);
            int interval=integer(rawRule.get("interval"),1,1);
            int day=integer(rawRule.get("dayOfMonth"),1,31);
            rule=new Rule(code(rawRule.get("frequency"),Set.of("MONTHLY"),false),interval,day,
                date(rawRule.get("effectiveFrom"),false),rawRule.hasNonNull("effectiveTo")?date(rawRule.get("effectiveTo"),false):null,
                code(rawRule.get("invalidDayPolicy"),Set.of("LAST_CALENDAR_DAY"),false));
            if(rule.effectiveTo()!=null&&LocalDate.parse(rule.effectiveTo()).isBefore(LocalDate.parse(rule.effectiveFrom())))throw invalid();
        }
        JsonNode excluded=node.get("excluded");if(excluded==null||!excluded.isBoolean())throw invalid();
        String created=timestamp(node,"createdAt"),updated=timestamp(node,"updatedAt");
        return new Item(id,direction,amount,plannedAt,category,description,"PLANNED",rule,excluded.booleanValue(),created,updated);
    }
    private static int integer(JsonNode n,int min,int max){if(n==null||!n.isIntegralNumber()||!n.canConvertToInt()||n.intValue()<min||n.intValue()>max)throw invalid();return n.intValue();}
    private static String requiredText(JsonNode n,String key){JsonNode v=n.get(key);if(v==null||!v.isTextual()||v.asText().isBlank())throw invalid();return v.asText();}
    private static String optionalText(JsonNode n,String key){JsonNode v=n.get(key);if(v==null||v.isNull())return null;if(!v.isTextual())throw invalid();return v.asText();}
    private static String timestamp(JsonNode n,String key){String value=requiredText(n,key);try{OffsetDateTime.parse(value);}catch(RuntimeException e){throw invalid();}return value;}
}
