package com.ssafy.apseogage.financial.importfile;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.common.error.*;
import com.ssafy.apseogage.financial.common.event.*;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.importfile.application.*;
import com.ssafy.apseogage.financial.importfile.domain.*;
import com.ssafy.apseogage.financial.importfile.domain.ImportViews.Validation;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import com.ssafy.apseogage.financial.settlement.infrastructure.JdbcPosImportRepository;

@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class PosFileImportTransactionTest {
    @Autowired DeliveryImportService service;
    @Autowired DeliveryImportWorker worker;
    @Autowired PosStandardImportService legacy;
    @Autowired JdbcTemplate jdbc;
    @Autowired com.ssafy.apseogage.financial.sync.infrastructure.SyncJobWriteRepository collectionJobs;
    @Autowired org.springframework.transaction.support.TransactionTemplate transaction;
    @Autowired com.ssafy.apseogage.financial.twin.application.TwinVersionWriter twinWriter;
    @Autowired com.ssafy.apseogage.financial.twin.infrastructure.TwinBaselineRepository baselines;
    @MockitoBean ImportObjectStorage storage;
    @MockitoSpyBean JdbcPosImportRepository posRepository;
    private static final java.util.concurrent.atomic.AtomicLong IDS=new java.util.concurrent.atomic.AtomicLong(241000);
    private static final String HEADER="salesDate,paymentMethod,grossSalesAmount,orderCount,storeCode\n";
    private static final String ROW="2026-09-01,CARD,1200,3,\n";
    InternalContext context;
    @BeforeEach void setup() {
        context=new InternalContext(241,IDS.incrementAndGet(),241L,"gateway-api");
        Map<String,byte[]> objects=new ConcurrentHashMap<>();
        when(storage.put(any(),anyString())).thenAnswer(call -> { objects.put(call.getArgument(1),((byte[])call.getArgument(0)).clone()); return call.getArgument(1); });
        when(storage.read(anyString())).thenAnswer(call -> objects.get(call.getArgument(0)));
    }
    @Test void publicPosStoresOriginalAndPeriodWithoutConnectingProviderOrCreatingCash() {
        var validation=validate(HEADER+ROW);
        assertThat(validation.importType()).isEqualTo("POS_STANDARD");
        assertThat(validation.validRows()).isEqualTo(1);
        String job=accept(validation,"ABORT_ALL");
        worker.process(event(job)); worker.process(event(job));
        var result=service.result(context,importId(job));
        assertThat(result.status()).isEqualTo("SUCCEEDED");
        assertThat(result.appliedRows()).isEqualTo(1);
        assertThat(result.periodFrom()).isEqualTo(LocalDate.of(2026,9,1));
        assertThat(result.periodTo()).isEqualTo(result.periodFrom());
        assertThat(result.createdEvents()).isZero();
        assertThat(result.cashFlowStatus()).isEqualTo("NOT_APPLIED");
        assertThat(count("cash_flow_event")).isZero();
        assertThat(jdbc.queryForObject("select connection_status from financial.data_source where business_id=?",String.class,context.businessId())).isEqualTo("DISCONNECTED");
        assertThat(jdbc.queryForObject("select last_success_at from financial.data_source where business_id=?",java.time.Instant.class,context.businessId())).isNotNull();
        assertThat(jdbc.queryForObject("select payload_hash from financial.source_record where business_id=?",String.class,context.businessId())).isEqualTo(ImportDigest.bytes(ROW.stripTrailing().getBytes(StandardCharsets.UTF_8)));
    }
    @Test void fixtureOriginCannotSwitchOnReplayOrDisguiseIdenticalRowsAsUserFile() {
        var provenance="{\"kind\":\"TEST_FIXTURE\",\"datasetVersion\":\"pos-v1\",\"manifestHash\":\""+"a".repeat(64)+"\"}";
        var first=service.validate(context,"fixture.csv",(HEADER+ROW).getBytes(StandardCharsets.UTF_8),"POS_STANDARD","POS_STANDARD",provenance);
        assertThat(first.provenance().kind()).isEqualTo("TEST_FIXTURE");
        code(()->validate(HEADER+ROW),ErrorCode.DUPLICATE_IMPORT);
        String job=accept(first,"ABORT_ALL");worker.process(event(job));
        assertThat(service.result(context,importId(job)).provenance().datasetVersion()).isEqualTo("pos-v1");
        code(()->validate(HEADER+"\n"+ROW),ErrorCode.DUPLICATE_IMPORT);
        var sameOrigin=service.validate(context,"fixture-again.csv",(HEADER+"\n"+ROW).getBytes(StandardCharsets.UTF_8),"POS_STANDARD","POS_STANDARD",provenance);
        String replay=accept(sameOrigin,"ABORT_ALL");worker.process(event(replay));
        assertThat(service.result(context,importId(replay)).duplicatedRows()).isEqualTo(1);
        assertThat(count("pos_daily_sales")).isEqualTo(1);
        assertThat(jdbc.queryForObject("select sum(net_sales_amount) from financial.pos_daily_sales where business_id=?",Long.class,context.businessId())).isEqualTo(1200);
    }
    @Test void laterUserImportsDoNotRelabelFrozenTestBasedTwinAndNewVersionRetainsBothOrigins() {
        var provenance="{\"kind\":\"TEST_FIXTURE\",\"datasetVersion\":\"pos-v1\",\"manifestHash\":\""+"a".repeat(64)+"\"}";
        var first=service.validate(context,"fixture.csv",(HEADER+ROW).getBytes(StandardCharsets.UTF_8),"POS_STANDARD","POS_STANDARD",provenance);
        var job=accept(first,"ABORT_ALL");worker.process(event(job));
        var scope=new com.ssafy.apseogage.financial.twin.domain.TwinScope(context.businessId(),context.storeId());
        var firstVersion=twinWriter.create(scope,"USER_CORRECTION");
        var before=baselines.find(firstVersion.twinVersionId()).orElseThrow();
        assertThat(before.forecastBasis().dataProvenance().kinds()).containsExactly("TEST_FIXTURE");
        var userJob=accept(validate(HEADER+ROW.replace("2026-09-01","2026-09-02")),"ABORT_ALL");worker.process(event(userJob));
        var secondVersion=twinWriter.create(scope,"USER_CORRECTION");
        assertThat(secondVersion.versionNo()).isEqualTo(firstVersion.versionNo()+1);
        assertThat(baselines.find(firstVersion.twinVersionId()).orElseThrow()).isEqualTo(before);
        var current=baselines.find(secondVersion.twinVersionId()).orElseThrow();
        assertThat(current.forecastBasis().dataProvenance().kinds()).containsExactly("TEST_FIXTURE","USER_FILE");
        assertThat(current.forecastBasis().dataProvenance().testDataBased()).isTrue();
    }
    @Test void errorsPreserveRowsAndPoliciesAndReportUnknownColumns() {
        var validation=validate(HEADER.stripTrailing()+",memo\n"+ROW.stripTrailing()+",keep\n2026-09-02,CARD,2000,4,merchant,keep\n2026-09-03,CARD,2000,-1,,keep\n");
        assertThat(validation.totalRows()).isEqualTo(3);
        assertThat(validation.validRows()).isEqualTo(1);
        assertThat(validation.errorRows()).isEqualTo(2);
        assertThat(validation.columnCheck().unknownColumns()).containsExactly("memo");
        code(() -> accept(validation,"ABORT_ALL"),ErrorCode.IMPORT_HAS_ERROR_ROWS);
        String job=accept(validation,"SKIP_ERROR_ROWS"); worker.process(event(job));
        assertThat(service.result(context,importId(job)).skippedRows()).isEqualTo(2);
        assertThat(count("pos_daily_sales")).isEqualTo(1);
    }
    @Test void duplicateAndChangedValuesAcrossSourcesAreReconciledBeforeAcceptance() {
        seedLegacy();
        var identical=validate(HEADER+ROW);
        assertThat(identical.duplicateCheck().duplicatedRows()).isEqualTo(1);
        String job=accept(identical,"ABORT_ALL"); worker.process(event(job));
        assertThat(service.result(context,importId(job)).duplicatedRows()).isEqualTo(1);
        assertThat(service.result(context,importId(job)).appliedRows()).isZero();
        var conflict=validate(HEADER+ROW.replace("1200","1300")+"2026-09-02,CARD,3000,4,\n");
        assertThat(conflict.validRows()).isEqualTo(1); assertThat(conflict.errorRows()).isEqualTo(1);
        String second=accept(conflict,"SKIP_ERROR_ROWS"); worker.process(event(second));
        assertThat(service.result(context,importId(second)).skippedRows()).isEqualTo(1);
        assertThat(count("pos_daily_sales")).isEqualTo(2);
    }
    @Test void changedDatabaseAfterValidationFailsAtomicallyEvenUnderSkipPolicy() {
        var validation=validate(HEADER+"2026-09-02,CARD,3000,4,\n"+ROW.replace("1200","1300"));
        String job=accept(validation,"SKIP_ERROR_ROWS"); seedLegacy(); worker.process(event(job));
        assertThat(service.job(context,job).job().status()).isEqualTo("FAILED");
        assertThat(service.job(context,job).job().retryable()).isFalse();
        assertThat(count("pos_daily_sales")).isEqualTo(1);
        assertThat(count("source_record")).isEqualTo(1);
    }
    @Test void tamperedOriginalFailsAndStorageFailureAllowsChildRetry() {
        String job=accept(validate(HEADER+ROW),"ABORT_ALL");
        doThrow(new BusinessException(ErrorCode.SERVICE_UNAVAILABLE)).when(storage).read(anyString());
        worker.process(event(job));
        assertThat(service.job(context,job).job().retryable()).isTrue();
        String child=service.retry(context,job,key(),"retry").job().jobId();
        doReturn((HEADER+ROW+"\n").getBytes(StandardCharsets.UTF_8)).when(storage).read(anyString());
        worker.process(event(child));
        assertThat(service.job(context,child).job().error().code()).isEqualTo("VALIDATION_ERROR");
        assertThat(count("pos_daily_sales")).isZero();
    }
    @Test void fileErrorsHaveDetailsAndLimitsApplyBeforeStorage() {
        assertThatThrownBy(() -> validate("salesDate,unknown\n2026-09-01,x\n")).isInstanceOfSatisfying(BusinessException.class,e -> { assertThat(e.errorCode()).isEqualTo(ErrorCode.FILE_COLUMN_MISSING); assertThat(e.details()).isNotEmpty(); });
        code(() -> validate(HEADER),ErrorCode.IMPORT_NO_VALID_ROWS);
        code(() -> service.validate(context,"a.csv",new byte[]{(byte)0xc3,0x28},"POS_STANDARD","POS_STANDARD"),ErrorCode.UNSUPPORTED_FILE_TYPE);
        code(() -> validate(HEADER+ROW.repeat(10001)),ErrorCode.FILE_TOO_LARGE);
        code(() -> service.validate(context,"a.csv",new byte[ImportObjectStorage.MAX_BYTES+1],"POS_STANDARD","POS_STANDARD"),ErrorCode.FILE_TOO_LARGE);
        verify(storage,never()).put(any(),anyString());
    }
    @Test void tenThousandRowsPersistWithinThirtySeconds() {
        var text=new StringBuilder(HEADER);
        for(int i=0;i<10000;i++) text.append(LocalDate.of(1990,1,1).plusDays(i)).append(",CARD,1200,3,\n");
        long start=System.nanoTime();
        String job=accept(validate(text.toString()),"ABORT_ALL"); worker.process(event(job));
        assertThat(service.job(context,job).job().status()).isEqualTo("SUCCEEDED");
        assertThat(count("pos_daily_sales")).isEqualTo(10000);
        long elapsed=TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start);
        System.out.println("POS 10000 rows validation+acceptance+worker elapsed_ms="+elapsed);
        assertThat(elapsed).isLessThan(30000);
    }
    @RepeatedTest(5) void simultaneousFilesReconcileNewlySavedIdenticalRows() throws Exception {
        String one=accept(validate(HEADER+ROW),"ABORT_ALL");
        String two=accept(validate(HEADER+"\n"+ROW),"ABORT_ALL");
        var bothReading=new CyclicBarrier(2);
        var contentByLocation=Map.of(
            jdbc.queryForObject("select storage_location from financial.import_file where public_id=?",String.class,importId(one)),(HEADER+ROW).getBytes(StandardCharsets.UTF_8),
            jdbc.queryForObject("select storage_location from financial.import_file where public_id=?",String.class,importId(two)),(HEADER+"\n"+ROW).getBytes(StandardCharsets.UTF_8));
        doAnswer(call -> {
            assertThat(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive())
                .as("Original object I/O must stay outside the DB transaction").isFalse();
            bothReading.await(10,TimeUnit.SECONDS);
            return contentByLocation.get(call.getArgument(0,String.class));
        }).when(storage).read(anyString());
        try(var pool=Executors.newFixedThreadPool(2)) {
            var first=pool.submit(() -> worker.process(event(one)));
            var second=pool.submit(() -> worker.process(event(two)));
            first.get(20,TimeUnit.SECONDS); second.get(20,TimeUnit.SECONDS);
        }
        var first=service.result(context,importId(one)); var second=service.result(context,importId(two));
        assertThat(first.status()).isEqualTo("SUCCEEDED"); assertThat(second.status()).isEqualTo("SUCCEEDED");
        assertThat(first.appliedRows()+second.appliedRows()).isEqualTo(1);
        assertThat(first.duplicatedRows()+second.duplicatedRows()).isEqualTo(1);
        assertThat(count("pos_daily_sales")).isEqualTo(1); assertThat(count("source_record")).isEqualTo(1);
    }
    @Test void differentFilesOnTheSameSourceMayPrepareConcurrently() {
        String one=accept(validate(HEADER+ROW),"ABORT_ALL");
        String two=accept(validate(HEADER+"\n"+ROW),"ABORT_ALL");
        assertThat(jdbc.queryForObject("select count(distinct data_source_id) from financial.sync_job where business_id=?",Long.class,context.businessId())).isEqualTo(1);
        jdbc.update("update financial.sync_job set status='RUNNING' where public_id=?",one);
        assertThatCode(() -> jdbc.update("update financial.sync_job set status='RUNNING' where public_id=?",two))
            .as("Independent immutable files must not contend for an external collection lease")
            .doesNotThrowAnyException();
        assertThat(jdbc.queryForObject("select count(*) from financial.sync_job where business_id=? and status='RUNNING'",Long.class,context.businessId())).isEqualTo(2);
    }
    @Test void collectionSweepAndDirectClaimCannotTakeAnImportJob() {
        String job=accept(validate(HEADER+ROW),"ABORT_ALL");
        long source=jdbc.queryForObject("select data_source_id from financial.sync_job where public_id=?",Long.class,job);
        org.assertj.core.api.SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(collectionJobs.findDataSourceIdsWithQueued(org.springframework.data.domain.Limit.unlimited()))
                .as("Collection sweep must leave file imports to the Import consumer").doesNotContain(source);
            softly.assertThatCode(() -> assertThat(collectionJobs.findNextQueued(source,org.springframework.data.domain.Limit.of(1))).isEmpty())
                .as("Collection lookup must not hydrate IMPORT-only enum values").doesNotThrowAnyException();
            int claimed=transaction.execute(status -> collectionJobs.claimForRun(job,"wrong-collection-worker",Instant.now().plusSeconds(60),Instant.now()));
            softly.assertThat(claimed).as("Direct dispatch must not bypass the worker ownership boundary").isZero();
        });
        assertThat(service.job(context,job).job().status()).isEqualTo("QUEUED");
        worker.process(event(job));
        assertThat(service.job(context,job).job().status()).isEqualTo("SUCCEEDED");
    }
    @Test void legacyAndPublicWritersShareTheLockAcrossProviders() throws Exception {
        String job=accept(validate(HEADER+ROW),"ABORT_ALL");
        try(var pool=Executors.newFixedThreadPool(2)) {
            var first=pool.submit(() -> worker.process(event(job)));
            var second=pool.submit(() -> { seedLegacy(); });
            first.get(20,TimeUnit.SECONDS); second.get(20,TimeUnit.SECONDS);
        }
        assertThat(service.job(context,job).job().status()).isEqualTo("SUCCEEDED");
        assertThat(count("pos_daily_sales")).isEqualTo(1); assertThat(count("source_record")).isEqualTo(1);
    }
    @Test void failedSaveRollsBackSourcesSalesAndSuccessThenChildRetryWorks() {
        String job=accept(validate(HEADER+ROW),"ABORT_ALL");
        doAnswer(call -> { call.callRealMethod(); throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE); })
            .when(posRepository).insertRows(any(),anyLong(),anyLong(),anyLong(),anyList(),any());
        worker.process(event(job));
        assertThat(service.job(context,job).job().status()).isEqualTo("FAILED");
        assertThat(count("pos_daily_sales")).isZero(); assertThat(count("source_record")).isZero();
        assertThat(jdbc.queryForObject("select count(*) from financial.processed_event where event_id=?",Long.class,event(job).eventId())).isZero();
        doCallRealMethod().when(posRepository).insertRows(any(),anyLong(),anyLong(),anyLong(),anyList(),any());
        String child=service.retry(context,job,key(),"retry").job().jobId(); worker.process(event(child));
        assertThat(service.job(context,child).job().status()).isEqualTo("SUCCEEDED");
        assertThat(count("pos_daily_sales")).isEqualTo(1);
    }
    @Test void fileScopeExpiryAndIdempotencyRemainImmutable() {
        byte[] bytes=(HEADER+ROW).getBytes(StandardCharsets.UTF_8);
        var validation=validate(HEADER+ROW);
        assertThat(validate(HEADER+ROW).validationId()).isEqualTo(validation.validationId());
        code(() -> service.validate(new InternalContext(241,context.businessId(),242L,"gateway-api"),"a.csv",bytes,"POS_STANDARD","POS_STANDARD"),ErrorCode.RESOURCE_NOT_FOUND);
        jdbc.update("update financial.import_file set validation_expires_at=now()-interval '1 second' where validation_public_id=?",validation.validationId());
        code(() -> accept(validation,"ABORT_ALL"),ErrorCode.VALIDATION_NOT_FOUND);
        var fresh=validate(HEADER+ROW); assertThat(fresh.validationId()).isNotEqualTo(validation.validationId());
        String key=key(); var first=service.accept(context,fresh.validationId(),"ABORT_ALL",key,"first");
        assertThat(service.accept(context,fresh.validationId(),"ABORT_ALL",key,"again").jobId()).isEqualTo(first.jobId());
        code(() -> service.accept(context,fresh.validationId(),"SKIP_ERROR_ROWS",key,"changed"),ErrorCode.IDEMPOTENCY_KEY_REUSED);
        code(() -> validate(HEADER+ROW),ErrorCode.DUPLICATE_IMPORT);
    }
    @Test void sameFileDuplicatesAndInvalidRowsUsePhysicalLineNumbersAndDistinctCounters() {
        var validation=validate(HEADER+"\n"+ROW+ROW+ROW.replace("1200","1300")+"2026-09-02,UNKNOWN,bad,-1,merchant\n");
        assertThat(validation.totalRows()).isEqualTo(4);
        assertThat(validation.validRows()).isEqualTo(2); assertThat(validation.errorRows()).isEqualTo(2);
        assertThat(validation.duplicateCheck().duplicatedRows()).isEqualTo(1);
        assertThat(validation.errors()).extracting(ImportViews.RowError::rowNumber).containsExactlyInAnyOrder(5,6);
        String job=accept(validation,"SKIP_ERROR_ROWS"); worker.process(event(job));
        var result=service.result(context,importId(job));
        assertThat(result.appliedRows()).isEqualTo(1); assertThat(result.skippedRows()).isEqualTo(2); assertThat(result.duplicatedRows()).isEqualTo(1);
    }
    @Test void legacyEqualHistoricalRowWithoutProvenanceIsPreservedWithoutAnotherAggregate() {
        seedLegacy();
        jdbc.update("update financial.pos_daily_sales set source_record_id=null where business_id=?",context.businessId());
        seedLegacy("\n");
        assertThat(count("pos_daily_sales")).isEqualTo(1);
        assertThat(jdbc.queryForObject("select source_record_id from financial.pos_daily_sales where business_id=?",Long.class,context.businessId())).isNull();
        assertThat(count("source_record")).isEqualTo(1);
    }
    @ParameterizedTest @ValueSource(strings={"columns","cell","header"})
    void excessiveCsvColumnsCellsAndHeaderAreRejectedBeforeBuildingValidationOrStoring(String limit) {
        String content=switch(limit) {
            case "columns" -> HEADER.stripTrailing()+",unknown".repeat(124)+"\n"+ROW.stripTrailing()+",x".repeat(124)+"\n";
            case "cell" -> HEADER.stripTrailing()+",memo\n"+ROW.stripTrailing()+",\""+"x".repeat(16385)+"\"\n";
            default -> HEADER.stripTrailing()+","+("x".repeat(8200)+",").repeat(8)+"memo\n"+ROW;
        };
        code(() -> validate(content),ErrorCode.FILE_TOO_LARGE);
        verify(storage,never()).put(any(),anyString());
    }
    @Test void quotedCommaAndEscapedQuotesWithinBoundsRemainSupported() {
        var validation=validate(HEADER.stripTrailing()+",memo\n"+ROW.stripTrailing()+",\"comma, and \"\"quote\"\"\"\n");
        assertThat(validation.validRows()).isEqualTo(1);
        assertThat(validation.columnCheck().unknownColumns()).containsExactly("memo");
    }
    @Test void legacyFileWithNoPublicValidationMetadataReturnsDuplicateWithoutChangingLineage() {
        importLegacy((HEADER+ROW).getBytes(StandardCharsets.UTF_8));
        var before=jdbc.queryForMap("select * from financial.import_file where business_id=?",context.businessId());
        code(() -> validate(HEADER+ROW),ErrorCode.DUPLICATE_IMPORT);
        assertThat(jdbc.queryForMap("select * from financial.import_file where business_id=?",context.businessId())).isEqualTo(before);
        assertThat(count("pos_daily_sales")).isEqualTo(1);
        verify(storage,never()).put(any(),anyString());
    }
    void seedLegacy() { seedLegacy(""); }
    void seedLegacy(String extra) {
        byte[] bytes=(HEADER+extra+ROW.replace(",3,",",3,S1")).getBytes(StandardCharsets.UTF_8);
        importLegacy(bytes);
    }
    void importLegacy(byte[] bytes) {
        long source=jdbc.queryForObject("insert into financial.data_source(business_id,store_id,source_type,connection_status,provider,is_mock,provides_item_level_sales,public_id,created_at,updated_at) values (?,?,'POS','CONNECTED','TOSS_PLACE',false,false,?,now(),now()) returning data_source_id",Long.class,context.businessId(),context.storeId(),"ds_"+key());
        long file=jdbc.queryForObject("insert into financial.import_file(file_type,original_file_name,storage_location,file_hash,total_row_count,valid_row_count,invalid_row_count,status,uploaded_at,created_at,updated_at,business_id,data_source_id,store_id,public_id) values ('POS_SALES','legacy.csv','legacy',?,1,1,0,'IMPORTING',now(),now(),now(),?,?,?,?) returning import_file_id",Long.class,ImportDigest.bytes(bytes),context.businessId(),source,context.storeId(),"imp_"+key());
        legacy.importFile(context.businessId(),context.storeId(),file,"S1",bytes);
    }
    Validation validate(String text) { return service.validate(context,"synthetic.csv",text.getBytes(StandardCharsets.UTF_8),"POS_STANDARD","POS_STANDARD"); }
    String accept(Validation v,String policy) { return service.accept(context,v.validationId(),policy,key(),"synthetic").jobId(); }
    String importId(String job) { return jdbc.queryForObject("select f.public_id from financial.import_file f join financial.sync_job j on j.import_file_id=f.import_file_id where j.public_id=?",String.class,job); }
    EventEnvelope event(String job) { return new EventEnvelope(jdbc.queryForObject("select import_event_id from financial.sync_job where public_id=?",UUID.class,job),Topics.FINANCIAL_SYNC_REQUESTED,1,Instant.now(),context.businessId(),Map.of("jobId",job,"jobType","IMPORT","importId",importId(job),"storeId",context.storeId())); }
    long count(String table) { return jdbc.queryForObject("select count(*) from financial."+table+" where business_id=?",Long.class,context.businessId()); }
    static String key() { return UUID.randomUUID().toString(); }
    static void code(org.assertj.core.api.ThrowableAssert.ThrowingCallable action,ErrorCode expected) { assertThatThrownBy(action).isInstanceOfSatisfying(BusinessException.class,e -> assertThat(e.errorCode()).isEqualTo(expected)); }
}
