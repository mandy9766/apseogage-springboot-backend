package com.ssafy.apseogage.notification.alert.infrastructure;

import com.ssafy.apseogage.notification.alert.domain.AlertDtos.*;
import com.ssafy.apseogage.notification.alert.domain.AlertTypes;
import com.ssafy.apseogage.notification.common.error.BusinessException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

/** All SQL is restricted to Notification's schema. Caller owns transaction boundaries. */
@Repository
public class AlertRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    public AlertRepository(JdbcTemplate jdbc,ObjectMapper json) {
        this.jdbc=jdbc;
        this.json=json.rebuild().changeDefaultPropertyInclusion(v->com.fasterxml.jackson.annotation.JsonInclude.Value.construct(com.fasterxml.jackson.annotation.JsonInclude.Include.ALWAYS,com.fasterxml.jackson.annotation.JsonInclude.Include.ALWAYS)).build();
    }
    public record Consent(long userId,boolean auto,boolean inApp,Instant updatedAt,Map<String,Boolean> typeSettings) {}
    public record Row(long id,String publicId,String type,String severity,String title,String body,
        String dedup,boolean read,Instant createdAt,DetailSnapshot snapshot) {
        private Amount amount(Metrics metrics) { return metrics==null||metrics.minimumMonthEndBalance()==null?null:new Amount("최저 월말 잔액",metrics.minimumMonthEndBalance()); }
        public Alert alert() { return new Alert(publicId,type,severity,title,body,snapshot.scopeKey()==null?amount(snapshot.previousValue()):snapshot.anomalyPreviousValue(),snapshot.scopeKey()==null?amount(snapshot.currentValue()):snapshot.anomalyCurrentValue(),snapshot.changeRate(),snapshot.causeEventIds(),snapshot.relatedRef(),dedup,read,createdAt); }
        public Detail detail() { return new Detail(publicId,type,severity,title,body,snapshot.scopeKey()==null?amount(snapshot.previousValue()):snapshot.anomalyPreviousValue(),snapshot.scopeKey()==null?amount(snapshot.currentValue()):snapshot.anomalyCurrentValue(),snapshot.changeRate(),snapshot.causeEventIds(),snapshot.relatedRef(),dedup,read,createdAt,snapshot.detector(),snapshot.evidence(),snapshot.twinVersion(),snapshot.changes(),snapshot.appliedRule()); }
    }
    public Policy policy() {
        return jdbc.queryForObject("SELECT version,thresholds::text FROM notification.notification_policy WHERE policy_id=1",
            (rs,n)->new Policy(rs.getString(1),json.readValue(rs.getString(2),Thresholds.class)));
    }
    public void updatePolicy(String version,Thresholds thresholds,String operator,String reason,Instant now) {
        jdbc.queryForObject("SELECT set_config('notification.operator_id',?,true)",String.class,operator);
        jdbc.queryForObject("SELECT set_config('notification.operator_reason',?,true)",String.class,reason);
        jdbc.update("UPDATE notification.notification_policy SET version=?,thresholds=?::jsonb,updated_at=? WHERE policy_id=1",version,json.writeValueAsString(thresholds),Timestamp.from(now));
    }
    public Consent consent(long user,long business) {
        var rows=jdbc.query("SELECT * FROM notification.notification_preference WHERE user_id=? AND business_id=?",this::consentRow,user,business);
        return rows.isEmpty()?new Consent(user,false,false,null,AlertTypes.effective(Map.of())):rows.getFirst();
    }
    private Consent consentRow(ResultSet rs,int row) throws SQLException {
        Map<String,Boolean> overrides=json.readValue(rs.getString("type_settings"),new tools.jackson.core.type.TypeReference<Map<String,Boolean>>() {});
        return new Consent(rs.getLong("user_id"),rs.getBoolean("auto_reevaluation_enabled"),rs.getBoolean("in_app_notification_enabled"),rs.getTimestamp("updated_at").toInstant(),AlertTypes.effective(overrides));
    }
    public record LockedConsent(Consent consent,boolean created) {}
    public LockedConsent lockOrCreateConsent(long user,long business,Instant now) {
        boolean created=jdbc.update("""
            INSERT INTO notification.notification_preference(user_id,business_id,auto_reevaluation_enabled,in_app_notification_enabled,push_notification_enabled,created_at,updated_at)
            VALUES(?,?,false,false,false,?,?) ON CONFLICT(user_id,business_id) DO NOTHING
            """,user,business,Timestamp.from(now),Timestamp.from(now))==1;
        return new LockedConsent(jdbc.queryForObject("SELECT * FROM notification.notification_preference WHERE user_id=? AND business_id=? FOR UPDATE",this::consentRow,user,business),created);
    }
    public void updateConsent(long user,long business,boolean auto,boolean inApp,Map<String,Boolean> types,Instant now) {
        jdbc.update("UPDATE notification.notification_preference SET auto_reevaluation_enabled=?,in_app_notification_enabled=?,push_notification_enabled=false,type_settings=?::jsonb,updated_at=? WHERE user_id=? AND business_id=?",
            auto,inApp,json.writeValueAsString(types),Timestamp.from(now),user,business);
    }
    /** Includes false rows: FOR UPDATE rechecks consent after a concurrent withdrawal commits. */
    public List<Consent> lockConsents(long business) {
        return jdbc.query("SELECT * FROM notification.notification_preference WHERE business_id=? ORDER BY user_id FOR UPDATE",this::consentRow,business);
    }
    public void audit(String action,long business,Long user,Long alert,Object snapshot,Instant now) {
        jdbc.update("INSERT INTO notification.notification_history(action,business_id,user_id,alert_id,snapshot,created_at) VALUES(?,?,?,?,?::jsonb,?)",
            action,business,user,alert,json.writeValueAsString(snapshot),Timestamp.from(now));
    }
    public boolean claimSource(long business,String dedup,UUID eventId,Object payload,Instant now) {
        return jdbc.update("INSERT INTO notification.alert_source_event(business_id,dedup_key,event_id,payload,processed_at) VALUES(?,?,?,?::jsonb,?) ON CONFLICT DO NOTHING",
            business,dedup,eventId,json.writeValueAsString(payload),Timestamp.from(now))==1;
    }
    public Instant lastPosted(long user,long business,String type,String scenario) {
        return jdbc.queryForObject("""
            SELECT max(r.posted_at) FROM notification.alert_recipient r JOIN notification.alert a USING(alert_id)
            WHERE r.user_id=? AND a.business_id=? AND a.alert_type=? AND a.scenario_public_id=?
            """,(rs,n)->rs.getTimestamp(1)==null?null:rs.getTimestamp(1).toInstant(),user,business,type,scenario);
    }
    public long createAlert(long business,String scenario,String publicId,String severity,String dedup,UUID eventId,DetailSnapshot detail,Instant now) {
        return jdbc.queryForObject("""
            INSERT INTO notification.alert(business_id,alert_type,severity,title,message,source_event_id,is_read,created_at,
              previous_value,current_value,dedup_key,target_type,target_id,public_id,detail_snapshot,scenario_public_id)
            VALUES(?,'SCENARIO_RISK_CHANGED',?,'활성 계획의 위험도가 높아졌어요','재평가 결과의 변화와 적용 기준을 확인해 주세요.',?,false,?,?::jsonb,?::jsonb,?,'SIMULATION_RESULT',?,?,?::jsonb,?) RETURNING alert_id
            """,Long.class,business,severity,eventId.toString(),Timestamp.from(now),json.writeValueAsString(detail.previousValue()),json.writeValueAsString(detail.currentValue()),dedup,detail.relatedRef().id(),publicId,json.writeValueAsString(detail),scenario);
    }
    /** JSON row projection works both before and after the optional type-settings migration. */
    public boolean typeEnabled(long user,long business,String type) {
        String settings=jdbc.queryForObject("SELECT (to_jsonb(p)->'type_settings')::text FROM notification.notification_preference p WHERE user_id=? AND business_id=?",String.class,user,business);
        if(settings==null) return true;
        var map=json.readTree(settings);
        if(!map.isObject()) return false;
        var value=map.get(type);
        return value==null || (value.isBoolean() && value.booleanValue());
    }
    public Instant lastAnomalyPosted(long user,long business,long store,String type,String scope) {
        return jdbc.queryForObject("""
            SELECT max(r.posted_at) FROM notification.alert_recipient r JOIN notification.alert a USING(alert_id)
            WHERE r.user_id=? AND a.business_id=? AND a.store_id=? AND a.alert_type=? AND a.detail_snapshot->>'scopeKey'=?
            """,(rs,n)->rs.getTimestamp(1)==null?null:rs.getTimestamp(1).toInstant(),user,business,store,type,scope);
    }
    public long createAnomaly(long business,long store,String type,String title,String body,String dedup,UUID eventId,DetailSnapshot detail,Instant now) {
        return jdbc.queryForObject("""
            INSERT INTO notification.alert(business_id,store_id,alert_type,severity,title,message,source_event_id,is_read,created_at,
              previous_value,current_value,dedup_key,public_id,detail_snapshot)
            VALUES(?,?,?,'WARNING',?,?,?,false,?,?::jsonb,?::jsonb,?,?,?::jsonb) RETURNING alert_id
            """,Long.class,business,store,type,title,body,eventId.toString(),Timestamp.from(now),json.writeValueAsString(detail.anomalyPreviousValue()),
            json.writeValueAsString(detail.anomalyCurrentValue()),dedup,com.ssafy.apseogage.notification.common.api.PublicId.generate(com.ssafy.apseogage.notification.common.api.PublicId.Prefix.ALERT).value(),json.writeValueAsString(detail));
    }
    public void receipt(long alert,long user,Instant now) {
        jdbc.update("INSERT INTO notification.alert_recipient(alert_id,user_id,posted_at) VALUES(?,?,?)",alert,user,Timestamp.from(now));
    }
    public long unread(long user,long business) {
        return jdbc.queryForObject("SELECT count(*) FROM notification.alert_recipient r JOIN notification.alert a USING(alert_id) WHERE r.user_id=? AND a.business_id=? AND NOT r.is_read",Long.class,user,business);
    }
    private static final String SCOPED=" FROM notification.alert a JOIN notification.alert_recipient r USING(alert_id) WHERE r.user_id=? AND a.business_id=?";
    public record Filter(List<String> severities,List<String> types,Boolean read,int page,int size,boolean ascending) {}
    private String filters(Filter f,List<Object> args) {
        var sql=new StringBuilder();
        if(!f.severities().isEmpty()) { sql.append(" AND a.severity IN (").append(String.join(",",Collections.nCopies(f.severities().size(),"?"))).append(")"); args.addAll(f.severities()); }
        if(!f.types().isEmpty()) { sql.append(" AND a.alert_type IN (").append(String.join(",",Collections.nCopies(f.types().size(),"?"))).append(")"); args.addAll(f.types()); }
        if(f.read()!=null) { sql.append(" AND r.is_read=?"); args.add(f.read()); }
        return sql.toString();
    }
    public AlertList list(long user,long business,Filter f) {
        var args=new ArrayList<Object>(List.of(user,business));
        String where=SCOPED+filters(f,args);
        long total=jdbc.queryForObject("SELECT count(*)"+where,Long.class,args.toArray());
        String direction=f.ascending()?" ASC":" DESC";
        args.add(f.size()); args.add((long)f.page()*f.size());
        var rows=jdbc.query("SELECT a.*,r.is_read AS recipient_read"+where+" ORDER BY a.created_at"+direction+",a.alert_id"+direction+" LIMIT ? OFFSET ?",this::row,args.toArray());
        return new AlertList(rows.stream().map(Row::alert).toList(),new Page(f.page(),f.size(),total,(total+f.size()-1)/f.size()),unread(user,business));
    }
    public Row find(long user,long business,String publicId) {
        var rows=jdbc.query("SELECT a.*,r.is_read AS recipient_read"+SCOPED+" AND a.public_id=?",this::row,user,business,publicId);
        if(rows.isEmpty()) throw BusinessException.notFound();
        return rows.getFirst();
    }
    private Row row(ResultSet rs,int n) throws SQLException {
        return new Row(rs.getLong("alert_id"),rs.getString("public_id"),rs.getString("alert_type"),rs.getString("severity"),rs.getString("title"),rs.getString("message"),rs.getString("dedup_key"),rs.getBoolean("recipient_read"),rs.getTimestamp("created_at").toInstant(),json.readValue(rs.getString("detail_snapshot"),DetailSnapshot.class));
    }
    public boolean read(long user,long business,long alert,Instant now) {
        return jdbc.update("UPDATE notification.alert_recipient r SET is_read=true,read_at=? FROM notification.alert a WHERE r.alert_id=a.alert_id AND a.business_id=? AND r.user_id=? AND a.alert_id=? AND NOT r.is_read",Timestamp.from(now),business,user,alert)==1;
    }
    public List<Long> readAll(long user,long business,Instant cutoff,Instant now) {
        // PG stores microseconds. Ceil only the exclusive bound so a +1ns cutoff includes
        // a receipt exactly at the preceding microsecond, without rounding the stored time.
        int remainder=cutoff.getNano()%1000;
        Instant databaseCutoff=remainder==0?cutoff:cutoff.plusNanos(1000-remainder);
        return jdbc.query("UPDATE notification.alert_recipient r SET is_read=true,read_at=? FROM notification.alert a WHERE r.alert_id=a.alert_id AND a.business_id=? AND r.user_id=? AND a.created_at<? AND NOT r.is_read RETURNING r.alert_id",
            (rs,n)->rs.getLong(1),Timestamp.from(now),business,user,Timestamp.from(databaseCutoff));
    }
}
