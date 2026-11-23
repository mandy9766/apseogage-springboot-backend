package com.ssafy.apseogage.notification.alert.presentation;

import com.ssafy.apseogage.notification.alert.application.AlertOperations;
import com.ssafy.apseogage.notification.alert.domain.AlertDtos.*;
import com.ssafy.apseogage.notification.alert.domain.AlertTypes;
import com.ssafy.apseogage.notification.alert.infrastructure.AlertRepository.Filter;
import jakarta.servlet.http.HttpServletRequest;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/internal")
public class InternalAlertController {
    private final AlertOperations service;
    private static final Set<String> TYPES=AlertTypes.CODES;
    public InternalAlertController(AlertOperations service) { this.service=service; }
    private long user(HttpServletRequest r) { return (Long)r.getAttribute(InternalAlertContextFilter.USER); }
    private long business(HttpServletRequest r) { return (Long)r.getAttribute(InternalAlertContextFilter.BUSINESS); }
    @GetMapping("/alerts")
    public AlertList list(HttpServletRequest r) {
        query(r,Set.of("severity","type","read","page","size","sort"));
        String read=r.getParameter("read");
        if(read!=null && !Set.of("true","false").contains(read)) throw invalid();
        String sort=Optional.ofNullable(r.getParameter("sort")).orElse("createdAt,desc");
        if(!Set.of("createdAt,asc","createdAt,desc").contains(sort)) throw invalid();
        return service.list(user(r),business(r),new Filter(enums(r.getParameter("severity"),Set.of("INFO","WARNING","CRITICAL")),enums(r.getParameter("type"),TYPES),read==null?null:Boolean.valueOf(read),integer(r,"page",0,0,Integer.MAX_VALUE),integer(r,"size",20,1,100),sort.endsWith("asc")));
    }
    @GetMapping("/alerts/{alertId}")
    public Detail detail(@PathVariable String alertId,HttpServletRequest r) { query(r,Set.of()); id(alertId); return service.detail(user(r),business(r),alertId); }
    @PatchMapping("/alerts/{alertId}")
    public ReadResult read(@PathVariable String alertId,@RequestBody JsonNode body,HttpServletRequest r) {
        query(r,Set.of()); id(alertId); body(body,Set.of("read")); if(!bool(body,"read")) throw invalid(); return service.read(user(r),business(r),alertId);
    }
    @PostMapping("/alerts/read-all")
    public ReadAllResult readAll(@RequestBody(required=false) JsonNode body,HttpServletRequest r) {
        query(r,Set.of());
        if(body==null) return service.readAll(user(r),business(r),null);
        body(body,Set.of("before"));
        if(!body.has("before")) return service.readAll(user(r),business(r),null);
        if(!body.get("before").isString()) throw invalid();
        try { return service.readAll(user(r),business(r),OffsetDateTime.parse(body.get("before").asText()).toInstant()); }
        catch(java.time.format.DateTimeParseException e) { throw invalid(); }
    }
    @GetMapping("/notification-preferences")
    public Preferences preferences(HttpServletRequest r) { query(r,Set.of()); return service.preferences(user(r),business(r)); }
    @PutMapping("/notification-preferences")
    public Preferences preferences(@RequestBody JsonNode body,HttpServletRequest r) {
        query(r,Set.of()); body(body,Set.of("autoReevaluationEnabled","inAppAlertEnabled","pushEnabled","typeSettings"));
        boolean auto=bool(body,"autoReevaluationEnabled"),inApp=bool(body,"inAppAlertEnabled");
        if(body.has("pushEnabled") && bool(body,"pushEnabled")) throw invalid();
        Map<String,Boolean> types=new LinkedHashMap<>();
        if(body.has("typeSettings")) {
            JsonNode settings=body.get("typeSettings"); body(settings,TYPES);
            for(String key:settings.propertyNames()) types.put(key,bool(settings,key));
        }
        return service.updatePreferences(user(r),business(r),auto,inApp,types);
    }
    private static void id(String id) { if(!id.matches("alt_[0-9A-HJKMNP-TV-Z]{26}")) throw invalid(); }
    private static void query(HttpServletRequest r,Set<String> allowed) { r.getParameterMap().forEach((k,v)->{ if(!allowed.contains(k)||v.length!=1) throw invalid(); }); }
    private static void body(JsonNode n,Set<String> allowed) { if(n==null||!n.isObject()) throw invalid(); for(String key:n.propertyNames()) if(!allowed.contains(key)) throw invalid(); }
    private static boolean bool(JsonNode n,String k) { JsonNode v=n.get(k); if(v==null||!v.isBoolean()) throw invalid(); return v.booleanValue(); }
    private static int integer(HttpServletRequest r,String key,int fallback,int min,int max) { String raw=r.getParameter(key); if(raw==null) return fallback; if(!raw.matches("[0-9]+")) throw invalid(); int n=Integer.parseInt(raw); if(n<min||n>max) throw invalid(); return n; }
    private static List<String> enums(String raw,Set<String> allowed) { if(raw==null) return List.of(); var values=new LinkedHashSet<>(Arrays.asList(raw.split(",",-1))); if(!allowed.containsAll(values)) throw invalid(); return List.copyOf(values); }
    private static IllegalArgumentException invalid() { return new IllegalArgumentException("Invalid notification request"); }
}
