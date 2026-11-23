package com.ssafy.apseogage.simulation.baseline.infrastructure;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Atomic SQL claims and owner/attempt/lease fences; engine and HTTP never hold a DB transaction. */
@Repository
public class BaselineCalculationRepository {
    private final JdbcTemplate jdbc;
    public BaselineCalculationRepository(JdbcTemplate jdbc) {this.jdbc=jdbc;}
    public record Row(long businessId,long storeId,long twinVersion,long userId,String requestId,String status,
            boolean retryable,int attempt,UUID ownerId,String inputJson,String inputHash,String resultJson,String errorCode) {}

    public Row accept(long business,long store,long version,long actor,String request) {
        jdbc.update("""
                insert into simulation.baseline_calculation(business_id,store_id,twin_version,user_id,request_id)
                values (?,?,?,?,?) on conflict (business_id,store_id,twin_version) do nothing
                """,business,store,version,actor,request);
        return find(business,store,version).orElseThrow();
    }

    public Optional<Row> find(long business,long store,long version) {
        return jdbc.query("select * from simulation.baseline_calculation where business_id=? and store_id=? and twin_version=?",
                this::map,business,store,version).stream().findFirst();
    }

    public Optional<Row> claim(UUID owner,Duration lease) {
        return jdbc.query("""
                with candidate as (
                  select business_id,store_id,twin_version from simulation.baseline_calculation
                  where status='PENDING' or (status='RUNNING' and lease_expires_at<=clock_timestamp())
                  order by created_at,business_id,store_id,twin_version for update skip locked limit 1
                )
                update simulation.baseline_calculation b set status='RUNNING',owner_id=?,attempt=b.attempt+1,
                    lease_expires_at=clock_timestamp()+(? * interval '1 millisecond'),updated_at=clock_timestamp()
                from candidate c where b.business_id=c.business_id and b.store_id=c.store_id and b.twin_version=c.twin_version
                returning b.*
                """,this::map,owner,lease.toMillis()).stream().findFirst();
    }

    public boolean freeze(Row row,String json,String hash) {
        return jdbc.update("""
                update simulation.baseline_calculation set input_json=cast(? as jsonb),input_hash=?,updated_at=clock_timestamp()
                where business_id=? and store_id=? and twin_version=? and status='RUNNING' and owner_id=? and attempt=?
                  and lease_expires_at>clock_timestamp() and (input_hash is null or input_hash=?)
                """,json,hash,row.businessId(),row.storeId(),row.twinVersion(),row.ownerId(),row.attempt(),hash)==1;
    }

    public boolean succeed(Row row,String json) {
        return jdbc.update("""
                update simulation.baseline_calculation set status='SUCCEEDED',result_json=cast(? as jsonb),retryable=false,
                  error_code=null,owner_id=null,lease_expires_at=null,updated_at=clock_timestamp()
                where business_id=? and store_id=? and twin_version=? and status='RUNNING' and owner_id=? and attempt=?
                  and lease_expires_at>clock_timestamp()
                """,json,row.businessId(),row.storeId(),row.twinVersion(),row.ownerId(),row.attempt())==1;
    }

    public boolean fail(Row row,String error,boolean retryable) {
        return jdbc.update("""
                update simulation.baseline_calculation set status='FAILED',retryable=?,error_code=?,result_json=null,
                  owner_id=null,lease_expires_at=null,updated_at=clock_timestamp()
                where business_id=? and store_id=? and twin_version=? and status='RUNNING' and owner_id=? and attempt=?
                  and lease_expires_at>clock_timestamp()
                """,retryable,error,row.businessId(),row.storeId(),row.twinVersion(),row.ownerId(),row.attempt())==1;
    }

    /** CAS the row observed before Financial HTTP. A competing retry/worker must keep its ownership. */
    public boolean retry(Row row,String verifiedJson,String hash) {
        return jdbc.update("""
                update simulation.baseline_calculation set status='PENDING',retryable=false,error_code=null,
                  input_json=cast(? as jsonb),input_hash=?,updated_at=clock_timestamp()
                where business_id=? and store_id=? and twin_version=? and status='FAILED' and retryable=true and attempt=?
                  and (input_hash is null or input_hash=?)
                """,verifiedJson,hash,row.businessId(),row.storeId(),row.twinVersion(),row.attempt(),hash)==1;
    }

    private Row map(ResultSet rs,int ignored) throws SQLException {
        return new Row(rs.getLong("business_id"),rs.getLong("store_id"),rs.getLong("twin_version"),rs.getLong("user_id"),
                rs.getString("request_id"),rs.getString("status"),rs.getBoolean("retryable"),rs.getInt("attempt"),
                rs.getObject("owner_id",UUID.class),rs.getString("input_json"),rs.getString("input_hash"),rs.getString("result_json"),rs.getString("error_code"));
    }
}
