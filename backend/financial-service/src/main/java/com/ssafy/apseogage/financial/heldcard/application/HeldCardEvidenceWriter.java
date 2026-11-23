package com.ssafy.apseogage.financial.heldcard.application;

import com.ssafy.apseogage.financial.heldcard.domain.HeldCardHash;
import com.ssafy.apseogage.financial.heldcard.domain.HeldCardSourceIdentity;
import com.ssafy.apseogage.financial.heldcard.presentation.HeldCardResponses;
import com.ssafy.apseogage.financial.integration.domain.HeldCardPort;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/** DB-only atomic writes, fenced against lease loss, disconnection and identity replacement. */
@Component
public class HeldCardEvidenceWriter {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final ObjectMapper mapper;
    private final Clock clock;
    public HeldCardEvidenceWriter(JdbcTemplate jdbc,TransactionTemplate tx,ObjectMapper mapper,Clock clock) {
        this.jdbc=jdbc;this.tx=tx;this.mapper=mapper;this.clock=clock;
    }
    public record Fence(long job,long business,long source,Long store,String worker,int attempt,
        Instant connectedAt,String bindingPublicId,Instant bindingCreatedAt,String cardToken,
        String provider,boolean mock,String seedVersion,String manifestHash) {
        public Fence(long job,long business,long source,Long store,String worker,int attempt,
                Instant connectedAt,String bindingPublicId,Instant bindingCreatedAt,String cardToken) {
            this(job,business,source,store,worker,attempt,connectedAt,bindingPublicId,bindingCreatedAt,cardToken,
                    "SSAFY_FINANCE",false,null,null);
        }
        public HeldCardSourceIdentity identity() {
            return new HeldCardSourceIdentity(provider,mock,seedVersion,manifestHash,bindingPublicId,bindingCreatedAt);
        }
    }
    public static final class StaleCollection extends RuntimeException {
        public StaleCollection() { super("Held-card collection authority is no longer active"); }
    }
    public Fence capture(long job,String worker) { return read(job,worker,false); }
    private Fence read(long job,String worker,boolean lock) {
        if(lock) jdbc.query("select business_id from financial.provider_business_identity where business_id=(select business_id from financial.sync_job where sync_job_id=?) for share",rs->{},job);
        var rows=jdbc.query("""
            select j.sync_job_id,j.business_id,j.data_source_id,j.store_id,j.worker_id,j.attempt_no,
                   d.connected_at,l.binding_public_id,l.binding_created_at,l.card_token,
                   d.provider,d.is_mock,d.seed_version,l.manifest_hash
            from financial.sync_job j join financial.data_source d using(data_source_id)
            join financial.held_card_link l using(data_source_id)
            left join financial.provider_business_identity b on b.business_id=d.business_id
            where j.sync_job_id=? and j.worker_id=? and j.status='RUNNING' and j.lease_expires_at>?
              and d.connection_status<>'DISCONNECTED' and d.source_type='HELD_CARD'
              and j.business_id=d.business_id and l.business_id=d.business_id
              and j.store_id is not distinct from d.store_id and d.provider=l.provider
              and ((not d.is_mock and d.provider='SSAFY_FINANCE' and l.provenance='EDUCATIONAL_PROVIDER'
                and d.seed_version is null and l.dataset_version is null and l.manifest_hash is null
                and b.business_public_id=l.binding_public_id and b.created_at=l.binding_created_at
                and d.credential_ref='ssafy-business:'||b.business_public_id)
              or (d.is_mock and d.provider='MOCK' and l.provenance='TEST_FIXTURE'
                and d.seed_version=l.dataset_version and l.manifest_hash ~ '^[0-9a-f]{64}$'
                and l.binding_public_id is null and l.binding_created_at is null and d.credential_ref is null))
            """+(lock?" for update of d,j,l":""),
            (rs,n)->new Fence(rs.getLong(1),rs.getLong(2),rs.getLong(3),rs.getObject(4,Long.class),rs.getString(5),rs.getInt(6),rs.getTimestamp(7).toInstant(),rs.getString(8),rs.getTimestamp(9)==null?null:rs.getTimestamp(9).toInstant(),rs.getString(10),rs.getString(11),rs.getBoolean(12),rs.getString(13),rs.getString(14)),job,worker,Timestamp.from(clock.instant()));
        if(rows.isEmpty()) throw new StaleCollection();
        return rows.getFirst();
    }
    private void guard(Fence fence) { if(!fence.equals(read(fence.job(),fence.worker(),true))) throw new StaleCollection(); }
    public void heartbeat(Fence f,Duration duration) {
        tx.executeWithoutResult(status->{guard(f);jdbc.update("update financial.sync_job set lease_expires_at=?,updated_at=? where sync_job_id=?",Timestamp.from(clock.instant().plus(duration)),Timestamp.from(clock.instant()),f.job());});
    }
    public record Written(long changed,long duplicate) {}
    public Written transactions(Fence f,List<HeldCardPort.Transaction> records) {
        return tx.execute(status->{
            guard(f); long changed=0;
            for(var r:records) {
                if(r.amount()<0 || r.providerTransactionId()==null || r.providerTransactionId().isBlank() || r.providerTransactionId().length()>200 || r.date()==null || r.time()==null) throw new IllegalArgumentException("Invalid held-card transaction projection");
                // Include all allowlisted port fields in the revision, including merchant/category IDs.
                String json=mapper.writeValueAsString(r),hash=HeldCardHash.sha256(json);
                long record=sourceRecord(f,"held-card:transaction:"+r.providerTransactionId(),"HELD_CARD_TRANSACTION",r.date().atTime(r.time()).atZone(ZoneId.of("Asia/Seoul")).toInstant());
                int updated=jdbc.update("""
                    insert into financial.held_card_transaction(data_source_id,provider_transaction_id,transaction_date,transaction_time,amount,projection,projection_hash,source_record_id)
                    values(?,?,?,?,?,cast(? as jsonb),?,?) on conflict(data_source_id,provider_transaction_id) do update
                    set transaction_date=excluded.transaction_date,transaction_time=excluded.transaction_time,amount=excluded.amount,projection=excluded.projection,projection_hash=excluded.projection_hash
                    where financial.held_card_transaction.projection_hash<>excluded.projection_hash
                    """,f.source(),r.providerTransactionId(),r.date(),r.time(),r.amount(),json,hash,record);
                if(updated>0) { revision(f,record,json,hash);changed++; }
            }
            return new Written(changed,records.size()-changed);
        });
    }
    public Written bills(Fence f,List<HeldCardPort.WeeklyBill> records) {
        return tx.execute(status->{
            guard(f);long changed=0;
            for(var r:records) {
                if(r.totalAmount()<0 || r.month()==null || r.week()<1 || r.week()>6 || !f.cardToken().equals(r.cardId())) throw new IllegalArgumentException("Invalid held-card bill projection");
                var projection=new HeldCardResponses.Bill(r.month().toString(),r.week(),r.billingDate(),r.totalAmount(),r.status(),r.paymentDate(),r.paymentTime());
                String json=mapper.writeValueAsString(projection),hash=HeldCardHash.sha256(json);
                long record=sourceRecord(f,"held-card:bill:"+r.month()+":"+r.week(),"HELD_CARD_BILL",r.billingDate()==null?null:r.billingDate().atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant());
                int updated=jdbc.update("""
                    insert into financial.held_card_bill(data_source_id,billing_month,billing_week,total_amount,projection,projection_hash,source_record_id)
                    values(?,?,?,?,cast(? as jsonb),?,?) on conflict(data_source_id,billing_month,billing_week) do update
                    set total_amount=excluded.total_amount,projection=excluded.projection,projection_hash=excluded.projection_hash
                    where financial.held_card_bill.projection_hash<>excluded.projection_hash
                    """,f.source(),r.month().toString(),r.week(),r.totalAmount(),json,hash,record);
                if(updated>0) { revision(f,record,json,hash);changed++; }
            }
            return new Written(changed,records.size()-changed);
        });
    }
    private long sourceRecord(Fence f,String external,String type,Instant occurred) {
        var now=Timestamp.from(clock.instant());
        jdbc.update("insert into financial.source_record(data_source_id,business_id,store_id,external_record_id,record_type,occurred_at,received_at,record_status,created_at,updated_at) values(?,?,?,?,?,?,?,'RECEIVED',?,?) on conflict(data_source_id,external_record_id) where external_record_id is not null do nothing",
            f.source(),f.business(),f.store(),external,type,occurred==null?null:Timestamp.from(occurred),now,now,now);
        return jdbc.queryForObject("select source_record_id from financial.source_record where data_source_id=? and external_record_id=?",Long.class,f.source(),external);
    }
    private void revision(Fence f,long record,String json,String hash) {
        jdbc.update("insert into financial.held_card_evidence_revision(data_source_id,source_record_id,sync_job_id,projection,projection_hash,observed_at) values(?,?,?,cast(? as jsonb),?,?)",f.source(),record,f.job(),json,hash,Timestamp.from(clock.instant()));
    }
    public void requestedRange(Fence f,LocalDate from,LocalDate to) {
        tx.executeWithoutResult(status->{guard(f);jdbc.update("update financial.held_card_link set requested_from=coalesce(requested_from,?),requested_to=? where data_source_id=?",from,to,f.source());});
    }
    public void progress(Fence f,String json,long received) {
        tx.executeWithoutResult(status->{guard(f);jdbc.update("update financial.sync_job set stage_progress=cast(? as jsonb),current_stage='HELD_CARD_FETCH',processed_count=?,updated_at=? where sync_job_id=?",json,received,Timestamp.from(clock.instant()),f.job());});
    }
    public void finish(Fence f,String json,long received,long changed,long duplicate,long failures,boolean anySuccess) {
        tx.executeWithoutResult(status->{
            guard(f);var now=Timestamp.from(clock.instant());
            jdbc.update("update financial.sync_job set status=?,current_stage='COMPLETED',stage_progress=cast(? as jsonb),processed_count=?,created_count=?,duplicate_count=?,failed_count=?,completed_at=?,updated_at=?,lease_expires_at=null,error_code=?,error_message=? where sync_job_id=?",
                anySuccess?"SUCCEEDED":"FAILED",json,received,changed,duplicate,failures,now,now,anySuccess?null:"EXTERNAL_PROVIDER_UNAVAILABLE",anySuccess?null:"카드 자료 수집에 실패했습니다.",f.job());
            // Never fill collection_start/end: successful calls do not prove observed coverage.
            jdbc.update("update financial.data_source set connection_status=?,last_success_at=case when ? then ? else last_success_at end,last_error_code=?,last_error_message=?,updated_at=? where data_source_id=?",
                !anySuccess?"FAILED":failures>0?"PARTIAL":"CONNECTED",anySuccess,now,failures>0?"EXTERNAL_PROVIDER_UNAVAILABLE":null,failures>0?"일부 카드 자료를 조회하지 못했습니다.":null,now,f.source());
        });
    }
}
