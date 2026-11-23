package com.ssafy.apseogage.financial.importfile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;
import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.event.*;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.datasource.application.ConnectableLoanView;
import com.ssafy.apseogage.financial.datasource.application.DataSourceQueryService;
import com.ssafy.apseogage.financial.importfile.application.*;
import com.ssafy.apseogage.financial.importfile.domain.ImportObjectStorage;
import com.ssafy.apseogage.financial.importfile.domain.ImportViews.Acceptance;
import com.ssafy.apseogage.financial.integration.infrastructure.seed.DemoSeedRouting;
import com.ssafy.apseogage.financial.sync.application.SyncJobWorker;
import com.ssafy.apseogage.financial.sync.domain.*;
import com.ssafy.apseogage.financial.sync.infrastructure.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 시연 가게 POS·정산 불러오기 — 실제 가져오기 파이프라인·DB 경로 (Spec 2026-09-25-demo-connect-flow).
 *
 * <p>식당 시드(2.2.20260925)를 라우팅한 사업장만 쓴다. 픽스처는 한 벌을 나눠 쓰고, 이 클래스만의
 * 컨텍스트라 끝나면 닫는다 — 캐시에 남겨도 재사용할 곳이 없고 테스트 JVM 힙만 차지한다.
 */
@SpringBootTest(properties={"DEMO_SEED_BUSINESS_IDS=925501,925511,925521,925531,925541",
        "DEMO_SEED_DIRECTORY=../../infra/seed/2.2.20260925","DEMO_SEED_VERSION=2.2.20260925"})
@ActiveProfiles("test")
@Import({PostgresTestSupport.class,RedisTestSupport.class})
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
class DemoSeedImportTest {
    /** {@code python generate_seed_200.pos_csv(2.2.20260925)} 출력의 sha256. */
    static final String PYTHON_POS_CSV_SHA256="27eaa1160ebf84ef9251a5fb8700b456429c00958a7a2c107c1aeeac0862f699";
    @Autowired DemoSeedImportService service;
    @Autowired DeliveryImportService imports;
    @Autowired DeliveryImportWorker importer;
    @Autowired DemoSeedRouting routing;
    @Autowired DataSourceQueryService queries;
    @Autowired SyncJobWorker worker;
    @Autowired SyncJobWriteRepository jobs;
    @Autowired TransactionTemplate transaction;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean ImportObjectStorage storage;
    final Map<String,byte[]> objects=new HashMap<>();

    @BeforeEach void storage() {
        when(storage.put(any(),anyString())).thenAnswer(c->{objects.put(c.getArgument(1),c.getArgument(0));return c.getArgument(1);});
        when(storage.read(anyString())).thenAnswer(c->objects.get(c.getArgument(0)));
    }

