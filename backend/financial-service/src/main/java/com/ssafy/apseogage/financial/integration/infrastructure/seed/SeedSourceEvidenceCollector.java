package com.ssafy.apseogage.financial.integration.infrastructure.seed;

import com.ssafy.apseogage.financial.sync.infrastructure.SyncJobWriteEntity;
import com.ssafy.apseogage.financial.sync.domain.CollectionOutcome;
import com.ssafy.apseogage.financial.sync.domain.CollectionRange;
import com.ssafy.apseogage.financial.sync.domain.StageProgress;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Captures provider source documents, never results or user consent, with a fenced collection. */
@Component
public class SeedSourceEvidenceCollector {
    private final SeedDatasets datasets;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private DemoSeedRouting demo;
    private final JdbcTemplate jdbc;
    public SeedSourceEvidenceCollector(SeedDatasets datasets,JdbcTemplate jdbc) {
        this.datasets=datasets;this.jdbc=jdbc;
    }

    /** Must share the transaction that won completeSuccess; no GET or independent capture path. */
    @Transactional(propagation=Propagation.MANDATORY)
    public void afterComplete(SyncJobWriteEntity job,Instant completedAt) {
        capture(job,completedAt,false);
    }

    /**
     * A known available period may be fully present although the wider public request is PARTIAL.
     *
     * @return 검증을 통과하면 실제로 확보한 구간(요청 ∩ 시드 기간). 아니면 비어 있다
     */
    @Transactional(propagation=Propagation.MANDATORY)
    public Optional<CollectionRange> afterLimitedHistory(SyncJobWriteEntity job,Instant completedAt,StageProgress progress) {
        if(!verifiedAvailableHistory(job,progress))return Optional.empty();
        capture(job,completedAt,true);
        var fixture=(demo == null ? this.datasets : demo.forBusiness(job.businessId(), this.datasets)).fixture();
        var slice=progress.slices().getFirst();
        return Optional.of(new CollectionRange(
            slice.requestedFrom().isAfter(fixture.periodStart()) ? slice.requestedFrom() : fixture.periodStart(),
            slice.requestedTo().isBefore(fixture.periodEnd()) ? slice.requestedTo() : fixture.periodEnd()));
    }

    private record BankFact(String sourceRef,String account,String bank,String currency,LocalDate date,
                            String direction,Long amount,String version) {}

    private boolean verifiedAvailableHistory(SyncJobWriteEntity job,StageProgress progress) {
        var datasets = demo == null ? this.datasets : demo.forBusiness(job.businessId(), this.datasets);
        var fixture=datasets.fixture();
        if(fixture.businessEvidence()==null || fixture.inputSchemaVersion()<2 || job.storeId()==null
            || job.rangeStartAt()==null || job.rangeEndAt()==null || progress.outcome()!=CollectionOutcome.PARTIAL
            || progress.slices().size()!=1)return false;
        var slice=progress.slices().getFirst();
        if(!slice.succeeded() || slice.complete() || slice.declaredCount()!=slice.receivedCount()
            || slice.requestedFrom().isAfter(fixture.periodStart()) || slice.requestedTo().isBefore(fixture.periodEnd())
            || !(slice.requestedFrom().isBefore(fixture.periodStart()) || slice.requestedTo().isAfter(fixture.periodEnd())))return false;
        var zone=ZoneId.of("Asia/Seoul");
        if(!slice.requestedFrom().equals(job.rangeStartAt().atZone(zone).toLocalDate())
            || !slice.requestedTo().equals(job.rangeEndAt().atZone(zone).toLocalDate().minusDays(1)))return false;
        var accounts=jdbc.queryForList("""
            select external_account_id from financial.financial_account
            where business_id=? and store_id=? and data_source_id=? and verification_status='VERIFIED'
            """,String.class,job.businessId(),job.storeId(),job.dataSourceId());
        if(accounts.size()!=1 || !accounts.getFirst().equals(slice.externalAccountId()))return false;
        var declaredAccount=fixture.cashAccounts().stream().filter(a->a.externalAccountId().equals(accounts.getFirst())).findFirst();
        if(declaredAccount.isEmpty())return false;
        var account=declaredAccount.get();
        var expected=fixture.bankTransactions().stream().filter(t->t.externalAccountId().equals(account.externalAccountId()))
            .map(t->new BankFact(datasets.seedVersion()+":BANK_TRANSACTION:"+t.sourceRecordId(),account.externalAccountId(),
                account.bankCode(),account.currency(),t.occurredDate(),t.direction(),t.amount(),datasets.seedVersion())).toList();
        if(expected.isEmpty() || expected.size()!=slice.receivedCount())return false;
        var actual=jdbc.query("""
            select s.external_record_id,a.external_account_id,a.bank_code,e.event_metadata->>'currency',
              (e.occurred_at at time zone 'Asia/Seoul')::date,e.direction,e.amount,e.event_metadata->>'seedVersion'
            from financial.source_record s join financial.financial_account a on a.financial_account_id=s.financial_account_id
              and a.business_id=s.business_id and a.store_id=s.store_id and a.data_source_id=s.data_source_id
            left join financial.cash_flow_event e on e.source_record_id=s.source_record_id and e.business_id=s.business_id
              and e.store_id=s.store_id and e.event_type='BANK_TRANSACTION' and e.flow_status='OBSERVED'
              and e.event_metadata->>'externalAccountId'=a.external_account_id and e.event_metadata->>'bankCode'=a.bank_code
            where s.business_id=? and s.store_id=? and s.data_source_id=? and s.record_type='BANK_TRANSACTION'
            """,(rs,n)->new BankFact(rs.getString(1),rs.getString(2),rs.getString(3),rs.getString(4),rs.getObject(5,LocalDate.class),
                rs.getString(6),(Long)rs.getObject(7),rs.getString(8)),job.businessId(),job.storeId(),job.dataSourceId());
        // Missing, extra, duplicate or modified normalized rows are not a verified available-history collection.
        return actual.size()==expected.size() && new HashSet<>(actual).equals(new HashSet<>(expected));
    }

    private void capture(SyncJobWriteEntity job,Instant completedAt,boolean verifiedLimitedHistory) {
        var datasets = demo == null ? this.datasets : demo.forBusiness(job.businessId(), this.datasets);
        var document=datasets.fixture().businessEvidence();
        if(document==null || job.storeId()==null)return;
        jdbc.update("""
            INSERT INTO financial.baseline_source_document
              (data_source_id,business_id,store_id,dataset_version,manifest_hash,document,observed_at)
            SELECT d.data_source_id,d.business_id,d.store_id,?, ?,CAST(? AS jsonb),?
              FROM financial.data_source d JOIN financial.sync_job j ON j.data_source_id=d.data_source_id
             WHERE j.sync_job_id=? AND j.business_id=? AND j.store_id=? AND j.attempt_no=?
               AND j.status='SUCCEEDED' AND j.completed_at=? AND j.failed_count=0
               AND d.business_id=j.business_id AND d.store_id=j.store_id
               AND d.is_mock=true AND d.provider='MOCK' AND d.seed_version=?
               AND d.source_type='BANK_ACCOUNT'
               AND (d.connection_status='CONNECTED' OR (d.connection_status='PARTIAL' AND ?))
            ON CONFLICT(data_source_id,manifest_hash) DO NOTHING
            """,datasets.seedVersion(),document.manifestHash(),document.document(),Timestamp.from(completedAt),
                job.syncJobId(),job.businessId(),job.storeId(),job.attemptNo(),Timestamp.from(completedAt),datasets.seedVersion(),verifiedLimitedHistory);
    }
}
