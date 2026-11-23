package com.ssafy.apseogage.simulation.scenario.infrastructure;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.stereotype.Repository;
@Repository
public class SavedReevaluationReceiptRepository {
 private final NamedParameterJdbcTemplate jdbc;
 public SavedReevaluationReceiptRepository(DataSource source){jdbc=new NamedParameterJdbcTemplate(source);}
 public record Receipt(long userId,long storeId,String scenarioId,long scenarioVersion,long twinVersion,String trigger,boolean compareWithSaved,String sourceResultId,long minimumReserve) {}
 public void lock(long business){jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended('simulation.scenario.lifecycle:' || CAST(:business AS text),0))",Map.of("business",business),(rs,row)->true);}
 public Receipt find(long business,String key){
  return jdbc.query("SELECT * FROM simulation.saved_reevaluation_receipt WHERE business_id=:business AND idempotency_key=:key",Map.of("business",business,"key",key),
   (rs,row)->new Receipt(rs.getLong("user_id"),rs.getLong("store_id"),rs.getString("scenario_public_id"),rs.getLong("scenario_version"),rs.getLong("twin_version"),rs.getString("trigger_type"),rs.getBoolean("compare_with_saved"),rs.getString("source_result_id"),rs.getLong("minimum_reserve"))).stream().findFirst().orElse(null);
 }
 public void insert(long business,String key,Receipt r){jdbc.update("""
   INSERT INTO simulation.saved_reevaluation_receipt(business_id,idempotency_key,user_id,store_id,scenario_public_id,scenario_version,twin_version,trigger_type,compare_with_saved,source_result_id,minimum_reserve)
   VALUES(:business,:key,:user,:store,:scenario,:version,:twin,:trigger,:compare,:source,:reserve)
   """,new MapSqlParameterSource("business",business).addValue("key",key).addValue("user",r.userId()).addValue("store",r.storeId()).addValue("scenario",r.scenarioId()).addValue("version",r.scenarioVersion()).addValue("twin",r.twinVersion()).addValue("trigger",r.trigger()).addValue("compare",r.compareWithSaved()).addValue("source",r.sourceResultId()).addValue("reserve",r.minimumReserve()));}
}
