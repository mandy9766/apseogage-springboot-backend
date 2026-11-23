package com.ssafy.apseogage.financial.twin.infrastructure;

import com.ssafy.apseogage.financial.twin.domain.*;
import java.time.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.*;

@Repository
public class TwinAssumptionRepository {
    private final JdbcClient jdbc;
    private final ObjectMapper json;
    public TwinAssumptionRepository(JdbcClient jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
    public record Approval(ApprovedBaselineAssumptions assumptions,String assumptionVersion,long actorId,Instant confirmedAt) {}
    public record Replay(long actorId,String hash,String response) {}
    public Optional<Approval> latest(long twinId) {
        return jdbc.sql("""
                SELECT a.* FROM financial.twin_approved_assumption a
                JOIN financial.financial_twin_version v USING(twin_version_id)
                WHERE v.financial_twin_id=:id ORDER BY v.version_no DESC LIMIT 1
                """).param("id",twinId).query((rs,n)->new Approval(json.readValue(rs.getString("assumptions"),ApprovedBaselineAssumptions.class),
                        rs.getString("assumption_version"),rs.getLong("approved_by_user_id"),rs.getObject("confirmed_at",OffsetDateTime.class).toInstant())).optional();
    }
    public void insert(long version,Approval a) {
        jdbc.sql("""
                INSERT INTO financial.twin_approved_assumption(twin_version_id,assumptions,assumption_version,approved_by_user_id,confirmed_at)
                VALUES(:id,CAST(:input AS JSONB),:hash,:actor,:at)
                """).param("id",version).param("input",json.writeValueAsString(a.assumptions())).param("hash",a.assumptionVersion())
                .param("actor",a.actorId()).param("at",a.confirmedAt().atOffset(ZoneOffset.UTC)).update();
    }
    public Optional<Replay> replay(long twin,UUID key) {
        return jdbc.sql("SELECT actor_id,request_hash,response_snapshot::text FROM financial.twin_assumption_request WHERE financial_twin_id=:id AND idempotency_key=:key")
                .param("id",twin).param("key",key).query((rs,n)->new Replay(rs.getLong(1),rs.getString(2),rs.getString(3))).optional();
    }
    public void remember(long twin,UUID key,long actor,String hash,long version,Object response) {
        jdbc.sql("""
                INSERT INTO financial.twin_assumption_request(financial_twin_id,idempotency_key,actor_id,request_hash,twin_version_id,response_snapshot)
                VALUES(:id,:key,:actor,:hash,:version,CAST(:response AS JSONB))
                """).param("id",twin).param("key",key).param("actor",actor).param("hash",hash).param("version",version)
                .param("response",json.writeValueAsString(response)).update();
    }
    public <T>T response(Replay replay,Class<T> type){return json.readValue(replay.response(),type);}
    /** JSON canonicalization: object order and decimal scale are irrelevant, set lists sort by stable ID/date. */
    public String hash(ApprovedBaselineAssumptions assumptions){return digest(canonical(json.valueToTree(assumptions)));}
    private String canonical(JsonNode node) {
        if(node.isObject()) {
            var keys=new TreeSet<String>();node.properties().forEach(e->keys.add(e.getKey()));
            var values=new ArrayList<String>();for(String key:keys)values.add(json.writeValueAsString(key)+":"+canonical(node.get(key)));
            return "{"+String.join(",",values)+"}";
        }
        if(node.isArray()) {var values=new ArrayList<String>();node.forEach(n->values.add(canonical(n)));Collections.sort(values);return "["+String.join(",",values)+"]";}
        if(node.isNumber())return node.decimalValue().stripTrailingZeros().toPlainString();
        return node.toString();
    }
    public static String digest(String value) {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
}
