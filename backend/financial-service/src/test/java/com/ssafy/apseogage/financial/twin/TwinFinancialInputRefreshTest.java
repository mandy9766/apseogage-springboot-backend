package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.twin.application.TwinVersionWriter;
import com.ssafy.apseogage.financial.twin.domain.TwinScope;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** S15P21A308-267 / BE-019: real PostgreSQL capture and refresh regressions. */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class TwinFinancialInputRefreshTest {
    @Autowired TwinVersionWriter writer;
    @Autowired JdbcTemplate jdbc;

    @Test void debtChangesRefreshSharedAndStoreTwinsAndPreserveOldSnapshot() {
        var scope = new TwinScope(267201, 1L);
        long source = source(scope, "LOAN");
        jdbc.update("""
            INSERT INTO financial.loan_account(business_id,data_source_id,external_loan_id,product_name,
              outstanding_balance,repayment_amount,created_at,updated_at)
            VALUES (?,?,'loan','Loan',10000,100,now(),now())
            """, scope.businessId(), source);
        var first = writer.refresh(scope).orElseThrow();
        writer.refresh(TwinScope.shared(scope.businessId()));
        String old = debt(first.twinVersionId());
        jdbc.update("UPDATE financial.loan_account SET last_synced_at=now(),updated_at=now() WHERE data_source_id=?", source);
        assertThat(writer.refresh(scope)).isEmpty();
        jdbc.update("UPDATE financial.loan_account SET repayment_amount=200 WHERE data_source_id=?", source);
        assertThat(writer.refresh(scope).orElseThrow().versionNo()).isEqualTo(2);
        assertThat(writer.refresh(TwinScope.shared(scope.businessId())).orElseThrow().versionNo()).isEqualTo(2);
        jdbc.update("UPDATE financial.loan_account SET outstanding_balance=9000 WHERE data_source_id=?", source);
        var third = writer.refresh(scope).orElseThrow();
        assertThat(third.versionNo()).isEqualTo(3);
        assertThat(debt(first.twinVersionId())).isEqualTo(old);
        assertThat(debt(third.twinVersionId())).contains("9000");
        assertThat(writer.refresh(scope)).isEmpty();
        jdbc.update("UPDATE financial.loan_account SET next_repayment_at='2026-10-15T00:00:00Z',interest_rate=3.5,repayment_day=15 WHERE data_source_id=?", source);
        assertThat(writer.refresh(scope).orElseThrow().versionNo()).isEqualTo(4);
        assertThat(debt(first.twinVersionId())).isEqualTo(old);
    }

    @Test void connectingEmptyLoanSourceAndDisconnectingChangeKnownDebt() {
        var scope = new TwinScope(267202, 2L);
        var first = writer.refresh(scope).orElseThrow();
        long source = source(scope, "LOAN");
        var known = writer.refresh(scope).orElseThrow();
        assertThat(jdbc.queryForObject("SELECT debt_balance FROM financial.financial_twin_version WHERE twin_version_id=?", Long.class, known.twinVersionId())).isZero();
        jdbc.update("UPDATE financial.data_source SET connection_status='DISCONNECTED' WHERE data_source_id=?", source);
        assertThat(writer.refresh(scope).orElseThrow().versionNo()).isEqualTo(3);
        assertThat(debt(first.twinVersionId())).isNull();
        assertThat(writer.refresh(scope)).isEmpty();
    }

    @Test void cardRevisionRefreshesAndPreservesFrozenBaseline() {
        var scope = new TwinScope(267203, 3L);
        long record = card(scope);
        var first = writer.refresh(scope).orElseThrow();
        String old = baseline(first.twinVersionId());
        jdbc.update("UPDATE financial.source_record SET received_at=now(),updated_at=now() WHERE source_record_id=?", record);
        assertThat(writer.refresh(scope)).isEmpty();
        revise(record, 200, "UNPAID");
        var second = writer.refresh(scope).orElseThrow();
        assertThat(second.versionNo()).isEqualTo(2);
        assertThat(baseline(second.twinVersionId())).contains("200");
        revise(record, 200, "PAID");
        assertThat(writer.refresh(scope).orElseThrow().versionNo()).isEqualTo(3);
        assertThat(baseline(first.twinVersionId())).isEqualTo(old);
        assertThat(writer.refresh(scope)).isEmpty();
    }

    @Test void unrelatedBusinessDebtAndOtherStoreCardDoNotRefreshOwnTwin() {
        var scope = new TwinScope(267204, 4L);
        writer.refresh(scope);
        writer.refresh(TwinScope.shared(scope.businessId()));
        source(new TwinScope(267205, 5L), "LOAN");
        long record = card(new TwinScope(scope.businessId(), 6L));
        revise(record, 300, "PAID");
        assertThat(writer.refresh(scope)).isEmpty();
        assertThat(writer.refresh(TwinScope.shared(scope.businessId())).orElseThrow().versionNo()).isEqualTo(2);
    }

    @Test void futureCardRevisionIsExcludedUntilItIsKnownAtCaptureTime() {
        var scope = new TwinScope(267206, 7L);
        long record = card(scope);
        writer.refresh(scope);
        revise(record, 400, "PAID");
        jdbc.update("UPDATE financial.held_card_evidence_revision SET observed_at=now()+interval '1 day' WHERE revision_id=(SELECT max(revision_id) FROM financial.held_card_evidence_revision WHERE source_record_id=?)", record);
        assertThat(writer.refresh(scope)).isEmpty();
        jdbc.update("UPDATE financial.held_card_evidence_revision SET observed_at=now() WHERE revision_id=(SELECT max(revision_id) FROM financial.held_card_evidence_revision WHERE source_record_id=?)", record);
        assertThat(writer.refresh(scope).orElseThrow().versionNo()).isEqualTo(2);
        assertThat(writer.refresh(scope)).isEmpty();
    }

    private String debt(long version) {
        return jdbc.queryForObject("SELECT debt_snapshot::text FROM financial.financial_twin_version WHERE twin_version_id=?", String.class, version);
    }
    private String baseline(long version) {
        return jdbc.queryForObject("SELECT input_snapshot::text FROM financial.financial_twin_baseline WHERE twin_version_id=?", String.class, version);
    }
    private long source(TwinScope scope, String type) {
        return jdbc.queryForObject("""
            INSERT INTO financial.data_source(business_id,store_id,source_type,connection_status,is_mock,
              public_id,provides_item_level_sales,provider,created_at,updated_at)
            VALUES (?, ?, ?, 'CONNECTED', true, ?, false, 'SSAFY_FINANCE', now(), now()) RETURNING data_source_id
            """, Long.class, scope.businessId(),scope.storeId(),type,"ds_"+UUID.randomUUID());
    }
    private long card(TwinScope scope) {
        long source = source(scope, "HELD_CARD");
        jdbc.update("""
            INSERT INTO financial.held_card_link(data_source_id,business_id,provider,card_token,binding_public_id,
              binding_created_at,issuer_name,card_name,number_masked,withdrawal_weekday)
            VALUES (?,?,'SSAFY_FINANCE',?,'binding',now(),'issuer','card','****',1)
            """, source,scope.businessId(),UUID.randomUUID().toString());
        long job = jdbc.queryForObject("""
            INSERT INTO financial.sync_job(business_id,data_source_id,job_type,trigger_type,status,processed_count,
              created_count,duplicate_count,failed_count,retry_count,max_retries,requested_at,created_at,updated_at,public_id,operation_scope)
            VALUES (?,?,'INCREMENTAL_SYNC','MANUAL','SUCCEEDED',0,0,0,0,0,3,now(),now(),now(),?,'BE019_TEST') RETURNING sync_job_id
            """,Long.class,scope.businessId(),source,"job_"+UUID.randomUUID());
        long record = jdbc.queryForObject("""
            INSERT INTO financial.source_record(data_source_id,business_id,store_id,external_record_id,record_type,record_status,received_at,created_at,updated_at)
            VALUES (?,?,?,'bill','HELD_CARD_BILL','NORMALIZED',now(),now(),now()) RETURNING source_record_id
            """,Long.class,source,scope.businessId(),scope.storeId());
        jdbc.update("""
            INSERT INTO financial.held_card_evidence_revision(data_source_id,source_record_id,sync_job_id,projection,projection_hash,observed_at)
            VALUES (?,?,?,'{"totalAmount":100,"billingDate":"2026-09-20","status":"UNPAID"}',repeat('a',64),now()-interval '1 second')
            """,source,record,job);
        return record;
    }
    private void revise(long record, long amount, String status) {
        jdbc.update("""
            INSERT INTO financial.held_card_evidence_revision(data_source_id,source_record_id,sync_job_id,projection,projection_hash,observed_at)
            SELECT data_source_id,source_record_id,sync_job_id,
              jsonb_build_object('totalAmount',CAST(? AS bigint),'billingDate','2026-09-20','status',CAST(? AS text)),repeat('b',64),now()
            FROM financial.held_card_evidence_revision WHERE source_record_id=? ORDER BY revision_id DESC LIMIT 1
            """,amount,status,record);
    }
}
