package com.ssafy.apseogage.financial.twin.infrastructure;

import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Durable manual requests only. No source scan or automatic Twin creation. */
@Repository
public class TwinBuildRepository {
    private final JdbcClient jdbc;
    public TwinBuildRepository(JdbcClient jdbc) { this.jdbc=jdbc; }
    public record Job(String jobId,long businessId,long storeId,long userId,String requestId,UUID key,String hash,
            String reason,String generationReason,UUID generationKey,LocalDate baseDate,UUID eventId,String retryOfJobId,
            String status,int attempt,UUID ownerToken,boolean retryable,String errorCode,Long resultVersion,
            Instant createdAt,Instant startedAt,Instant completedAt,Instant updatedAt) {}
    private static Instant instant(java.sql.ResultSet rs,String field) throws java.sql.SQLException {
        var value=rs.getObject(field,OffsetDateTime.class); return value==null?null:value.toInstant();
    }
    private static final RowMapper<Job> ROW=(rs,n)->new Job(rs.getString("job_id"),rs.getLong("business_id"),rs.getLong("store_id"),
            rs.getLong("requested_by_user_id"),rs.getString("request_id"),rs.getObject("idempotency_key",UUID.class),rs.getString("request_hash"),
            rs.getString("public_reason"),rs.getString("generation_reason"),rs.getObject("generation_key",UUID.class),
            rs.getObject("requested_base_date",LocalDate.class),rs.getObject("event_id",UUID.class),rs.getString("retry_of_job_id"),
            rs.getString("status"),rs.getInt("attempt"),rs.getObject("owner_token",UUID.class),rs.getBoolean("retryable"),rs.getString("error_code"),
            (Long)rs.getObject("result_version"),instant(rs,"created_at"),instant(rs,"started_at"),instant(rs,"completed_at"),instant(rs,"updated_at"));

