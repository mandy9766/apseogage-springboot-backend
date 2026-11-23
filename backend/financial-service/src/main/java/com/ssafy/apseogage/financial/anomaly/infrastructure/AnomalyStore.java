package com.ssafy.apseogage.financial.anomaly.infrastructure;

import com.ssafy.apseogage.financial.twin.domain.TwinScope;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

@Repository
public class AnomalyStore {
    public static final String VERSION="anomaly-1.0";
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    public AnomalyStore(JdbcTemplate jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
    public record Policy(long id,String type,BigDecimal threshold,int samples,boolean enabled) {}
    private static final List<List<String>> DEFAULTS=List.of(
      List.of("SALES_DROP","-0.15","3","RATIO"),List.of("MATERIAL_COST_RATIO_SPIKE","0.03","2","RATIO"),
      List.of("SETTLEMENT_DELAY","1","1","DAYS"),List.of("SETTLEMENT_AMOUNT_MISMATCH","0","1","KRW"),
      List.of("RECURRING_COST_CHANGED","0.05","2","RATIO"),List.of("LARGE_EXPENSE","3","10","RATIO"),
      List.of("FORECAST_DEVIATION","0.30","1","RATIO"));
    public Map<String,Policy> policies(TwinScope scope,Instant now) {
        for(var p:DEFAULTS) jdbc.update("""
            INSERT INTO financial.anomaly_detection_policy(alert_type,detector_version,minimum_samples,warning_threshold,
              threshold_unit,cooldown_hours,is_user_edited,is_enabled,created_at,updated_at,business_id,store_id)
            VALUES(?,'anomaly-1.0',?,?,?,24,false,true,?,?,?,?) ON CONFLICT DO NOTHING
            """,p.get(0),Integer.parseInt(p.get(2)),new BigDecimal(p.get(1)),p.get(3),AnomalyEvidenceReader.at(now),AnomalyEvidenceReader.at(now),scope.businessId(),scope.storeId());
        var rows=jdbc.query("""
          SELECT anomaly_detection_policy_id,alert_type,warning_threshold,minimum_samples,is_enabled
          FROM financial.anomaly_detection_policy WHERE business_id=? AND store_id=? AND detector_version='anomaly-1.0' ORDER BY alert_type
          """,(r,n)->new Policy(r.getLong(1),r.getString(2),r.getBigDecimal(3),r.getInt(4),r.getBoolean(5)),scope.businessId(),scope.storeId());
        var out=new HashMap<String,Policy>();
        for(var p:rows) {
            if(p.threshold()==null||p.samples()<1||p.threshold().abs().compareTo(BigDecimal.valueOf(1000000))>0)throw new IllegalStateException("Invalid anomaly policy");
            out.put(p.type(),p);
        }
        return Map.copyOf(out);
    }
    public boolean save(TwinScope scope,long version,Policy policy,Map<String,Object> payload,Object evidence,Instant now) {
        return jdbc.update("""
          INSERT INTO financial.anomaly_detection(alert_type,severity,detector_version,handling_status,evidence,detected_at,created_at,
           business_id,anomaly_detection_policy_id,twin_version_id,store_id,public_id,scope_key,payload_snapshot,threshold_applied,sample_count,baseline_window)
          VALUES(?,'WARNING','anomaly-1.0','DETECTED',?::jsonb,?,?,?,?,?,?,?,?,?::jsonb,?,?,?) ON CONFLICT DO NOTHING
          """,policy.type(),json.writeValueAsString(evidence),AnomalyEvidenceReader.at(now),AnomalyEvidenceReader.at(now),scope.businessId(),policy.id(),version,scope.storeId(),
          payload.get("anomalyId"),payload.get("scopeKey"),json.writeValueAsString(payload),policy.threshold(),((Map<?,?>)payload.get("detector")).get("sampleCount"),
          ((Map<?,?>)payload.get("detector")).get("baselineWindow"))==1;
    }
}
