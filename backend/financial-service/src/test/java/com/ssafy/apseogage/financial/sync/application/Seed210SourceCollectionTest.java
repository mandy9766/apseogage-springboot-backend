package com.ssafy.apseogage.financial.sync.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;
import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedDatasets;
import com.ssafy.apseogage.financial.sync.domain.*;
import com.ssafy.apseogage.financial.sync.infrastructure.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import com.ssafy.apseogage.financial.importfile.application.*;
import com.ssafy.apseogage.financial.importfile.domain.*;
import com.ssafy.apseogage.financial.common.event.*;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.twin.domain.*;
import com.ssafy.apseogage.financial.twin.infrastructure.BaselineEvidenceReader;

/** Real worker/adapter/database path; fixture facts are not calculation results. */
@SpringBootTest(properties="apseogage.integration.seed-version=2.1.0")
@ActiveProfiles("test")
@Import({PostgresTestSupport.class,RedisTestSupport.class})
class Seed210SourceCollectionTest {
    @Autowired SyncJobWorker worker;
    @Autowired SyncJobWriteRepository jobs;
    @Autowired TransactionTemplate transaction;
    @Autowired JdbcTemplate jdbc;
    @Autowired SeedDatasets seeds;
    @Autowired BaselineEvidenceReader evidence;
    @Autowired DeliveryImportService imports;
    @Autowired DeliveryImportWorker importer;
    @Autowired com.ssafy.apseogage.financial.twin.infrastructure.BaselineInputReader inputs;
    @Autowired com.ssafy.apseogage.financial.heldcard.application.HeldCardSelectionService selections;
    @Autowired com.ssafy.apseogage.financial.heldcard.application.HeldCardConnectionService connections;
    @Autowired com.ssafy.apseogage.financial.transaction.application.BulkClassificationPass classifications;
    @Autowired com.ssafy.apseogage.financial.transaction.infrastructure.TransactionClassificationWriter classificationWriter;
    @MockitoBean ImportObjectStorage storage;

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans={false,true})
    void actualPublicImportWorkflowMatchesOnlyCollectedScopedDocumentsAndBankReferences(boolean publicInitial) throws Exception {
        long business=publicInitial?982021:981021,store=business+1;
        var range=publicInitial?CollectionRange.initial(LocalDate.of(2026,9,1)):
            new CollectionRange(LocalDate.of(2024,9,1),LocalDate.of(2026,8,31));
        long operating=source(business,store,"2.1.0");
        collect(business,store,operating,range);
        // 검증된 시드 기간 한계 수집은 시드 기간을 수집 구간으로 남긴다 — 끝은 배타(다음 날 00:00 KST).
        Instant seedFrom=LocalDate.of(2024,9,1).atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant();
        Instant seedTo=LocalDate.of(2026,9,1).atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant();
        if(publicInitial) {
            assertThat(jdbc.queryForObject("select connection_status from financial.data_source where data_source_id=?",String.class,operating)).isEqualTo("PARTIAL");
            assertThat(jdbc.queryForObject("select collection_start_at from financial.data_source where data_source_id=?",Instant.class,operating)).isEqualTo(seedFrom);
            assertThat(jdbc.queryForObject("select collection_end_at from financial.data_source where data_source_id=?",Instant.class,operating)).isEqualTo(seedTo);
            assertThat(inputs.read(-1,new TwinScope(business,store),Instant.parse("2026-09-15T00:00:00Z"),0,false).completeCashMonths()).hasSize(12);
            assertThat(jdbc.queryForObject("select count(*) from financial.baseline_source_document where data_source_id=?",Integer.class,operating)).isOne();
            var limited=evidence.read(new TwinScope(business,store),Instant.now());
            assertThat(limited.observationFrom()).isEqualTo(LocalDate.of(2024,9,1));
            assertThat(limited.observationThrough()).isEqualTo(LocalDate.of(2026,8,31));
            assertThat(limited.bankComplete()).isFalse();
            Instant firstObserved=limited.origins().getFirst().observedAt();
            collect(business,store,operating,range);
            assertThat(evidence.read(new TwinScope(business,store),Instant.now()).origins().getFirst().observedAt()).isEqualTo(firstObserved);
            // 재수집이 시작점을 36개월 전으로 다시 당겨도 시드 시작으로 돌아온다.
            assertThat(jdbc.queryForObject("select collection_start_at from financial.data_source where data_source_id=?",Instant.class,operating)).isEqualTo(seedFrom);
            assertThat(jdbc.queryForObject("select collection_end_at from financial.data_source where data_source_id=?",Instant.class,operating)).isEqualTo(seedTo);
            assertThat(jdbc.queryForObject("select connection_status from financial.data_source where data_source_id=?",String.class,operating)).isEqualTo("PARTIAL");
        }
        var context=new InternalContext(1,business,store,"gateway-api");
        var content=getClass().getClassLoader().getResourceAsStream("seed/2.1.0/raw/settlements.json").readAllBytes();
        var objects=new HashMap<String,byte[]>();
        when(storage.put(any(),anyString())).thenAnswer(c->{objects.put(c.getArgument(1),c.getArgument(0));return c.getArgument(1);});
        when(storage.read(anyString())).thenAnswer(c->objects.get(c.getArgument(0)));
        String provenance="{\"kind\":\"TEST_FIXTURE\",\"datasetVersion\":\"2.1.0\",\"manifestHash\":\""+seeds.fixture().businessEvidence().manifestHash()+"\"}";
        assertThatThrownBy(()->imports.validate(new InternalContext(1,business,store+1,"gateway-api"),"settlements.json",content,"DELIVERY_SETTLEMENT","SEED_DOCUMENTED_V1",provenance))
            .isInstanceOf(com.ssafy.apseogage.financial.common.error.BusinessException.class);
        var validation=imports.validate(context,"settlements.json",content,"DELIVERY_SETTLEMENT","SEED_DOCUMENTED_V1",provenance);
        var accepted=imports.accept(context,validation.validationId(),"ABORT_ALL",UUID.randomUUID().toString(),"source-import");
        var importId=jdbc.queryForObject("select f.public_id from financial.import_file f join financial.sync_job j on j.import_file_id=f.import_file_id where j.public_id=?",String.class,accepted.jobId());
        var event=new EventEnvelope(jdbc.queryForObject("select import_event_id from financial.sync_job where public_id=?",UUID.class,accepted.jobId()),Topics.FINANCIAL_SYNC_REQUESTED,1,Instant.now(),business,
            Map.of("jobId",accepted.jobId(),"jobType","IMPORT","importId",importId,"storeId",store));
        importer.process(event);importer.process(event);
        assertThat(imports.result(context,importId).status()).isEqualTo("SUCCEEDED");
        assertThat(imports.result(context,importId).createdEvents()).isEqualTo(seeds.fixture().settlements().size());
        assertThat(jdbc.queryForObject("select count(*) from financial.settlement_expectation where business_id=?",Integer.class,business)).isEqualTo(seeds.fixture().settlements().size());
        var read=evidence.read(new TwinScope(business,store),Instant.now());
        assertThat(read.settlements()).hasSize(seeds.fixture().settlements().size());
        var settlementCashKeys=jdbc.queryForList("""
            select e.public_id from financial.settlement_expectation x
            join financial.cash_flow_event e on e.cash_flow_event_id=x.cash_flow_event_id
            where x.business_id=? and x.store_id=?
            """,String.class,business,store);
        assertThat(read.settlements()).allMatch(s->settlementCashKeys.contains(s.sourceKey()));
        var pendingKeys=jdbc.queryForList("""
            select e.public_id from financial.settlement_expectation x
            join financial.cash_flow_event e on e.cash_flow_event_id=x.cash_flow_event_id
            where x.business_id=? and x.store_id=? and e.flow_status='EXPECTED'
            """,String.class,business,store);
        assertThat(pendingKeys).isNotEmpty();
        assertThat(read.settlements().stream().map(BaselineEvidence.Settlement::sourceKey).toList()).containsAll(pendingKeys);
        var unrelated=jdbc.queryForObject("select min(public_id) from financial.cash_flow_event where business_id=? and event_type='BANK_TRANSACTION'",String.class,business);
        assertThat(read.settlements()).noneMatch(s->s.sourceKey().equals(unrelated));
        assertThat(read.settlements().stream().filter(BaselineEvidence.Settlement::paymentVerified).count()).isPositive();
        assertThat(read.bankComplete()).isFalse(); // reserve account has not been collected
        assertThat(read.posCompleteDays()).isEmpty();
        assertThat(read.bankPostings()).isNotEmpty();
        assertThat(read.purchases()).noneMatch(p->"카드대금".equals(p.category()));
        assertThat(evidence.read(new TwinScope(business,store),Instant.EPOCH).origins()).isEmpty();
        assertThat(evidence.read(new TwinScope(business+1,store),Instant.now()).origins()).isEmpty();

        collect(business,store,source(business,store,"2.1.0",1),range);
        for(var candidate:selections.list(context).cards()) {
            var linked=connections.connect(context,candidate.selectionToken(),UUID.randomUUID().toString(),null);
            long cardSource=jdbc.queryForObject("select data_source_id from financial.data_source where public_id=?",Long.class,linked.dataSourceId());
            collect(business,store,cardSource,range);
            collect(business,store,cardSource,range);
            if(publicInitial) {
                assertThat(jdbc.queryForObject("select connection_status from financial.data_source where data_source_id=?",String.class,cardSource)).isEqualTo("PARTIAL");
                assertThat(jdbc.queryForObject("select collection_end_at from financial.data_source where data_source_id=?",Instant.class,cardSource)).isNull();
            }
        }
        var complete=evidence.read(new TwinScope(business,store),Instant.now());
        assertThat(complete.bankComplete()).isTrue();
        assertThat(complete.cardComplete()).withFailMessage("card purchases=%s bills=%s paid=%s firstProjection=%s",complete.purchases().stream().filter(p->p.billRef()!=null).count(),complete.cardBills().size(),complete.cardBills().stream().filter(BaselineEvidence.CardBill::paymentVerified).count(),jdbc.queryForObject("select projection::text from financial.held_card_evidence_revision where data_source_id in (select data_source_id from financial.data_source where business_id=?) order by revision_id limit 1",String.class,business)).isTrue();
        assertThat(complete.cardBills()).hasSize(48);
        assertThat(complete.purchases().stream().filter(p->p.billRef()!=null).count()).isEqualTo(
            seeds.fixture().heldCards().transactions().stream().filter(t->"APPROVED".equals(t.value().status()) && t.value().billed()).count());
        assertThat(complete.cardBills().stream().filter(BaselineEvidence.CardBill::paymentVerified).count()).isEqualTo(46);
        // The fixture deliberately contains a five-day late payment, beyond the existing three-day candidate rule.
        assertThat(complete.settlementComplete()).isFalse();
        assertThat(complete.blockers()).contains("SETTLEMENT_COLLECTION_OR_RECONCILIATION_UNVERIFIED");
        assertThat(complete.settlements().stream().filter(s->!s.paymentVerified() && s.claimedActualDate()!=null
            && !s.claimedActualDate().isAfter(complete.observationThrough())).map(BaselineEvidence.Settlement::sourceRef))
            .containsExactly("stl-card-2026-08-17");
        assertThat(complete.purchases()).noneMatch(p->p.sourceKey().startsWith("hce_") && complete.cardBills().stream().anyMatch(b->b.sourceKey().equals(p.sourceKey())));

        long count=jdbc.queryForObject("select count(*) from financial.settlement_expectation where business_id=?",Long.class,business);
        var badContent=new String(content,java.nio.charset.StandardCharsets.UTF_8).replaceFirst("389400","389401").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        assertThatThrownBy(()->imports.validate(context,"changed.json",badContent,"DELIVERY_SETTLEMENT","SEED_DOCUMENTED_V1",provenance)).isInstanceOf(com.ssafy.apseogage.financial.common.error.BusinessException.class);
        assertThatThrownBy(()->imports.validate(context,"wrong.json",content,"DELIVERY_SETTLEMENT","SEED_DOCUMENTED_V1",null)).isInstanceOf(com.ssafy.apseogage.financial.common.error.BusinessException.class);
        assertThat(jdbc.queryForObject("select count(*) from financial.settlement_expectation where business_id=?",Long.class,business)).isEqualTo(count);
        var reimport=imports.validate(context,"same.json",("\n"+new String(content,java.nio.charset.StandardCharsets.UTF_8)).getBytes(java.nio.charset.StandardCharsets.UTF_8),"DELIVERY_SETTLEMENT","SEED_DOCUMENTED_V1",provenance);
        var again=imports.accept(context,reimport.validationId(),"ABORT_ALL",UUID.randomUUID().toString(),"reimport");
        var againId=jdbc.queryForObject("select f.public_id from financial.import_file f join financial.sync_job j on j.import_file_id=f.import_file_id where j.public_id=?",String.class,again.jobId());
        importer.process(new EventEnvelope(jdbc.queryForObject("select import_event_id from financial.sync_job where public_id=?",UUID.class,again.jobId()),Topics.FINANCIAL_SYNC_REQUESTED,1,Instant.now(),business,Map.of("jobId",again.jobId(),"jobType","IMPORT","importId",againId,"storeId",store)));
        assertThat(imports.result(context,againId).status()).isEqualTo("SUCCEEDED");
        assertThat(imports.result(context,againId).createdEvents()).isZero();
        assertThat(imports.result(context,againId).duplicatedRows()).isEqualTo(Math.toIntExact(count));
        var editable=complete.purchases().stream().filter(p->p.paymentInstrument().equals("cafe-operating")).findFirst().orElseThrow();
        jdbc.update("update financial.cash_flow_event set category='FIXED_OPEX',user_confirmed=true,is_one_time=true where business_id=? and public_id=?",business,editable.sourceKey());
        assertThat(evidence.read(new TwinScope(business,store),Instant.now()).purchases()).anyMatch(p->p.sourceKey().equals(editable.sourceKey()) && p.category().equals("FIXED_OPEX") && p.categoryOrigin().equals("USER_CONFIRMED") && p.oneTime());
        jdbc.update("update financial.cash_flow_event set is_excluded=true where business_id=? and public_id=?",business,editable.sourceKey());
        assertThat(evidence.read(new TwinScope(business,store),Instant.now()).bankComplete()).isFalse();
        jdbc.update("update financial.cash_flow_event set amount=amount+1 where business_id=? and public_id=?",business,complete.cardBills().stream().filter(BaselineEvidence.CardBill::paymentVerified).findFirst().orElseThrow().bankPaymentKey());
        assertThat(evidence.read(new TwinScope(business,store),Instant.now()).cardComplete()).isFalse();
        if(publicInitial) {
            jdbc.update("update financial.data_source set connection_status='DISCONNECTED' where business_id=? and source_type='BANK_ACCOUNT'",business);
            assertThatThrownBy(()->imports.validate(context,"disconnected.json",content,"DELIVERY_SETTLEMENT","SEED_DOCUMENTED_V1",provenance))
                .isInstanceOf(com.ssafy.apseogage.financial.common.error.BusinessException.class);
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"NORMAL","CONFLICTING_LEGACY","FAILED_IMPORT","EXTRA_CHANNEL"})
    void posCoverageRequiresEveryDeclaredChannelAndExactStoredValuesWithoutBackdating(String contamination) throws Exception {
        long business=981031+100L*List.of("NORMAL","CONFLICTING_LEGACY","FAILED_IMPORT","EXTRA_CHANNEL").indexOf(contamination),store=business+1;
        collect(business,store,source(business,store,"2.1.0"));
        var context=new InternalContext(1,business,store,"gateway-api");
        var objects=new HashMap<String,byte[]>();
        when(storage.put(any(),anyString())).thenAnswer(c->{objects.put(c.getArgument(1),c.getArgument(0));return c.getArgument(1);});
        when(storage.read(anyString())).thenAnswer(c->objects.get(c.getArgument(0)));
        String provenance="{\"kind\":\"TEST_FIXTURE\",\"datasetVersion\":\"2.1.0\",\"manifestHash\":\""+seeds.fixture().businessEvidence().manifestHash()+"\"}";
        String header="salesDate,paymentMethod,grossSalesAmount,cancelAmount,refundAmount,netSalesAmount,orderCount,businessDay\n";
        var day=LocalDate.of(2024,9,1);
        var rows=seeds.fixture().posRows().stream().filter(r->r.salesDate().equals(day)).toList();
        StringBuilder csv=new StringBuilder(header);
        for(var row:rows)csv.append(row.salesDate()).append(',').append(row.paymentMethod()).append(',').append(row.grossSalesAmount()).append(',').append(row.cancelAmount()).append(',').append(row.refundAmount()).append(',').append(row.netSalesAmount()).append(',').append(row.orderCount()).append(',').append(row.businessDay()).append('\n');
        var validation=imports.validate(context,"day.csv",csv.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8),"POS_STANDARD","POS_STANDARD",provenance);
        var accepted=imports.accept(context,validation.validationId(),"ABORT_ALL",UUID.randomUUID().toString(),"pos-evidence");
        var importId=jdbc.queryForObject("select f.public_id from financial.import_file f join financial.sync_job j on j.import_file_id=f.import_file_id where j.public_id=?",String.class,accepted.jobId());
        Instant beforeImport=Instant.now();
        importer.process(new EventEnvelope(jdbc.queryForObject("select import_event_id from financial.sync_job where public_id=?",UUID.class,accepted.jobId()),Topics.FINANCIAL_SYNC_REQUESTED,1,Instant.now(),business,
            Map.of("jobId",accepted.jobId(),"jobType","IMPORT","importId",importId,"storeId",store)));
        assertThat(imports.result(context,importId).status()).isEqualTo("SUCCEEDED");
        assertThat(evidence.read(new TwinScope(business,store),Instant.now()).posCompleteDays()).containsExactly(day);
        assertThat(evidence.read(new TwinScope(business,store),beforeImport).posCompleteDays()).isEmpty();
        var input=inputs.read(-1,new TwinScope(business,store),Instant.now(),0,false);
        assertThat(input.salesDays()).hasSize(1);
        assertThat(input.salesDays().getFirst().complete()).isTrue();
        assertThat(input.salesDays().getFirst().knownAt()).isAfterOrEqualTo(beforeImport);
        assertThat(input.costCoverage()).isEqualTo(BaselineInput.Coverage.INCOMPLETE);
        if(!"NORMAL".equals(contamination)) {
            long extraSource=source(business,store,"2.1.0");
            Long record=null;
            if("FAILED_IMPORT".equals(contamination)) {
                long failedFile=jdbc.queryForObject("""
                    insert into financial.import_file(file_type,original_file_name,storage_location,file_hash,total_row_count,
                      valid_row_count,invalid_row_count,status,uploaded_at,created_at,updated_at,business_id,data_source_id,store_id,public_id)
                    values ('POS_STANDARD','failed.csv','test','failed-hash',1,1,0,'FAILED',now(),now(),now(),?,?,?,?) returning import_file_id
                    """,Long.class,business,extraSource,store,PublicId.generate(PublicId.Prefix.IMPORT).value());
                record=jdbc.queryForObject("""
                    insert into financial.source_record(data_source_id,business_id,store_id,import_file_id,external_record_id,
                      record_type,received_at,record_status,created_at,updated_at)
                    values (?,?,?,?,'failed-extra','POS_SALE',now(),'RECEIVED',now(),now()) returning source_record_id
                    """,Long.class,extraSource,business,store,failedFile);
            }
            jdbc.update("""
                insert into financial.pos_daily_sales(sales_date,day_of_week,is_business_day,payment_method,gross_sales_amount,
                  cancel_amount,refund_amount,net_sales_amount,order_count,created_at,updated_at,business_id,data_source_id,source_record_id,store_id)
                select sales_date,day_of_week,is_business_day,?,gross_sales_amount+1,cancel_amount,refund_amount,net_sales_amount+1,
                  order_count,now(),now(),business_id,?,?,store_id from financial.pos_daily_sales where business_id=? and payment_method='CARD'
                ""","EXTRA_CHANNEL".equals(contamination)?"UNKNOWN_CHANNEL":"CARD",extraSource,record,business);
            // A JDBC write uses the database clock; the JVM may briefly lag it. Read at/after the stored
            // observation instead of accidentally excluding the very contamination this test inserted.
            Instant afterWrite=jdbc.queryForObject("select greatest(clock_timestamp(),cast(? as timestamptz),max(updated_at)) from financial.pos_daily_sales where business_id=?",
                    Instant.class,Instant.now().atOffset(ZoneOffset.UTC),business);
            assertThat(evidence.read(new TwinScope(business,store),afterWrite).posCompleteDays()).isEmpty();
            assertThat(inputs.read(-1,new TwinScope(business,store),afterWrite,0,false).salesDays()).allMatch(d->!d.complete());
            return;
        }
        jdbc.update("update financial.pos_daily_sales set net_sales_amount=net_sales_amount+1 where business_id=? and payment_method='CARD'",business);
        assertThat(evidence.read(new TwinScope(business,store),Instant.now()).posCompleteDays()).isEmpty();
        jdbc.update("update financial.pos_daily_sales set net_sales_amount=net_sales_amount-1 where business_id=? and payment_method='CARD'",business);
        jdbc.update("delete from financial.pos_daily_sales where business_id=? and payment_method='CASH'",business);
        assertThat(evidence.read(new TwinScope(business,store),Instant.now()).posCompleteDays()).isEmpty();
    }

    @Test void successfulCollectionCapturesSourceOnceWithoutApprovalOrBackdating() {
        long business=981001,store=981002;
        long source=source(business,store,"2.1.0");
        assertThat(jdbc.queryForObject("select count(*) from financial.financial_account where data_source_id=?",Integer.class,source)).isZero();
        Instant before=Instant.now();
        collect(business,store,source);
        assertThat(jdbc.queryForObject("select verification_status from financial.financial_account where data_source_id=?",String.class,source)).isEqualTo("VERIFIED");
        assertThat(jdbc.queryForObject("select activated_at from financial.financial_account where data_source_id=?",Instant.class,source)).isAfterOrEqualTo(before);
        var rows=jdbc.queryForList("SELECT * FROM financial.baseline_source_document WHERE business_id=? AND store_id=?",business,store);
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().get("manifest_hash")).isEqualTo(seeds.fixture().businessEvidence().manifestHash());
        String document=rows.getFirst().get("document").toString();
        assertThat(document).contains("SOURCE_DOCUMENTED","TEST_FIXTURE","futureLoanSchedule")
                .doesNotContain("approvedByUserId","confirmedAt","userConfirmed");
        Instant observed=jdbc.queryForObject("SELECT observed_at FROM financial.baseline_source_document WHERE data_source_id=?",Instant.class,source);
        assertThat(observed).isAfterOrEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.cash_flow_event WHERE business_id=?",Integer.class,business)).isPositive();
        collect(business,store,source);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.baseline_source_document WHERE data_source_id=?",Integer.class,source)).isOne();
        assertThat(jdbc.queryForObject("SELECT observed_at FROM financial.baseline_source_document WHERE data_source_id=?",Instant.class,source)).isEqualTo(observed);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.baseline_source_document WHERE business_id=?",Integer.class,business+100)).isZero();
    }

    @Test void differentPinnedVersionDoesNotReceiveCurrentFixtureDocuments() {
        long business=981011,store=981012;
        long source=source(business,store,"2.0.0");
        collect(business,store,source);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.baseline_source_document WHERE business_id=?",Integer.class,business)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.source_record WHERE business_id=? AND external_record_id LIKE '2.1.0:%'",Integer.class,business)).isZero();
    }

    @Test void partialRequestThatDoesNotCoverDeclaredHistoryCannotCaptureDocument() {
        long business=982011,store=982012;
        long source=source(business,store,"2.1.0");
        collect(business,store,source,new CollectionRange(LocalDate.of(2026,8,1),LocalDate.of(2026,9,1)));
        assertThat(jdbc.queryForObject("select connection_status from financial.data_source where data_source_id=?",String.class,source)).isEqualTo("PARTIAL");
        assertThat(jdbc.queryForObject("select collection_end_at from financial.data_source where data_source_id=?",Instant.class,source)).isNull();
        assertThat(jdbc.queryForObject("select count(*) from financial.baseline_source_document where data_source_id=?",Integer.class,source)).isZero();
        assertThat(evidence.read(new TwinScope(business,store),Instant.now()).bankComplete()).isFalse();
    }

    @Test void documentedBankOneTimeRemainsEvidenceUntilExplicitUserOverride() {
        long business=982041,store=982042;
        collect(business,store,source(business,store,"2.1.0"));
        // Projection contract test: add an explicit source flag to this isolated collected declaration.
        // Immutable 2.1.0 bytes have no such flag and are not altered or inferred from description text.
        jdbc.update("""
            update financial.baseline_source_document set document=jsonb_set(document,'{sourceLedger,bank}',
              (select jsonb_agg(case when r->>'sourceRecordId'='tx-aircon-2025-07-17' then r||'{"oneTime":true}'::jsonb else r end)
               from jsonb_array_elements(document->'sourceLedger'->'bank') r)) where business_id=?
            """,business);
        var posting=evidence.read(new TwinScope(business,store),Instant.now()).bankPostings().stream()
            .filter(p->p.sourceRef().equals("tx-aircon-2025-07-17")).findFirst().orElseThrow();
        assertThat(posting.oneTime()).isTrue();
        assertThat(jdbc.queryForObject("select user_confirmed from financial.cash_flow_event where public_id=?",Boolean.class,posting.sourceKey())).isFalse();
        jdbc.update("update financial.cash_flow_event set user_confirmed=true,is_one_time=false where business_id=? and public_id=?",business,posting.sourceKey());
        assertThat(evidence.read(new TwinScope(business,store),Instant.now()).bankPostings()).anyMatch(p->p.sourceKey().equals(posting.sourceKey()) && !p.oneTime());
    }

    @Test void automaticClassificationDoesNotEraseVerifiedSourceCategoriesOrConfirmUserState() {
        long business=983001,store=983002;
        collect(business,store,source(business,store,"2.1.0"));
        var before=evidence.read(new TwinScope(business,store),Instant.now());
        assertThat(classifications.run(business,store).classified()).isPositive();
        assertThat(jdbc.queryForObject("select count(*) from financial.cash_flow_event where business_id=? and category in ('FIXED_OPEX','TAX_ETC') and not user_confirmed",Integer.class,business)).isPositive();
        var after=evidence.read(new TwinScope(business,store),Instant.now());
        for(var expected:before.bankPostings()) {
            assertThat(after.bankPostings()).anyMatch(p->p.sourceKey().equals(expected.sourceKey())
                && p.category().equals(expected.category()) && p.categoryOrigin().equals("SOURCE_DOCUMENTED"));
        }
        assertThat(after.purchases()).noneMatch(p->Set.of("TAX_ETC","세금납부","카드대금").contains(p.category()));
        var chosen=after.bankPostings().stream().filter(p->p.category().equals("공과금")).findFirst().orElseThrow();
        long event=jdbc.queryForObject("select cash_flow_event_id from financial.cash_flow_event where public_id=?",Long.class,chosen.sourceKey());
        var state=classificationWriter.statesOf(List.of(event)).getFirst().state();
        classificationWriter.applyTo(event,new com.ssafy.apseogage.financial.transaction.infrastructure.TransactionClassificationWriter.Decision("FIXED_OPEX",null,null,null,false).applyTo(state),null,OffsetDateTime.now());
        assertThat(evidence.read(new TwinScope(business,store),Instant.now()).bankPostings()).anyMatch(p->p.sourceKey().equals(chosen.sourceKey())
            && p.category().equals("FIXED_OPEX") && p.categoryOrigin().equals("USER_CONFIRMED") && !p.oneTime());
        state=classificationWriter.statesOf(List.of(event)).getFirst().state();
        classificationWriter.applyTo(event,new com.ssafy.apseogage.financial.transaction.infrastructure.TransactionClassificationWriter.Decision(null,true,"사용자 제외",null,null).applyTo(state),null,OffsetDateTime.now());
        assertThat(evidence.read(new TwinScope(business,store),Instant.now()).bankPostings()).noneMatch(p->p.sourceKey().equals(chosen.sourceKey()));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans={false,true})
    void cardEvidenceRequiresExactSetsAndSuccessfulAvailableSlices(boolean publicInitial) {
        long business=publicInitial?983021:983011,store=business+1;
        var range=publicInitial?CollectionRange.initial(LocalDate.of(2026,9,1)):
            new CollectionRange(LocalDate.of(2024,9,1),LocalDate.of(2026,8,31));
        collect(business,store,source(business,store,"2.1.0"),range);
        collect(business,store,source(business,store,"2.1.0",1),range);
        var context=new InternalContext(1,business,store,"gateway-api");
        for(var candidate:selections.list(context).cards()) {
            var linked=connections.connect(context,candidate.selectionToken(),UUID.randomUUID().toString(),null);
            collect(business,store,jdbc.queryForObject("select data_source_id from financial.data_source where public_id=?",Long.class,linked.dataSourceId()),range);
        }
        assertThat(evidence.read(new TwinScope(business,store),Instant.now()).cardComplete()).isTrue();
        long cardSource=jdbc.queryForObject("select min(data_source_id) from financial.data_source where business_id=? and source_type='HELD_CARD'",Long.class,business);
        for(String type:List.of("held-card:transaction:%","held-card:bill:%")) {
            long record=jdbc.queryForObject("select min(source_record_id) from financial.source_record where data_source_id=? and external_record_id like ?",Long.class,cardSource,type);
            rejectCardMutation(business,store,()->jdbc.update("delete from financial.held_card_evidence_revision where source_record_id=?",record));
            rejectCardMutation(business,store,()->jdbc.update("update financial.held_card_evidence_revision set projection=jsonb_set(projection,cast(? as text[]), '999999999'::jsonb) where source_record_id=?",type.contains("transaction")?"{amount}":"{totalAmount}",record));
            rejectCardMutation(business,store,()->jdbc.update("update financial.held_card_evidence_revision set projection=jsonb_set(projection,'{status}','\"CONFLICTING\"'::jsonb) where source_record_id=?",record));
            rejectCardMutation(business,store,()-> {
                long extra=jdbc.queryForObject("""
                    insert into financial.source_record(data_source_id,business_id,store_id,external_record_id,record_type,occurred_at,received_at,record_status,created_at,updated_at)
                    select data_source_id,business_id,store_id,external_record_id||':extra',record_type,occurred_at,now(),'RECEIVED',now(),now()
                    from financial.source_record where source_record_id=? returning source_record_id
                    """,Long.class,record);
                jdbc.update("""
                    insert into financial.held_card_evidence_revision(data_source_id,source_record_id,sync_job_id,projection,projection_hash,observed_at)
                    select data_source_id,?,sync_job_id,projection,projection_hash,now() from financial.held_card_evidence_revision where source_record_id=?
                    """,extra,record);
            });
        }
        rejectCardMutation(business,store,()->jdbc.update("update financial.held_card_link set manifest_hash=repeat('0',64) where data_source_id=?",cardSource));
        rejectCardMutation(business,store,()->jdbc.update("update financial.data_source set seed_version='2.2.20260923' where data_source_id=?",cardSource));
        rejectCardMutation(business,store,()->jdbc.update("update financial.data_source set store_id=store_id+1 where data_source_id=?",cardSource));
        rejectCardMutation(business,store,()->jdbc.update("update financial.data_source set connection_status='DISCONNECTED' where data_source_id=?",cardSource));
        var bill=evidence.read(new TwinScope(business,store),Instant.now()).cardBills().stream().filter(BaselineEvidence.CardBill::paymentVerified).findFirst().orElseThrow();
        rejectCardMutation(business,store,()->jdbc.update("update financial.cash_flow_event set amount=amount+1 where public_id=?",bill.bankPaymentKey()));
        if(publicInitial) {
            rejectCardMutation(business,store,()->jdbc.update("""
                update financial.sync_job set stage_progress=jsonb_set(stage_progress,'{slices}',
                  (select jsonb_agg(case when s->>'externalAccountId'='held-card:transactions'
                   then s||'{"complete":false,"failure":{"errorCode":"EXTERNAL_PROVIDER_UNAVAILABLE","retryable":true}}'::jsonb else s end)
                   from jsonb_array_elements(stage_progress->'slices') s)) where data_source_id=? and status='SUCCEEDED'
                """,cardSource));
            rejectCardMutation(business,store,()->jdbc.update("update financial.sync_job set status='FAILED' where data_source_id=?",cardSource));
            rejectCardMutation(business,store,()->jdbc.update("update financial.sync_job set attempt_no=0 where data_source_id=?",cardSource));
            rejectCardMutation(business,store,()->jdbc.update("""
                update financial.sync_job set stage_progress=jsonb_set(stage_progress,'{slices}',
                  (select jsonb_agg(case when s->>'externalAccountId'='held-card:seed-coverage'
                   then jsonb_set(s,'{requestedTo}','"2026-08-31"'::jsonb) else s end)
                   from jsonb_array_elements(stage_progress->'slices') s)) where data_source_id=? and status='SUCCEEDED'
                """,cardSource));
        }
        assertThat(evidence.read(new TwinScope(business,store),Instant.now()).cardComplete()).isTrue();
    }

    private void rejectCardMutation(long business,long store,Runnable mutation) {
        transaction.executeWithoutResult(status->{
            mutation.run();
            assertThat(evidence.read(new TwinScope(business,store),Instant.now()).cardComplete()).isFalse();
            status.setRollbackOnly();
        });
    }

    @Test void allVerifiedStartingCashAccountsRequireExactDocumentedSourceCoverage() {
        long business=984011,store=984012;
        long operating=source(business,store,"2.1.0");collect(business,store,operating);
        collect(business,store,source(business,store,"2.1.0",1));
        var scope=new TwinScope(business,store);
        var cash=new com.ssafy.apseogage.financial.twin.infrastructure.CashBalanceReader(org.springframework.jdbc.core.simple.JdbcClient.create(jdbc));
        long original=cash.read(scope).total();
        assertThat(evidence.read(scope,Instant.now()).bankComplete()).isTrue();
        for(String kind:List.of("EXTRA","SHARED","REAL","OTHER_VERSION","DUPLICATE_REF"))transaction.executeWithoutResult(status->{
            long extra=source(business,store,"OTHER_VERSION".equals(kind)?"2.0.0":"2.1.0");
            if(kind.equals("REAL"))jdbc.update("update financial.data_source set provider='SSAFY',is_mock=false where data_source_id=?",extra);
            jdbc.update("""
                insert into financial.financial_account(business_id,store_id,data_source_id,external_account_id,bank_code,bank_name,
                  current_balance,is_primary,created_at,updated_at,verification_status)
                values (?,?,?,?,'004','test',12345,false,now(),now(),'VERIFIED')
                """,business,kind.equals("SHARED")?null:store,extra,kind.equals("DUPLICATE_REF")?"cafe-operating":"uncovered-"+kind);
            assertThat(cash.read(scope).total()).isEqualTo(original+12345);
            assertThat(evidence.read(scope,Instant.now()).bankComplete()).as(kind).isFalse();
            status.setRollbackOnly();
        });
        // A source-version mismatch on an otherwise identical, populated account also blocks.
        transaction.executeWithoutResult(status->{
            jdbc.update("update financial.data_source set seed_version='2.0.0' where data_source_id=?",operating);
            assertThat(evidence.read(scope,Instant.now()).bankComplete()).isFalse();status.setRollbackOnly();
        });
        assertThat(cash.read(scope).total()).isEqualTo(original);
        assertThat(evidence.read(scope,Instant.now()).bankComplete()).isTrue();
    }

    @Test void additionalHeldCardSourcesCannotHideBehindProviderStatusOrMissingRows() {
        long business=984021,store=984022;
        collect(business,store,source(business,store,"2.1.0"));
        collect(business,store,source(business,store,"2.1.0",1));
        var context=new InternalContext(1,business,store,"gateway-api");
        for(var candidate:selections.list(context).cards()) {
            var linked=connections.connect(context,candidate.selectionToken(),UUID.randomUUID().toString(),null);
            collect(business,store,jdbc.queryForObject("select data_source_id from financial.data_source where public_id=?",Long.class,linked.dataSourceId()));
        }
        assertThat(evidence.read(new TwinScope(business,store),Instant.now()).cardComplete()).isTrue();
        for(String kind:List.of("MOCK","REAL","DISCONNECTED","SHARED"))rejectCardMutation(business,store,()->{
            jdbc.update("""
                insert into financial.data_source(business_id,store_id,source_type,connection_status,provider,is_mock,seed_version,
                  public_id,provides_item_level_sales,created_at,updated_at)
                values (?,?,'HELD_CARD',?,?,?,?,?,false,now(),now())
                """,business,kind.equals("SHARED")?null:store,kind.equals("DISCONNECTED")?"DISCONNECTED":"CONNECTED",
                kind.equals("REAL")?"SSAFY":"MOCK",!kind.equals("REAL"),"2.1.0",PublicId.generate(PublicId.Prefix.DATA_SOURCE).value());
        });
    }

    @Test void modifiedNormalizedRowsDoNotQualifyAsKnownAvailableHistory() {
        long business=982051,store=982052;
        long source=source(business,store,"2.1.0");
        collect(business,store,source);
        // Isolated negative setup: discard this test's prior declaration and corrupt one stored normalized value.
        jdbc.update("delete from financial.baseline_source_document where business_id=? and data_source_id=?",business,source);
        jdbc.update("update financial.cash_flow_event set amount=amount+1 where business_id=? and cash_flow_event_id=(select min(cash_flow_event_id) from financial.cash_flow_event where business_id=?)",business,business);
        collect(business,store,source,CollectionRange.initial(LocalDate.of(2026,9,1)));
        assertThat(jdbc.queryForObject("select connection_status from financial.data_source where data_source_id=?",String.class,source)).isEqualTo("PARTIAL");
        assertThat(jdbc.queryForObject("select count(*) from financial.baseline_source_document where data_source_id=?",Integer.class,source)).isZero();
        // 검증 실패 — 시드 기간으로 덮지 않는다. 부분 수집이 당긴 요청 시작이 그대로다.
        assertThat(jdbc.queryForObject("select collection_start_at from financial.data_source where data_source_id=?",Instant.class,source))
            .isEqualTo(LocalDate.of(2023,9,1).atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant());
    }

    private long source(long business,long store,String version) {
        return source(business,store,version,0);
    }
    private long source(long business,long store,String version,int accountIndex) {
        String id=PublicId.generate(PublicId.Prefix.DATA_SOURCE).value();
        long source=jdbc.queryForObject("""
            INSERT INTO financial.data_source(business_id,store_id,source_type,connection_status,provider,
              is_mock,seed_version,public_id,provides_item_level_sales,created_at,updated_at)
            VALUES (?,?,'BANK_ACCOUNT','CONNECTED','MOCK',true,?,?,false,now(),now()) RETURNING data_source_id
            """,Long.class,business,store,version,id);
        var account=seeds.forBusiness(business).accounts().get(accountIndex);
        String identity=com.ssafy.apseogage.financial.integration.domain.AccountIdentity.of(
                account.provider(),account.bankCode(),account.account().externalAccountId());
        jdbc.update("""
            INSERT INTO financial.account_verification
              (business_id,data_source_id,public_id,requested_by_user_id,bank_code,account_number_masked,
               verification_method,verification_status,attempt_count,max_attempts,requested_at,expires_at,
               verified_at,used_at,created_at,updated_at,account_identity_hash,provider,adapter_mode)
            VALUES (?,?,?,1,?,'***1234','ONE_WON','VERIFIED',1,3,now(),now()+interval '1 hour',
               now(),now(),now(),now(),?,'MOCK','MOCK')
            """,business,source,PublicId.generate(PublicId.Prefix.ACCOUNT_VERIFICATION).value(),account.bankCode(),identity);
        return source;
    }
    private void collect(long business,long store,long source) {
        collect(business,store,source,new CollectionRange(LocalDate.of(2024,9,1),LocalDate.of(2026,8,31)));
    }
    private void collect(long business,long store,long source,CollectionRange range) {
        var job=SyncJobWriteEntity.queued(PublicId.generate(PublicId.Prefix.JOB).value(),business,source,store,
                SyncType.INITIAL,SyncTrigger.USER,new OperationScope("INITIAL_SYNC:ds_"+source),UUID.randomUUID().toString(),
                SyncRequestHash.of(SyncType.INITIAL,List.of(PublicId.generate(PublicId.Prefix.DATA_SOURCE))),"req-source-document",
                range,Instant.now());
        String id=transaction.execute(status->jobs.save(job)).publicId();
        assertThat(worker.tryRun(id,business,"source-evidence-test")).isTrue();
        assertThat(jdbc.queryForObject("SELECT status FROM financial.sync_job WHERE public_id=?",String.class,id)).isEqualTo("SUCCEEDED");
    }
}