    /** Transaction-scoped serialization plus SQL unique constraints protects both replay and active scope. */
    public void lock(long business,long store) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:scope,0))")
                .param("scope","twin-build:"+business+":"+store).query((rs,n)->true).single();
    }
    public Optional<Job> keyed(long business,long store,UUID key) {
        return jdbc.sql("SELECT * FROM financial.twin_build_job WHERE business_id=:b AND store_id=:s AND idempotency_key=:k")
                .param("b",business).param("s",store).param("k",key).query(ROW).optional();
    }
    public Optional<Job> find(long business,String id) {
        return jdbc.sql("SELECT * FROM financial.twin_build_job WHERE business_id=:b AND job_id=:id")
                .param("b",business).param("id",id).query(ROW).optional();
    }
    public Optional<Job> latest(long business,long store) {
        return jdbc.sql("SELECT * FROM financial.twin_build_job WHERE business_id=:b AND store_id=:s ORDER BY created_at DESC,job_id DESC LIMIT 1")
                .param("b",business).param("s",store).query(ROW).optional();
    }
    public boolean active(long business,long store) {
        return jdbc.sql("SELECT EXISTS(SELECT 1 FROM financial.twin_build_job WHERE business_id=:b AND store_id=:s AND status IN ('QUEUED','RUNNING'))")
                .param("b",business).param("s",store).query(Boolean.class).single();
    }
    public boolean unconfirmed(long business,long store) {
        return jdbc.sql("SELECT EXISTS(SELECT 1 FROM financial.recurring_pattern WHERE business_id=:b AND (store_id=:s OR store_id IS NULL) AND pattern_status='DETECTED')")
                .param("b",business).param("s",store).query(Boolean.class).single();
    }
    public void insert(Job j) {
        jdbc.sql("""
                INSERT INTO financial.twin_build_job(job_id,business_id,store_id,requested_by_user_id,request_id,
                idempotency_key,request_hash,public_reason,generation_reason,generation_key,requested_base_date,event_id,
                retry_of_job_id,status,created_at,updated_at)
                VALUES(:id,:b,:s,:u,:request,:key,:hash,:reason,:mapped,:generation,:date,:event,:parent,'QUEUED',:now,:now)
                """).param("id",j.jobId()).param("b",j.businessId()).param("s",j.storeId()).param("u",j.userId())
                .param("request",j.requestId()).param("key",j.key()).param("hash",j.hash()).param("reason",j.reason())
                .param("mapped",j.generationReason()).param("generation",j.generationKey()).param("date",j.baseDate())
                .param("event",j.eventId()).param("parent",j.retryOfJobId()).param("now",at(j.createdAt())).update();
    }
    public Optional<com.ssafy.apseogage.financial.twin.domain.TwinCaptureContext> captureContext(String jobId) {
        return jdbc.sql("SELECT calculation_user_id,calculation_request_id,minimum_reserve_amount FROM financial.twin_build_job WHERE job_id=:id AND minimum_reserve_amount IS NOT NULL")
                .param("id",jobId).query((rs,n)->new com.ssafy.apseogage.financial.twin.domain.TwinCaptureContext(rs.getLong(1),rs.getString(2),rs.getLong(3))).optional();
    }
    /** Written inside the acceptance transaction; immutable after the first acceptance. */
    public void captureContext(String jobId,com.ssafy.apseogage.financial.twin.domain.TwinCaptureContext context) {
        jdbc.sql("""
                UPDATE financial.twin_build_job SET calculation_user_id=:user,calculation_request_id=:request,minimum_reserve_amount=:reserve
                WHERE job_id=:id AND minimum_reserve_amount IS NULL
                """).param("id",jobId).param("user",context.userId()).param("request",context.requestId()).param("reserve",context.minimumReserveAmount()).update();
    }
    @Transactional
    public Optional<Job> claim(Job job,UUID owner,Instant now) {
        return jdbc.sql("""
                UPDATE financial.twin_build_job SET status='RUNNING',owner_token=:owner,lease_expires_at=:lease,
                  attempt=attempt+1,started_at=COALESCE(started_at,:now),updated_at=:now
                WHERE job_id=:id AND business_id=:b AND store_id=:s AND event_id=:event AND attempt<3
                  AND (status='QUEUED' OR (status='RUNNING' AND lease_expires_at<=:now)) RETURNING *
                """).param("owner",owner).param("lease",at(now.plusSeconds(300))).param("now",at(now)).param("id",job.jobId())
                .param("b",job.businessId()).param("s",job.storeId()).param("event",job.eventId()).query(ROW).optional();
    }
    /** A stale attempt cannot revive its expired lease or take ownership from recovery. */
    @Transactional
    public boolean renew(Job job, Instant now) {
        return jdbc.sql("""
                UPDATE financial.twin_build_job SET lease_expires_at=:lease,updated_at=:now
                WHERE job_id=:id AND status='RUNNING' AND owner_token=:owner AND attempt=:attempt AND lease_expires_at>:now
                """).param("lease",at(now.plusSeconds(300))).param("now",at(now)).param("id",job.jobId())
                .param("owner",job.ownerToken()).param("attempt",job.attempt()).update()==1;
    }
    @Transactional
    public boolean complete(Job job,long version,Instant now) {
        return jdbc.sql("""
                UPDATE financial.twin_build_job SET status='SUCCEEDED',result_version=:version,completed_at=:now,updated_at=:now,
                  owner_token=NULL,lease_expires_at=NULL,retryable=false,error_code=NULL
                WHERE job_id=:id AND status='RUNNING' AND owner_token=:owner AND attempt=:attempt AND lease_expires_at>:now
                """).param("version",version).param("now",at(now)).param("id",job.jobId())
                .param("owner",job.ownerToken()).param("attempt",job.attempt()).update()==1;
    }
    @Transactional
    public boolean fail(Job job,boolean retryable,String code,Instant now) {
        return jdbc.sql("""
                UPDATE financial.twin_build_job SET status='FAILED',completed_at=:now,updated_at=:now,retryable=:retry,error_code=:code,
                  owner_token=NULL,lease_expires_at=NULL
                WHERE job_id=:id AND status='RUNNING' AND owner_token=:owner AND attempt=:attempt AND lease_expires_at>:now
                """).param("now",at(now)).param("retry",retryable).param("code",code).param("id",job.jobId())
                .param("owner",job.ownerToken()).param("attempt",job.attempt()).update()==1;
    }
    @Transactional
    public List<Job> recoverable(Instant now) {
        jdbc.sql("""
                UPDATE financial.twin_build_job SET status='FAILED',retryable=true,error_code='TWIN_BUILD_INTERRUPTED',
                  completed_at=:now,updated_at=:now,owner_token=NULL,lease_expires_at=NULL
                WHERE status='RUNNING' AND lease_expires_at<=:now AND attempt>=3
                """).param("now",at(now)).update();
        return jdbc.sql("""
                SELECT * FROM financial.twin_build_job WHERE (status='QUEUED' AND created_at<=:queued)
                  OR (status='RUNNING' AND lease_expires_at<=:now AND attempt<3) ORDER BY created_at LIMIT 20
                """).param("queued",at(now.minusSeconds(30))).param("now",at(now)).query(ROW).list();
    }
    private static OffsetDateTime at(Instant value) {return value.atOffset(ZoneOffset.UTC);}
}
