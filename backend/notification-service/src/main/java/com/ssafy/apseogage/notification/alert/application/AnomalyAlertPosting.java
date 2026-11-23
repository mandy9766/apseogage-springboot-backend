package com.ssafy.apseogage.notification.alert.application;

import com.ssafy.apseogage.notification.alert.domain.AlertDtos.*;
import com.ssafy.apseogage.notification.alert.domain.RiskPolicy;
import com.ssafy.apseogage.notification.alert.infrastructure.AlertRepository;
import com.ssafy.apseogage.notification.common.event.EventEnvelope;
import java.time.Clock;
import java.time.Duration;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Accepts Financial's frozen detection; never recalculates a detection from live data. */
@Service
public class AnomalyAlertPosting {
    private static final Map<String,String> METRICS=Map.of("SALES_DROP","SALES_AMOUNT","MATERIAL_COST_RATIO_SPIKE","MATERIAL_COST_RATIO",
        "SETTLEMENT_AMOUNT_MISMATCH","SETTLEMENT_AMOUNT","SETTLEMENT_DELAY","SETTLEMENT_DELAY_DAYS",
        "RECURRING_COST_CHANGED","RECURRING_COST","LARGE_EXPENSE","EXPENSE_AMOUNT","FORECAST_DEVIATION","NET_CASHFLOW");
    private final AlertRepository repository;
    private final ObjectMapper json;
    private final Clock clock;
    public AnomalyAlertPosting(AlertRepository repository,ObjectMapper json,Clock clock) { this.repository=repository;this.json=json;this.clock=clock; }
    @Transactional(propagation=Propagation.MANDATORY)
    public void post(EventEnvelope event) {
        require(event.businessId()>0 && event.schemaVersion()==1);
        JsonNode p=json.valueToTree(event.payload()); object(p);
        String id=text(p,"anomalyId",40); require(id.matches("ano_[0-9A-HJKMNP-TV-Z]{26}"));
        long store=positive(p,"storeId"),twin=positive(p,"twinVersion");
        String type=text(p,"alertType",50),metric=METRICS.get(type); require(metric!=null);
        require(text(p,"severity",20).equals("WARNING"));
        String dedup=text(p,"dedupKey",255); require(dedup.equals("ANOMALY:"+id));
        String scope=text(p,"scopeKey",160); require(scope.matches("[A-Za-z0-9:_./-]+"));
        String title=text(p,"title",200),body=text(p,"body",1000);
        require(!p.has("relatedRef") || p.get("relatedRef").isNull());
        Amount before=amount(p.get("previousValue")),after=amount(p.get("currentValue"));
        if(Set.of("MATERIAL_COST_RATIO","SETTLEMENT_DELAY_DAYS").contains(metric)) require(before==null && after==null);
        JsonNode rate=p.get("changeRate"); if(rate!=null&&!rate.isNull()) number(rate);
        List<String> causes=new ArrayList<>();
        for(var item:array(field(p,"causeEventIds"))) { require(item.isString()&&item.asText().matches("cfe_[0-9A-HJKMNP-TV-Z]{26}")); causes.add(item.asText()); }
        require(new HashSet<>(causes).size()==causes.size());
        JsonNode d=field(p,"detector");object(d);require(text(d,"detectorVersion",100).equals("anomaly-1.0"));
        String window=text(d,"baselineWindow",200);long minimum=nonnegative(d,"minimumSamples"),samples=nonnegative(d,"sampleCount");
        require(minimum<=Integer.MAX_VALUE && samples<=Integer.MAX_VALUE && samples>=minimum);
        List<String> exceptions=new ArrayList<>();for(var e:array(field(d,"exceptionRule"))) {require(e.isString()&&!e.asText().isBlank()&&e.asText().length()<=200);exceptions.add(e.asText());}
        Map<String,Object> detector=Map.of("name",type,"version","anomaly-1.0","baselineWindow",window,"minimumSamples",minimum,"sampleCount",samples,"exceptionRule",exceptions);
        List<Evidence> evidence=new ArrayList<>();for(var e:array(field(p,"evidence"))) {var a=amount(e);require(a!=null);evidence.add(new Evidence(a.label(),a.amount()));}
        List<RiskPolicy.Change> changes=new ArrayList<>();
        for(var c:array(field(p,"changes"))) {
            object(c);require(text(c,"metric",50).equals(metric));String unit=text(c,"unit",10);require(unit.equals(unit(metric)));
            var b=field(c,"before");var a=field(c,"after");value(b,unit);value(a,unit);
            changes.add(new RiskPolicy.Change(metric,numeric(b),numeric(a),unit));
        }
        require(!changes.isEmpty());
        JsonNode rule=field(p,"appliedRule");object(rule);require(text(rule,"version",100).equals("anomaly-1.0"));
        List<RiskPolicy.Condition> conditions=new ArrayList<>();
        for(var c:array(field(rule,"conditions"))) {
            object(c);require(text(c,"metric",50).equals(metric));String operator=text(c,"operator",50),unit=text(c,"unit",10);
            require(Set.of("GREATER_THAN_OR_EQUAL","LESS_THAN_OR_EQUAL","NOT_EQUAL").contains(operator));
            require(unit.equals(unit(metric)) || (unit.equals("RATIO")&&unit(metric).equals("KRW")));
            JsonNode v=field(c,"value");require(!v.isNull());value(v,unit);
            conditions.add(new RiskPolicy.Condition(metric,operator,numeric(v),unit));
        }
        require(!conditions.isEmpty());
        var detail=new DetailSnapshot(null,null,rate==null||rate.isNull()?null:rate.decimalValue(),List.copyOf(causes),null,detector,List.copyOf(evidence),twin,List.copyOf(changes),new AppliedRule("anomaly-1.0",List.copyOf(conditions)),before,after,scope);
        if(!repository.claimSource(event.businessId(),dedup,event.eventId(),event.payload(),clock.instant())) return;
        Long alert=null;
        for(var recipient:repository.lockConsents(event.businessId())) {
            if(!recipient.inApp() || !repository.typeEnabled(recipient.userId(),event.businessId(),type)) continue;
            var now=clock.instant();var last=repository.lastAnomalyPosted(recipient.userId(),event.businessId(),store,type,scope);
            if(last!=null&&now.isBefore(last.plus(Duration.ofHours(24)))) continue;
            if(alert==null) alert=repository.createAnomaly(event.businessId(),store,type,title,body,dedup,event.eventId(),detail,now);
            repository.receipt(alert,recipient.userId(),now);repository.audit("ALERT_CREATED",event.businessId(),recipient.userId(),alert,detail,now);
        }
    }
    private static String unit(String metric) { return metric.equals("MATERIAL_COST_RATIO")?"RATIO":metric.equals("SETTLEMENT_DELAY_DAYS")?"DAYS":"KRW"; }
    private static Object numeric(JsonNode n) {return n.isNull()?null:n.isIntegralNumber()?n.longValue():n.decimalValue();}
    private static void value(JsonNode n,String unit) {if(n.isNull())return;if(unit.equals("RATIO"))number(n);else {integer(n);if(unit.equals("DAYS"))require(n.longValue()>=0);}}
    private static Amount amount(JsonNode n) {if(n==null||n.isNull())return null;object(n);return new Amount(text(n,"label",200),integer(field(n,"amount")));}
    private static long positive(JsonNode n,String key) {long v=integer(field(n,key));require(v>0);return v;}
    private static long nonnegative(JsonNode n,String key) {long v=integer(field(n,key));require(v>=0);return v;}
    private static long integer(JsonNode n) {require(n.isIntegralNumber()&&n.canConvertToLong());return n.longValue();}
    private static void number(JsonNode n) {require(n.isNumber()&&Double.isFinite(n.doubleValue()));}
    private static String text(JsonNode n,String key,int max) {JsonNode v=field(n,key);require(v.isString()&&!v.asText().isBlank()&&v.asText().length()<=max);return v.asText();}
    private static JsonNode field(JsonNode n,String key) {JsonNode v=n.get(key);require(v!=null);return v;}
    private static JsonNode array(JsonNode n) {require(n.isArray());return n;}
    private static void object(JsonNode n) {require(n!=null&&n.isObject());}
    private static void require(boolean valid) {if(!valid)throw new IllegalArgumentException("Invalid anomaly source payload");}
}
