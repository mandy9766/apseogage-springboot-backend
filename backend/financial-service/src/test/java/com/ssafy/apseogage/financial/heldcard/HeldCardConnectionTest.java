package com.ssafy.apseogage.financial.heldcard;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.datasource.application.HeldCardQueryService;
import com.ssafy.apseogage.financial.datasource.application.ProviderCredentialResolver;
import com.ssafy.apseogage.financial.datasource.infrastructure.ProviderBusinessBinding;
import com.ssafy.apseogage.financial.heldcard.application.HeldCardConnectionService;
import com.ssafy.apseogage.financial.heldcard.application.HeldCardSelectionService;
import com.ssafy.apseogage.financial.heldcard.infrastructure.HeldCardConnectionRepository;
import com.ssafy.apseogage.financial.integration.domain.HeldCardPort;
import java.time.*;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class HeldCardConnectionTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired ProviderBusinessBinding bindings;
    HeldCardSelectionService selections;
    HeldCardConnectionService connections;
    HeldCardPort port;
    final InternalContext scope = new InternalContext(71, 710, 711L, "gateway-api");
    static final String CARD = "C".repeat(43);
    static final Instant NOW = Instant.parse("2026-09-18T01:00:00Z");

    @BeforeEach void setup() {
        jdbc.execute("TRUNCATE financial.held_card_request_receipt, financial.held_card_selection, financial.held_card_link CASCADE");
        jdbc.update("DELETE FROM financial.source_record WHERE business_id=710");
        jdbc.update("DELETE FROM financial.sync_job WHERE business_id=710");
        jdbc.update("DELETE FROM financial.data_source WHERE business_id=710");
        jdbc.update("INSERT INTO financial.provider_business_identity(business_id,business_public_id,created_at) VALUES (710,'biz_01ARZ3NDEKTSV4RRFFQ69G5FAV',?) ON CONFLICT (business_id) DO UPDATE SET created_at=excluded.created_at", java.sql.Timestamp.from(NOW.minusSeconds(60)));
        port = mock(HeldCardPort.class);
        when(port.list(eq(710L), any())).thenReturn(List.of(new HeldCardPort.Card(CARD,"001","Issuer","Card","1234-****-****-5678","p","A".repeat(43),3)));
        var query = new HeldCardQueryService(port, mock(ProviderCredentialResolver.class));
        var repository = new HeldCardConnectionRepository(jdbc, bindings);
        var clock = Clock.fixed(NOW, ZoneOffset.UTC);
        selections = new HeldCardSelectionService(query, repository, tx, clock);
        connections = new HeldCardConnectionService(query, repository, tx, clock);
    }

    String candidate() { return selections.list(scope).cards().getFirst().selectionToken(); }

    @Test void seedSelectionRejectsChangedVersionButCompletedReceiptReplaysOriginalSource() {
        var seed = com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedFixtureLoader.fromClasspath("2.0.0");
        var adapter = spy(new com.ssafy.apseogage.financial.integration.infrastructure.mock.MockHeldCardAdapter(
                new com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedDatasets(seed)));
        var query = new HeldCardQueryService(adapter, mock(ProviderCredentialResolver.class));
        var repository = new HeldCardConnectionRepository(jdbc, bindings, query);
        var clock = Clock.fixed(NOW, ZoneOffset.UTC);
        var selections = new HeldCardSelectionService(query, repository, tx, clock);
        var connections = new HeldCardConnectionService(query, repository, tx, clock);
        String first = selections.list(scope).cards().getFirst().selectionToken();
        String second = selections.list(scope).cards().getFirst().selectionToken();
        var connected = connections.connect(scope, first, "seed-replay", null);
        doReturn(new HeldCardPort.SeedOrigin("2.1.0", "a".repeat(64), seed.periodStart(), seed.periodEnd())).when(adapter).seedOrigin();
        assertThatThrownBy(() -> connections.connect(scope, second, "seed-changed", null)).isInstanceOf(BusinessException.class);
        assertThat(connections.connect(scope, first, "seed-replay", null)).isEqualTo(connected);
        var writer = new com.ssafy.apseogage.financial.heldcard.application.HeldCardEvidenceWriter(jdbc, tx, new tools.jackson.databind.ObjectMapper(), clock);
        long source = jdbc.queryForObject("select data_source_id from financial.data_source where public_id=?", Long.class, connected.dataSourceId());
        var fence = writer.capture(job(source), "held-worker");
        jdbc.update("update financial.data_source set connection_status='DISCONNECTED' where data_source_id=?", source);
        assertThatThrownBy(() -> writer.transactions(fence, List.of(purchase("blocked", 1, "APPROVED"))))
                .isInstanceOf(com.ssafy.apseogage.financial.heldcard.application.HeldCardEvidenceWriter.StaleCollection.class);
    }

    @Test void seedConnectAndCollectWithoutProviderIdentityRetainsProvenanceAndNoCash() {
        jdbc.update("delete from financial.provider_business_identity where business_id=710");
        var seed = com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedFixtureLoader.fromClasspath("2.0.0");
        var credentials = mock(ProviderCredentialResolver.class);
        var query = new HeldCardQueryService(new com.ssafy.apseogage.financial.integration.infrastructure.mock.MockHeldCardAdapter(
                new com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedDatasets(seed)), credentials);
        var repository = new HeldCardConnectionRepository(jdbc, bindings, query);
        var clock = Clock.fixed(NOW, ZoneOffset.UTC);
        var selectionService = new HeldCardSelectionService(query, repository, tx, clock);
        var connectionService = new HeldCardConnectionService(query, repository, tx, clock);
        var candidates = selectionService.list(scope);
        assertThat(candidates.provenance()).isEqualTo("TEST_FIXTURE");
        assertThat(candidates.datasetVersion()).isEqualTo("2.0.0");
        assertThat(candidates.manifestHash()).isEqualTo(seed.heldCards().manifestHash());
        var connected = connectionService.connect(scope, candidates.cards().getFirst().selectionToken(), "seed-connect", null);
        long source = jdbc.queryForObject("select data_source_id from financial.data_source where public_id=?", Long.class, connected.dataSourceId());
        assertThat(jdbc.queryForObject("select is_mock from financial.data_source where data_source_id=?", Boolean.class, source)).isTrue();
        assertThat(jdbc.queryForObject("select seed_version from financial.data_source where data_source_id=?", String.class, source)).isEqualTo("2.0.0");
        var mapper = new tools.jackson.databind.ObjectMapper();
        var writer = new com.ssafy.apseogage.financial.heldcard.application.HeldCardEvidenceWriter(jdbc, tx, mapper, clock);
        var collector = new com.ssafy.apseogage.financial.heldcard.application.HeldCardCollector(query, writer, mapper,
                new com.ssafy.apseogage.financial.sync.application.SyncWorkerProperties(null,null,null));
        collector.collect(job(source), "held-worker", seed.periodStart(), seed.periodEnd());
        var expected = seed.heldCards().transactions().stream().filter(t -> t.cardRef().equals("materials")).count();
        assertThat(jdbc.queryForObject("select count(*) from financial.held_card_transaction where data_source_id=?", Long.class, source)).isEqualTo(expected);
        long revisions = jdbc.queryForObject("select count(*) from financial.held_card_evidence_revision where data_source_id=?", Long.class, source);
        collector.collect(job(source), "held-worker", seed.periodStart().minusMonths(12), seed.periodEnd());
        assertThat(jdbc.queryForObject("select count(*) from financial.held_card_evidence_revision where data_source_id=?", Long.class, source)).isEqualTo(revisions);
        assertThat(jdbc.queryForObject("select connection_status from financial.data_source where data_source_id=?", String.class, source)).isEqualTo("PARTIAL");
        var stored = new com.ssafy.apseogage.financial.heldcard.application.HeldCardStoredQueryService(jdbc, mapper);
        var firstPage = stored.transactions(scope,connected.dataSourceId(),LocalDate.of(2024,9,1),LocalDate.of(2024,9,30),0,2);
        assertThat(firstPage.provenance()).isEqualTo("TEST_FIXTURE");
        assertThat(firstPage.datasetVersion()).isEqualTo("2.0.0");
        assertThat(firstPage.manifestHash()).isEqualTo(seed.heldCards().manifestHash());
        assertThat(firstPage.items()).hasSize(2);
        assertThat(firstPage.coverageStatus()).isEqualTo("UNKNOWN");
        assertThat(jdbc.queryForObject("select count(*) from financial.cash_flow_event where business_id=710", Long.class)).isZero();
        verifyNoInteractions(credentials);
    }
    @Test void duplicateCandidatesReuseOneSourceAndNoCash() {
        var a = connections.connect(scope, candidate(), "key-a", null);
        var b = connections.connect(scope, candidate(), "key-b", null);
        assertThat(b.dataSourceId()).isEqualTo(a.dataSourceId());
        assertThat(jdbc.queryForObject("select count(*) from financial.held_card_link",Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from financial.cash_flow_event where business_id=710",Long.class)).isZero();
    }
    @Test void completedReceiptReplaysAfterExpiryAndRejectsDifferentPayload() {
        String token = candidate();
        var first = connections.connect(scope,token,"key",null);
        jdbc.update("update financial.held_card_selection set expires_at=?",java.sql.Timestamp.from(NOW.minusSeconds(1)));
        assertThat(connections.connect(scope,token,"key",null)).isEqualTo(first);
        assertThatThrownBy(() -> connections.connect(scope,candidate(),"key",null))
            .isInstanceOfSatisfying(BusinessException.class,e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED));
    }
    @Test void expiredSelectionIsGone() {
        String token=candidate();
        jdbc.update("update financial.held_card_selection set expires_at=?",java.sql.Timestamp.from(NOW));
        assertThatThrownBy(() -> connections.connect(scope,token,"expired",null))
            .isInstanceOfSatisfying(BusinessException.class,e -> assertThat(e.errorCode().status().value()).isEqualTo(410));
    }
    @Test void wrongScopeCannotConsumeSelection() {
        String token=candidate();
        for(var other:List.of(new InternalContext(72,710,711L,"gateway-api"),new InternalContext(71,710,712L,"gateway-api"),new InternalContext(71,712,711L,"gateway-api"))) {
            assertThatThrownBy(() -> connections.connect(other,token,"wrong",null))
                .isInstanceOfSatisfying(BusinessException.class,e -> assertThat(e.errorCode().status().value()).isEqualTo(404));
        }
    }
    @Test void reconnectRequiresFreshSelectionAndRetainsSource() {
        var first=connections.connect(scope,candidate(),"first",null);
        jdbc.update("update financial.data_source set connection_status='DISCONNECTED' where public_id=?",first.dataSourceId());
        assertThatThrownBy(() -> connections.connect(scope,candidate(),"new",null)).isInstanceOf(BusinessException.class);
        assertThat(connections.connect(scope,candidate(),"reconnect",first.dataSourceId()).dataSourceId()).isEqualTo(first.dataSourceId());
    }
    @Test void bindingReplacementInvalidatesSelection() {
        String token=candidate();
        jdbc.update("update financial.provider_business_identity set created_at=? where business_id=710",java.sql.Timestamp.from(NOW));
        assertThatThrownBy(() -> connections.connect(scope,token,"changed",null)).isInstanceOf(BusinessException.class);
        assertThat(jdbc.queryForObject("select count(*) from financial.held_card_link",Long.class)).isZero();
    }
    @Test void evidenceRerunDoesNotDuplicateAndCancellationAddsRevisionWithoutCash() {
        var connection=connections.connect(scope,candidate(),"collect",null);
        long source=jdbc.queryForObject("select data_source_id from financial.data_source where public_id=?",Long.class,connection.dataSourceId());
        long job=job(source);
        var writer=new com.ssafy.apseogage.financial.heldcard.application.HeldCardEvidenceWriter(jdbc,tx,new tools.jackson.databind.ObjectMapper(),Clock.fixed(NOW,ZoneOffset.UTC));
        var fence=writer.capture(job,"held-worker");
        var purchases=List.of(purchase("t1",12000,"APPROVED"),purchase("t2",18000,"APPROVED"));
        writer.transactions(fence,purchases); writer.transactions(fence,purchases);
        assertThat(jdbc.queryForObject("select sum(amount) from financial.held_card_transaction",Long.class)).isEqualTo(30000);
        assertThat(jdbc.queryForObject("select count(*) from financial.held_card_evidence_revision",Long.class)).isEqualTo(2);
        writer.transactions(fence,List.of(purchase("t1",12000,"CANCELLED")));
        assertThat(jdbc.queryForObject("select count(*) from financial.held_card_transaction",Long.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from financial.held_card_evidence_revision",Long.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("select projection->>'status' from financial.held_card_transaction where provider_transaction_id='t1'",String.class)).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("select count(*) from financial.cash_flow_event where business_id=710",Long.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from financial.source_record where data_source_id=? and payload_hash is not null",Long.class,source)).isZero();
    }
    @Test void disconnectDuringProviderCallPreventsEvidenceWrites() {
        var connection=connections.connect(scope,candidate(),"collect",null);
        long source=jdbc.queryForObject("select data_source_id from financial.data_source where public_id=?",Long.class,connection.dataSourceId());
        var writer=new com.ssafy.apseogage.financial.heldcard.application.HeldCardEvidenceWriter(jdbc,tx,new tools.jackson.databind.ObjectMapper(),Clock.fixed(NOW,ZoneOffset.UTC));
        var fence=writer.capture(job(source),"held-worker");
        jdbc.update("update financial.data_source set connection_status='DISCONNECTED' where data_source_id=?",source);
        assertThatThrownBy(()->writer.transactions(fence,List.of(purchase("t1",12000,"APPROVED")))).isInstanceOf(com.ssafy.apseogage.financial.heldcard.application.HeldCardEvidenceWriter.StaleCollection.class);
        assertThat(jdbc.queryForObject("select count(*) from financial.held_card_transaction",Long.class)).isZero();
    }
    long job(long source) {
        return jdbc.queryForObject("insert into financial.sync_job(business_id,data_source_id,job_type,trigger_type,status,processed_count,created_count,duplicate_count,failed_count,retry_count,max_retries,requested_at,created_at,updated_at,store_id,public_id,operation_scope,worker_id,attempt_no,lease_expires_at,range_start_at,range_end_at) values(710,?,'INITIAL_SYNC','USER','RUNNING',0,0,0,0,0,3,?,?,?,711,?,'HELD_CARD_TEST','held-worker',1,?,?,?) returning sync_job_id",Long.class,source,java.sql.Timestamp.from(NOW),java.sql.Timestamp.from(NOW),java.sql.Timestamp.from(NOW),"job_"+java.util.UUID.randomUUID().toString().replace("-","").substring(0,26),java.sql.Timestamp.from(NOW.plusSeconds(300)),java.sql.Timestamp.from(NOW.minusSeconds(86400)),java.sql.Timestamp.from(NOW));
    }
    HeldCardPort.Transaction purchase(String id,long amount,String status) {
        return new HeldCardPort.Transaction(id,"cat","supplies","merchant","Shop",LocalDate.of(2026,9,17),LocalTime.of(12,0),amount,status,false,"UNPAID");
    }
    @Test void collectorKeepsPartialEvidenceAndUnknownCoverage() {
        var connection=connections.connect(scope,candidate(),"collect",null);
        long source=jdbc.queryForObject("select data_source_id from financial.data_source where public_id=?",Long.class,connection.dataSourceId());
        long job=job(source);
        when(port.transactions(eq(710L),any(),eq(CARD),any(),any())).thenReturn(new HeldCardPort.TransactionPage(CARD,0,List.of(purchase("t1",12000,"APPROVED"),purchase("t2",18000,"APPROVED"))));
        when(port.bills(eq(710L),any(),eq(CARD),any(),any())).thenThrow(new IllegalStateException("provider failure"));
        var writer=new com.ssafy.apseogage.financial.heldcard.application.HeldCardEvidenceWriter(jdbc,tx,new tools.jackson.databind.ObjectMapper(),Clock.fixed(NOW,ZoneOffset.UTC));
        var collector=new com.ssafy.apseogage.financial.heldcard.application.HeldCardCollector(new HeldCardQueryService(port,mock(ProviderCredentialResolver.class)),writer,new tools.jackson.databind.ObjectMapper(),new com.ssafy.apseogage.financial.sync.application.SyncWorkerProperties(null,null,null));
        collector.collect(job,"held-worker",LocalDate.of(2026,9,17),LocalDate.of(2026,9,18));
        assertThat(jdbc.queryForObject("select sum(amount) from financial.held_card_transaction",Long.class)).isEqualTo(30000);
        assertThat(jdbc.queryForObject("select connection_status from financial.data_source where data_source_id=?",String.class,source)).isEqualTo("PARTIAL");
        assertThat(jdbc.queryForObject("select collection_start_at from financial.data_source where data_source_id=?",Instant.class,source)).isNull();
        assertThat(jdbc.queryForObject("select failed_count from financial.sync_job where sync_job_id=?",Long.class,job)).isEqualTo(1);
        var stored=new com.ssafy.apseogage.financial.heldcard.application.HeldCardStoredQueryService(jdbc,new tools.jackson.databind.ObjectMapper());
        assertThat(stored.transactions(scope,connection.dataSourceId(),null,null,0,20).totalElements()).isEqualTo(2);
        assertThat(stored.bills(scope,connection.dataSourceId(),null,null,0,20).items()).isEmpty();
    }
    @Test void concurrentCandidatesConvergeOnOnePersistentLink() throws Exception {
        String first=candidate(),second=candidate();
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var gate=new java.util.concurrent.CountDownLatch(1);
            var a=pool.submit(()->{gate.await();return connections.connect(scope,first,"parallel-1",null);});
            var b=pool.submit(()->{gate.await();return connections.connect(scope,second,"parallel-2",null);});
            gate.countDown();
            assertThat(a.get(20,java.util.concurrent.TimeUnit.SECONDS).dataSourceId()).isEqualTo(b.get(20,java.util.concurrent.TimeUnit.SECONDS).dataSourceId());
        }
        assertThat(jdbc.queryForObject("select count(*) from financial.held_card_link",Long.class)).isEqualTo(1);
    }
    @Test void expiredLeaseAndReplacedBindingCannotWrite() {
        var connection=connections.connect(scope,candidate(),"collect",null);
        long source=jdbc.queryForObject("select data_source_id from financial.data_source where public_id=?",Long.class,connection.dataSourceId());
        long job=job(source);
        var writer=new com.ssafy.apseogage.financial.heldcard.application.HeldCardEvidenceWriter(jdbc,tx,new tools.jackson.databind.ObjectMapper(),Clock.fixed(NOW,ZoneOffset.UTC));
        var fence=writer.capture(job,"held-worker");
        jdbc.update("update financial.sync_job set lease_expires_at=? where sync_job_id=?",java.sql.Timestamp.from(NOW),job);
        assertThatThrownBy(()->writer.transactions(fence,List.of(purchase("t1",12000,"APPROVED")))).isInstanceOf(com.ssafy.apseogage.financial.heldcard.application.HeldCardEvidenceWriter.StaleCollection.class);
        jdbc.update("update financial.sync_job set lease_expires_at=? where sync_job_id=?",java.sql.Timestamp.from(NOW.plusSeconds(60)),job);
        jdbc.update("update financial.provider_business_identity set created_at=? where business_id=710",java.sql.Timestamp.from(NOW));
        assertThatThrownBy(()->writer.bills(fence,List.of())).isInstanceOf(com.ssafy.apseogage.financial.heldcard.application.HeldCardEvidenceWriter.StaleCollection.class);
        assertThat(jdbc.queryForObject("select count(*) from financial.held_card_evidence_revision",Long.class)).isZero();
    }
    @Test void billWeekSixAndPaymentStateRevisionRetainOneBill() {
        var connection=connections.connect(scope,candidate(),"bill",null);
        long source=jdbc.queryForObject("select data_source_id from financial.data_source where public_id=?",Long.class,connection.dataSourceId());
        var writer=new com.ssafy.apseogage.financial.heldcard.application.HeldCardEvidenceWriter(jdbc,tx,new tools.jackson.databind.ObjectMapper(),Clock.fixed(NOW,ZoneOffset.UTC));
        var fence=writer.capture(job(source),"held-worker");
        var bill=new HeldCardPort.WeeklyBill(CARD,YearMonth.of(2026,8),6,LocalDate.of(2026,8,31),30000,"UNPAID",null,null);
        writer.bills(fence,List.of(bill));writer.bills(fence,List.of(bill));
        writer.bills(fence,List.of(new HeldCardPort.WeeklyBill(CARD,bill.month(),6,bill.billingDate(),30000,"PAID",LocalDate.of(2026,9,1),LocalTime.NOON)));
        assertThat(jdbc.queryForObject("select count(*) from financial.held_card_bill",Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from financial.held_card_evidence_revision",Long.class)).isEqualTo(2);
    }
}
