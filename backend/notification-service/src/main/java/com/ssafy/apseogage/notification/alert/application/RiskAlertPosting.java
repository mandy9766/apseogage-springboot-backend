package com.ssafy.apseogage.notification.alert.application;

import com.ssafy.apseogage.notification.alert.domain.AlertDtos.*;
import com.ssafy.apseogage.notification.alert.domain.RiskPolicy;
import com.ssafy.apseogage.notification.alert.infrastructure.AlertRepository;
import com.ssafy.apseogage.notification.alert.infrastructure.CooldownCache;
import com.ssafy.apseogage.notification.common.api.PublicId;
import com.ssafy.apseogage.notification.common.event.EventEnvelope;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
public class RiskAlertPosting {
    private final AlertRepository repository;
    private final CooldownCache cooldown;
    private final ObjectMapper json;
    private final Clock clock;
    public RiskAlertPosting(AlertRepository repository,CooldownCache cooldown,ObjectMapper json,Clock clock) {
        this.repository=repository; this.cooldown=cooldown;
        this.json=json.rebuild().changeDefaultPropertyInclusion(v->com.fasterxml.jackson.annotation.JsonInclude.Value.construct(com.fasterxml.jackson.annotation.JsonInclude.Include.ALWAYS,com.fasterxml.jackson.annotation.JsonInclude.Include.ALWAYS)).build();
        this.clock=clock;
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void post(EventEnvelope event) {
        if(event.businessId()<=0) throw new IllegalArgumentException("Invalid event scope");
        JsonNode payload=json.valueToTree(event.payload());
        var source=parse(payload);
        if(!repository.claimSource(event.businessId(),source.dedupKey(),event.eventId(),event.payload(),clock.instant())) return;
        var policy=repository.policy();
        var decision=RiskPolicy.evaluate(source,policy.thresholds().scenarioCashDropWarning().abs());
        if("NONE".equals(decision.severity())) return;
        List<String> causes=new ArrayList<>();
        if(payload.has("causeEventIds")) {
            if(!payload.get("causeEventIds").isArray()) throw new IllegalArgumentException("Invalid cause events");
            for(var item:payload.get("causeEventIds")) causes.add(publicId(item.asText(),"cfe_"));
        }
        List<Evidence> evidence=new ArrayList<>();
        if(source.beforeBalance()!=null) evidence.add(new Evidence("이전 최저 월말 잔액",source.beforeBalance()));
        if(source.afterBalance()!=null) evidence.add(new Evidence("현재 최저 월말 잔액",source.afterBalance()));
        var detail=new DetailSnapshot(new Metrics(source.beforeVerdict(),source.beforeBalance(),source.beforeGap()),
            new Metrics(source.afterVerdict(),source.afterBalance(),source.afterGap()),decision.changeRate(),List.copyOf(causes),
            new RelatedRef("SIMULATION_RESULT",source.currentResultId(),null),null,List.copyOf(evidence),source.twinVersion(),
            decision.changes(),new AppliedRule(policy.version(),decision.conditions()));
        Long alert=null;
        // Same row locks as preference PUT; consent is rechecked after waiting for a withdrawal.
        for(var recipient:repository.lockConsents(event.businessId())) {
            if(!recipient.auto() || !recipient.inApp() || !recipient.typeSettings().get("SCENARIO_RISK_CHANGED")) continue;
            Instant now=clock.instant();
            Instant last=repository.lastPosted(recipient.userId(),event.businessId(),"SCENARIO_RISK_CHANGED",source.scenarioId());
            if(last!=null && now.isBefore(last.plus(Duration.ofMinutes(policy.thresholds().cooldownMinutes())))) continue;
            if(alert==null) alert=repository.createAlert(event.businessId(),source.scenarioId(),PublicId.generate(PublicId.Prefix.ALERT).value(),decision.severity(),source.dedupKey(),event.eventId(),detail,now);
            repository.receipt(alert,recipient.userId(),now);
            repository.audit("ALERT_CREATED",event.businessId(),recipient.userId(),alert,detail,now);
            cooldown.afterCommit(recipient.userId(),event.businessId(),"SCENARIO_RISK_CHANGED",source.scenarioId(),now,policy.thresholds().cooldownMinutes());
        }
    }
    private RiskPolicy.Source parse(JsonNode payload) {
        String scenario=publicId(text(payload,"scenarioId"),"scn_");
        long twin=positive(payload,"twinVersion");
        positive(payload,"scenarioVersion"); positive(payload,"storeId");
        String previous=publicId(text(payload,"previousResultId"),"res_");
        String current=publicId(text(payload,"currentResultId"),"res_");
        var verdict=object(payload,"verdict"); var balance=object(payload,"minimumMonthEndBalance"); var gap=object(payload,"cashGap");
        String beforeVerdict=nullableText(verdict,"before"),afterVerdict=nullableText(verdict,"after");
        Set<String> verdicts=Set.of("SAFE","RESERVE_BREACH","CASH_GAP");
        if(beforeVerdict==null || !verdicts.contains(beforeVerdict) || afterVerdict==null || !verdicts.contains(afterVerdict)) throw new IllegalArgumentException("Unknown verdict");
        nullableLong(balance,"delta");
        if(!Set.of("NONE","APPEARED","RESOLVED","MOVED").contains(text(gap,"change"))) throw new IllegalArgumentException("Unknown cash gap change");
        if(payload.has("changeReason")) nullableText(payload,"changeReason");
        String beforeGap=nullableText(gap,"before"),afterGap=nullableText(gap,"after");
        if(beforeGap!=null) YearMonth.parse(beforeGap); if(afterGap!=null) YearMonth.parse(afterGap);
        String dedup=text(payload,"dedupKey");
        if(!dedup.equals("SCENARIO_RISK:"+scenario+":twin"+twin)) throw new IllegalArgumentException("Invalid source dedup key");
        return new RiskPolicy.Source(scenario,twin,previous,current,beforeVerdict,afterVerdict,nullableLong(balance,"before"),nullableLong(balance,"after"),beforeGap,afterGap,dedup);
    }
    private static JsonNode object(JsonNode n,String key) { JsonNode v=n.get(key); if(v==null||!v.isObject()) throw new IllegalArgumentException("Missing source object"); return v; }
    private static String text(JsonNode n,String key) { String v=nullableText(n,key); if(v==null) throw new IllegalArgumentException("Missing source text"); return v; }
    // Producer NON_NULL serialization can omit a nullable source metric. Omitted is unknown, never zero.
    private static String nullableText(JsonNode n,String key) { JsonNode v=n.get(key); if(v==null||v.isNull()) return null; if(!v.isString()) throw new IllegalArgumentException("Invalid source text"); return v.asText(); }
    private static Long nullableLong(JsonNode n,String key) { JsonNode v=n.get(key); if(v==null||v.isNull()) return null; if(!v.isIntegralNumber()||!v.canConvertToLong()) throw new IllegalArgumentException("Invalid source amount"); return v.longValue(); }
    private static long positive(JsonNode n,String key) { Long v=nullableLong(n,key); if(v==null||v<=0) throw new IllegalArgumentException("Invalid source version"); return v; }
    private static String publicId(String id,String prefix) { if(!id.matches(prefix+"[0-9A-HJKMNP-TV-Z]{26}")) throw new IllegalArgumentException("Invalid public source ID"); return id; }
}