    @Test void settlementsWaitForBankCollectionThenApplyOnceAndReturnTheSameJob() {
        long business=925501,store=925502;
        var context=new InternalContext(1,business,store,"gateway-api");
        assertThatThrownBy(()->service.importSettlements(context,UUID.randomUUID().toString(),"req-before-bank"))
            .isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.errorCode()).isEqualTo(ErrorCode.SEED_SOURCE_NOT_COLLECTED));
        assertThat(jdbc.queryForObject("select count(*) from financial.import_file where business_id=?",Integer.class,business)).isZero();

        collect(business,store,source(business,store));
        String key=UUID.randomUUID().toString();
        var first=service.importSettlements(context,key,"req-settlement");
        assertThat(first.replay()).isFalse();
        assertThat(first.status()).isEqualTo("QUEUED");
        String importId=process(business,store,first);
        assertThat(imports.result(context,importId).status()).isEqualTo("SUCCEEDED");
        int settlements=routing.require(business).fixture().settlements().size();
        assertThat(imports.result(context,importId).createdEvents()).isEqualTo(settlements);
        assertThat(imports.result(context,importId).provenance().kind()).isEqualTo("TEST_FIXTURE");

        var sameKey=service.importSettlements(context,key,"req-settlement-retry");
        var newKey=service.importSettlements(context,UUID.randomUUID().toString(),"req-settlement-again");
        assertThat(List.of(sameKey,newKey)).allSatisfy(again->{
            assertThat(again.jobId()).isEqualTo(first.jobId());
            assertThat(again.replay()).isTrue();
            assertThat(again.status()).isEqualTo("SUCCEEDED");
        });
        assertThat(jdbc.queryForObject("select count(*) from financial.import_file where business_id=?",Integer.class,business)).isOne();
        assertThat(jdbc.queryForObject("select count(*) from financial.settlement_expectation where business_id=?",Integer.class,business)).isEqualTo(settlements);
    }

    /** 잘못된 수집 시도로 FAILED 가 된 시드 정산 소스는 다시 가져오면 복구된다. 사용자가 끊은 소스는 거절한다 (Spec 2026-09-25-demo-rehearsal-fixes §4). */
    @Test void failedSeedSettlementSourceRecoversOnImportButDisconnectedStaysRejected() {
        long business=925531,store=925532;
        var context=new InternalContext(1,business,store,"gateway-api");
        collect(business,store,source(business,store));
        long failed=settlementSource(business,store,"FAILED");
        String importId=process(business,store,service.importSettlements(context,UUID.randomUUID().toString(),"req-failed-source"));
        assertThat(imports.result(context,importId).status()).isEqualTo("SUCCEEDED");
        assertThat(jdbc.queryForObject("select data_source_id from financial.import_file where public_id=?",Long.class,importId)).isEqualTo(failed);
        var recovered=jdbc.queryForMap("select connection_status,last_error_code,last_error_message,last_success_at from financial.data_source where data_source_id=?",failed);
        assertThat(recovered.get("connection_status")).isEqualTo("CONNECTED");
        assertThat(recovered.get("last_error_code")).isNull();
        assertThat(recovered.get("last_error_message")).isNull();
        assertThat(recovered.get("last_success_at")).isNotNull();

        long other=925541,otherStore=925542;
        var otherContext=new InternalContext(1,other,otherStore,"gateway-api");
        collect(other,otherStore,source(other,otherStore));
        long disconnected=settlementSource(other,otherStore,"DISCONNECTED");
        String rejected=process(other,otherStore,service.importSettlements(otherContext,UUID.randomUUID().toString(),"req-disconnected-source"));
        assertThat(imports.result(otherContext,rejected).status()).isEqualTo("FAILED");
        var untouched=jdbc.queryForMap("select connection_status,last_success_at from financial.data_source where data_source_id=?",disconnected);
        assertThat(untouched.get("connection_status")).isEqualTo("DISCONNECTED");
        assertThat(untouched.get("last_success_at")).isNull();
        assertThat(jdbc.queryForObject("select count(*) from financial.settlement_expectation where business_id=?",Integer.class,other)).isZero();
    }

    @Test void posUploadsThePythonExportBytesAndReapplyingReturnsTheSameJob() throws Exception {
        long business=925511,store=925512;
        var context=new InternalContext(1,business,store,"gateway-api");
        var first=service.importPos(context,UUID.randomUUID().toString(),"req-pos");
        assertThat(first.replay()).isFalse();
        var file=jdbc.queryForMap("select file_hash,original_file_name,provenance_kind,dataset_version,manifest_hash from financial.import_file where business_id=?",business);
        assertThat(file.get("file_hash")).isEqualTo(PYTHON_POS_CSV_SHA256);
        assertThat(sha256(objects.values().iterator().next())).isEqualTo(PYTHON_POS_CSV_SHA256);
        assertThat(file.get("original_file_name")).isEqualTo("pos-sales.csv");
        assertThat(file.get("provenance_kind")).isEqualTo("TEST_FIXTURE");
        assertThat(file.get("dataset_version")).isEqualTo("2.2.20260925");
        assertThat(file.get("manifest_hash")).isEqualTo(routing.importSources(business).orElseThrow().manifestHash());
        String importId=process(business,store,first);
        assertThat(imports.result(context,importId).status()).isEqualTo("SUCCEEDED");
        int rows=routing.require(business).fixture().posRows().size();
        assertThat(jdbc.queryForObject("select count(*) from financial.pos_daily_sales where business_id=?",Integer.class,business)).isEqualTo(rows);

        var again=service.importPos(context,UUID.randomUUID().toString(),"req-pos-again");
        assertThat(again.jobId()).isEqualTo(first.jobId());
        assertThat(again.replay()).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from financial.sync_job where business_id=? and job_type='IMPORT'",Integer.class,business)).isOne();
        assertThat(jdbc.queryForObject("select count(*) from financial.pos_daily_sales where business_id=?",Integer.class,business)).isEqualTo(rows);
    }

    @Test void businessesWithoutSeedRouteOrStoreScopeAreRejectedBeforeAnyWrite() {
        long business=925601;
        var context=new InternalContext(1,business,business+1,"gateway-api");
        for(var call:List.<Runnable>of(()->service.importPos(context,UUID.randomUUID().toString(),"req"),
                ()->service.importSettlements(context,UUID.randomUUID().toString(),"req")))
            assertThatThrownBy(call::run).isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.errorCode()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));
        assertThatThrownBy(()->service.importPos(new InternalContext(1,925511,null,"gateway-api"),UUID.randomUUID().toString(),"req"))
            .isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.errorCode()).isEqualTo(ErrorCode.UNAUTHORIZED));
        assertThat(jdbc.queryForObject("select count(*) from financial.import_file where business_id=?",Integer.class,business)).isZero();
        verify(storage,never()).put(any(),anyString());
    }

    @Test void statusReportsOnlyTheConfiguredRouteWithoutTouchingData() {
        var routed=service.status(new InternalContext(1,925501,925502L,"gateway-api"));
        assertThat(routed.enabled()).isTrue();
        assertThat(routed.seedVersion()).isEqualTo("2.2.20260925");
        var plain=service.status(new InternalContext(1,925601,925602L,"gateway-api"));
        assertThat(plain.enabled()).isFalse();
        assertThat(plain.seedVersion()).isNull();
        assertThatThrownBy(()->service.status(new InternalContext(0,925501,null,"gateway-api")))
            .isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.errorCode()).isEqualTo(ErrorCode.UNAUTHORIZED));
        verifyNoInteractions(storage);
    }

    @Test void connectableLoansAreSeedOnlyAndMarkedConnectedByAnActiveLoanSource() {
        long business=925521,store=925522;
        var declared=routing.require(business).fixture().loanAccounts();
        assertThat(declared).isNotEmpty();
        var loans=queries.connectableLoans(business);
        assertThat(loans).extracting(ConnectableLoanView::loanId).containsExactlyElementsOf(declared.stream().map(l->l.externalLoanId()).toList());
        assertThat(loans).extracting(ConnectableLoanView::outstandingBalance).containsExactlyElementsOf(declared.stream().map(l->l.openingOutstanding()).toList());
        assertThat(loans).noneMatch(ConnectableLoanView::connected);
        long loan=loanSource(business,store,"DISCONNECTED");
        assertThat(queries.connectableLoans(business)).noneMatch(ConnectableLoanView::connected);
        jdbc.update("update financial.data_source set connection_status='CONNECTED' where data_source_id=?",loan);
        assertThat(queries.connectableLoans(business)).isNotEmpty().allMatch(ConnectableLoanView::connected);
        assertThat(queries.connectableLoans(925601)).isEmpty();
    }

    private String process(long business,long store,Acceptance accepted) {
        String importId=jdbc.queryForObject("select f.public_id from financial.import_file f join financial.sync_job j on j.import_file_id=f.import_file_id where j.public_id=?",String.class,accepted.jobId());
        importer.process(new EventEnvelope(jdbc.queryForObject("select import_event_id from financial.sync_job where public_id=?",UUID.class,accepted.jobId()),
            Topics.FINANCIAL_SYNC_REQUESTED,1,Instant.now(),business,Map.of("jobId",accepted.jobId(),"jobType","IMPORT","importId",importId,"storeId",store)));
        return importId;
    }
    private long loanSource(long business,long store,String status) {
        return jdbc.queryForObject("""
            INSERT INTO financial.data_source(business_id,store_id,source_type,connection_status,provider,
              is_mock,seed_version,public_id,provides_item_level_sales,created_at,updated_at)
            VALUES (?,?,'LOAN',?,'MOCK',true,'2.2.20260925',?,false,now(),now()) RETURNING data_source_id
            """,Long.class,business,store,status,PublicId.generate(PublicId.Prefix.DATA_SOURCE).value());
    }
    private long settlementSource(long business,long store,String status) {
        return jdbc.queryForObject("""
            INSERT INTO financial.data_source(business_id,store_id,source_type,connection_status,provider,
              is_mock,seed_version,public_id,provides_item_level_sales,last_error_code,last_error_message,created_at,updated_at)
            VALUES (?,?,'DELIVERY_SETTLEMENT',?,'MOCK',true,'2.2.20260925',?,false,'INTERNAL_ERROR','수집 실패',now(),now()) RETURNING data_source_id
            """,Long.class,business,store,status,PublicId.generate(PublicId.Prefix.DATA_SOURCE).value());
    }
    private long source(long business,long store) {
        long source=jdbc.queryForObject("""
            INSERT INTO financial.data_source(business_id,store_id,source_type,connection_status,provider,
              is_mock,seed_version,public_id,provides_item_level_sales,created_at,updated_at)
            VALUES (?,?,'BANK_ACCOUNT','CONNECTED','MOCK',true,'2.2.20260925',?,false,now(),now()) RETURNING data_source_id
            """,Long.class,business,store,PublicId.generate(PublicId.Prefix.DATA_SOURCE).value());
        var account=routing.require(business).forBusiness(business).accounts().getFirst();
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
        var fixture=routing.require(business).fixture();
        var job=SyncJobWriteEntity.queued(PublicId.generate(PublicId.Prefix.JOB).value(),business,source,store,
                SyncType.INITIAL,SyncTrigger.USER,new OperationScope("INITIAL_SYNC:ds_"+source),UUID.randomUUID().toString(),
                SyncRequestHash.of(SyncType.INITIAL,List.of(PublicId.generate(PublicId.Prefix.DATA_SOURCE))),"req-demo-seed-bank",
                new CollectionRange(fixture.periodStart(),fixture.periodEnd()),Instant.now());
        String id=transaction.execute(status->jobs.save(job)).publicId();
        assertThat(worker.tryRun(id,business,"demo-seed-import-test")).isTrue();
        assertThat(jdbc.queryForObject("SELECT status FROM financial.sync_job WHERE public_id=?",String.class,id)).isEqualTo("SUCCEEDED");
        assertThat(jdbc.queryForObject("select count(*) from financial.baseline_source_document where data_source_id=?",Integer.class,source)).isOne();
    }
    private static String sha256(byte[] content) throws Exception {
        return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(content));
    }
}
