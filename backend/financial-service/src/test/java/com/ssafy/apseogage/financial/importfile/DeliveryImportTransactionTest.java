package com.ssafy.apseogage.financial.importfile;

import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.common.event.EventEnvelope;
import com.ssafy.apseogage.financial.common.event.Topics;
import com.ssafy.apseogage.financial.importfile.application.DeliveryImportService;
import com.ssafy.apseogage.financial.importfile.application.DeliveryImportWorker;
import com.ssafy.apseogage.financial.importfile.domain.ImportObjectStorage;
import java.util.*;
import java.time.Instant;
import java.io.ByteArrayOutputStream;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.importfile.infrastructure.DeliveryImportRepository;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.mockito.Mockito.*;

@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class DeliveryImportTransactionTest {
    @Autowired DeliveryImportService service;
    @Autowired DeliveryImportWorker worker;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean ImportObjectStorage storage;
    @MockitoSpyBean DeliveryImportRepository repository;
    @Autowired tools.jackson.databind.ObjectMapper mapper;
    InternalContext context;
    static final java.util.concurrent.atomic.AtomicLong BUSINESSES = new java.util.concurrent.atomic.AtomicLong(7712);
    @BeforeEach void scope() { context=new InternalContext(7711,BUSINESSES.incrementAndGet(),7713L,"gateway-api"); }

    @Test void persistsDateFreeStatementAtomicallyAndReplaysWithoutCashFlow() throws Exception {
        byte[] bytes = workbook();
        when(storage.put(any(), anyString())).thenReturn("test-object");
        when(storage.read("test-object")).thenReturn(bytes);
        var validation = service.validate(context, "synthetic.xlsx", bytes, "DELIVERY_SETTLEMENT", "COUPANG_EATS");
        assertThat(validation.validRows()).isEqualTo(1);
        assertThat(count("delivery_statement_row")).isZero();
        String key = UUID.randomUUID().toString();
        var accepted = service.accept(context, validation.validationId(), "ABORT_ALL", key, "synthetic-request");
        assertThat(service.accept(context, validation.validationId(), "ABORT_ALL", key, "replay").jobId()).isEqualTo(accepted.jobId());
        String importId = jdbc.queryForObject("select public_id from financial.import_file where validation_public_id=?", String.class, validation.validationId());
        long fileSource = jdbc.queryForObject("select data_source_id from financial.import_file where public_id=?", Long.class, importId);
        assertThat(jdbc.queryForObject("select last_success_at from financial.data_source where data_source_id=?", Instant.class, fileSource)).isNull();
        var event = event(accepted.jobId());
        org.slf4j.MDC.put("requestId", "unrelated-import-caller");
        when(storage.read("test-object")).thenAnswer(invocation -> {
            assertThat(org.slf4j.MDC.get("requestId")).isEqualTo("synthetic-request");
            assertThat(org.slf4j.MDC.get("jobId")).isEqualTo(accepted.jobId());
            return bytes;
        });
        try {
            worker.process(event);
            worker.process(event);
            assertThat(org.slf4j.MDC.get("requestId")).isEqualTo("unrelated-import-caller");
        } finally { org.slf4j.MDC.clear(); }
        assertThat(count("delivery_statement_row")).isEqualTo(1);
        assertThat(count("cash_flow_event")).isZero();
        var result = service.result(context, importId);
        assertThat(result.status()).isEqualTo("SUCCEEDED");
        assertThat(result.cashFlowStatus()).isEqualTo("NOT_APPLIED");
        assertThat(result.periodFrom()).isNull();
        assertThat(result.appliedRows()).isEqualTo(1);
        // 가져오기 성공은 소스에 남고, 상태는 수집 대상에서 빠지도록 DISCONNECTED 그대로다.
        assertThat(jdbc.queryForObject("select last_success_at from financial.data_source where data_source_id=?", Instant.class, fileSource)).isNotNull();
        assertThat(jdbc.queryForObject("select connection_status from financial.data_source where data_source_id=?", String.class, fileSource)).isEqualTo("DISCONNECTED");
    }

    @Test void skipPolicyPersistsOnlyValidRowsAndAbortCreatesNoJob() throws Exception {
        byte[] bytes=withErrorRow(false);
        var validation=validate(bytes);
        assertThat(validation.validRows()).isEqualTo(1);
        assertThat(validation.errorRows()).isEqualTo(1);
        assertCode(() -> service.accept(context,validation.validationId(),"ABORT_ALL",key(),"test"),ErrorCode.IMPORT_HAS_ERROR_ROWS);
        assertThat(count("sync_job")).isZero();
        var accepted=service.accept(context,validation.validationId(),"SKIP_ERROR_ROWS",key(),"test");
        worker.process(event(accepted.jobId()));
        var result=service.result(context,importId(accepted.jobId()));
        assertThat(result.appliedRows()).isEqualTo(1);
        assertThat(result.skippedRows()).isEqualTo(1);
    }
    @Test void zeroValidRowsCannotExecute() throws Exception {
        var validation=validate(withErrorRow(true));
        assertThat(validation.validRows()).isZero();
        assertCode(() -> service.accept(context,validation.validationId(),"SKIP_ERROR_ROWS",key(),"test"),ErrorCode.IMPORT_NO_VALID_ROWS);
        assertThat(count("sync_job")).isZero();
    }
    @Test void structuralFileErrorDoesNotStoreAnyMetadata() {
        assertCode(() -> service.validate(context,"synthetic.xlsx",new byte[]{1,2},"DELIVERY_SETTLEMENT","COUPANG_EATS"),ErrorCode.UNSUPPORTED_FILE_TYPE);
        verifyNoInteractions(storage);
        assertThat(count("import_file")).isZero();
    }
    @Test void scopeAndDurableIdempotencyDoNotLeakOrDuplicate() throws Exception {
        var validation=validate(workbook()); String key=key();
        var accepted=service.accept(context,validation.validationId(),"ABORT_ALL",key,"test");
        assertCode(() -> service.accept(context,validation.validationId(),"SKIP_ERROR_ROWS",key,"test"),ErrorCode.IDEMPOTENCY_KEY_REUSED);
        assertCode(() -> service.accept(context,validation.validationId(),"ABORT_ALL",key(),"test"),ErrorCode.DUPLICATE_IMPORT);
        var otherStore=new InternalContext(7711,context.businessId(),7714L,"gateway-api");
        assertCode(() -> service.result(otherStore,importId(accepted.jobId())),ErrorCode.RESOURCE_NOT_FOUND);
        assertCode(() -> service.job(otherStore,accepted.jobId()),ErrorCode.JOB_NOT_FOUND);
        assertCode(() -> service.retry(otherStore,accepted.jobId(),key(),"retry"),ErrorCode.JOB_NOT_FOUND);
        assertCode(() -> service.retry(new InternalContext(7711,context.businessId(),null,"gateway-api"),accepted.jobId(),key(),"retry"),ErrorCode.UNAUTHORIZED);
        assertCode(() -> service.accept(otherStore,validation.validationId(),"ABORT_ALL",key(),"test"),ErrorCode.VALIDATION_NOT_FOUND);
        assertCode(() -> service.job(new InternalContext(7711,999999,7713L,"gateway-api"),accepted.jobId()),ErrorCode.JOB_NOT_FOUND);
        assertThat(count("sync_job")).isEqualTo(1);
    }
    @Test void expiresOnlyAtAcceptanceAndCanRefreshUnacceptedValidation() throws Exception {
        byte[] bytes=workbook(); var validation=validate(bytes);
        jdbc.update("update financial.import_file set validation_expires_at=now()-interval '1 second' where validation_public_id=?",validation.validationId());
        assertCode(() -> service.accept(context,validation.validationId(),"ABORT_ALL",key(),"test"),ErrorCode.VALIDATION_NOT_FOUND);
        var refreshed=validate(bytes);
        assertThat(refreshed.validationId()).isNotEqualTo(validation.validationId());
        var accepted=service.accept(context,refreshed.validationId(),"ABORT_ALL",key(),"test");
        jdbc.update("update financial.import_file set validation_expires_at=now()-interval '1 second' where validation_public_id=?",refreshed.validationId());
        worker.process(event(accepted.jobId()));
        assertThat(service.job(context,accepted.jobId()).job().status()).isEqualTo("SUCCEEDED");
    }
    @Test void verifiesOriginalHashAndParserDecisionBeforeWrites() throws Exception {
        var validation=validate(workbook());
        var accepted=service.accept(context,validation.validationId(),"ABORT_ALL",key(),"test");
        when(storage.read("test-object")).thenReturn(new byte[]{1,2});
        worker.process(event(accepted.jobId()));
        assertThat(count("delivery_statement_row")).isZero();
        assertThat(service.job(context,accepted.jobId()).job().status()).isEqualTo("FAILED");
        assertThat(service.job(context,accepted.jobId()).job().retryable()).isFalse();
        assertThat(jdbc.queryForObject("select d.last_success_at from financial.data_source d join financial.import_file f on f.data_source_id=d.data_source_id where f.validation_public_id=?",Instant.class,validation.validationId())).isNull();
    }
    @Test void parserDigestMismatchFailsClosed() throws Exception {
        var accepted=accept(workbook());
        jdbc.update("update financial.import_file set validation_result_hash=repeat('0',64) where business_id=?",context.businessId());
        worker.process(event(accepted));
        assertThat(count("delivery_statement_row")).isZero();
        assertThat(service.job(context,accepted).job().status()).isEqualTo("FAILED");
    }
    @Test void unavailableOriginalIsRetryableWithNewIdempotentChildJob() throws Exception {
        byte[] bytes=workbook(); String accepted=accept(bytes);
        when(storage.read("test-object")).thenThrow(new BusinessException(ErrorCode.SERVICE_UNAVAILABLE));
        worker.process(event(accepted));
        assertThat(service.job(context,accepted).job().retryable()).isTrue();
        String key=key(); var retry=service.retry(context,accepted,key,"retry");
        assertThat(retry.job().jobId()).isNotEqualTo(accepted);
        assertThat(service.retry(context,accepted,key,"again").job().jobId()).isEqualTo(retry.job().jobId());
        doReturn(bytes).when(storage).read("test-object");
        worker.process(event(retry.job().jobId()));
        assertThat(service.job(context,retry.job().jobId()).job().status()).isEqualTo("SUCCEEDED");
        assertThat(service.job(context,accepted).job().status()).isEqualTo("FAILED");
        assertThat(count("delivery_statement_row")).isEqualTo(1);
    }
    @Test void wrongEnvelopeScopeAndUnknownVariantWriteNothing() throws Exception {
        String accepted=accept(workbook()); var original=event(accepted);
        assertCode(() -> worker.process(new EventEnvelope(original.eventId(),original.eventType(),1,Instant.now(),99999,original.payload())),ErrorCode.RESOURCE_NOT_FOUND);
        assertThatThrownBy(() -> worker.process(new EventEnvelope(original.eventId(),original.eventType(),2,Instant.now(),context.businessId(),original.payload()))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> worker.process(new EventEnvelope(original.eventId(),original.eventType(),1,Instant.now(),context.businessId(),Map.of("jobId",accepted,"jobType","UNKNOWN","importId",importId(accepted),"storeId",7713)))).isInstanceOf(IllegalArgumentException.class);
        assertThat(count("delivery_statement_row")).isZero();
        assertThat(service.job(context,accepted).job().status()).isEqualTo("QUEUED");
    }
    @Test void concurrentMessageReplayCommitsOnce() throws Exception {
        String accepted=accept(workbook()); var event=event(accepted);
        try(var executor=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var first=executor.submit(() -> worker.process(event)); var second=executor.submit(() -> worker.process(event));
            first.get(30,java.util.concurrent.TimeUnit.SECONDS); second.get(30,java.util.concurrent.TimeUnit.SECONDS);
        }
        assertThat(count("delivery_statement_row")).isEqualTo(1);
        assertThat(service.job(context,accepted).job().status()).isEqualTo("SUCCEEDED");
    }
    @Test void sqlFailureRollsBackRowsAndSourceRecords() throws Exception {
        byte[] bytes;
        try(var book=new XSSFWorkbook(new java.io.ByteArrayInputStream(workbook()));var out=new ByteArrayOutputStream()) {
            var row=book.getSheetAt(0).createRow(4); for(int c=0;c<16;c++) row.createCell(c).setCellValue("0"); book.write(out);bytes=out.toByteArray();
        }
        String accepted=accept(bytes);
        var inserts=new java.util.concurrent.atomic.AtomicInteger();
        doAnswer(call -> { if(inserts.incrementAndGet()==2) throw new org.springframework.dao.DataIntegrityViolationException("synthetic failure"); return call.callRealMethod(); }).when(repository).update(startsWith("insert into financial.delivery_statement_row"),any(Object[].class));
        worker.process(event(accepted));
        assertThat(count("source_record")).isZero();
        assertThat(count("delivery_statement_row")).isZero();
        assertThat(service.job(context,accepted).job().status()).isEqualTo("FAILED");
    }
    @Test void completionSurvivesPostCommitAcknowledgementFailure() throws Exception {
        String accepted=accept(workbook()); var transactions=new java.util.concurrent.atomic.AtomicInteger();
        doAnswer(call -> { Object value=call.callRealMethod(); if(transactions.incrementAndGet()==2) throw new org.springframework.transaction.TransactionSystemException("synthetic acknowledgement loss"); return value; }).when(repository).transaction(any());
        worker.process(event(accepted));
        assertThat(service.job(context,accepted).job().status()).isEqualTo("SUCCEEDED");
        assertThat(count("delivery_statement_row")).isEqualTo(1);
    }
    @Test void retryLimitAndReusedRetryKeyAreEnforced() throws Exception {
        String original=accept(workbook()); String current=original;
        doThrow(new BusinessException(ErrorCode.SERVICE_UNAVAILABLE)).when(storage).read("test-object");
        for(int attempt=0;attempt<3;attempt++) {
            worker.process(event(current));
            String retryKey=key(); String parent=current;
            current=service.retry(context,parent,retryKey,"retry").job().jobId();
            assertCode(() -> service.retry(context,currentJobId(parent),retryKey,"retry"),ErrorCode.IDEMPOTENCY_KEY_REUSED);
        }
        worker.process(event(current)); String exhausted=current;
        assertThat(service.job(context,exhausted).job().retryable()).isFalse();
        assertCode(() -> service.retry(context,exhausted,key(),"retry"),ErrorCode.JOB_NOT_RETRYABLE);
        assertThat(count("sync_job")).isEqualTo(4);
    }
    String currentJobId(String parent) { return jdbc.queryForObject("select public_id from financial.sync_job where retried_from_job_id=(select sync_job_id from financial.sync_job where public_id=?)",String.class,parent); }
    @Test void eventIdCannotBeReboundToAnotherAcceptedJob() throws Exception {
        String first=accept(workbook()); var original=event(first); worker.process(original);
        byte[] secondBytes;
        try(var book=new XSSFWorkbook(new java.io.ByteArrayInputStream(workbook()));var out=new ByteArrayOutputStream()) { book.getProperties().getCoreProperties().setTitle("different original");book.write(out);secondBytes=out.toByteArray(); }
        String second=accept(secondBytes); var event=event(second);
        assertCode(() -> worker.process(new EventEnvelope(original.eventId(),event.eventType(),1,event.occurredAt(),event.businessId(),event.payload())),ErrorCode.RESOURCE_NOT_FOUND);
        assertThat(service.job(context,second).job().status()).isEqualTo("QUEUED");
        worker.process(event);
        assertThat(count("delivery_statement_row")).isEqualTo(2);
    }
    @Test void validationStorageFailureReturnsNoSuccessMetadata() throws Exception {
        when(storage.put(any(),anyString())).thenThrow(new BusinessException(ErrorCode.SERVICE_UNAVAILABLE));
        byte[] bytes=workbook();
        assertCode(() -> service.validate(context,"synthetic.xlsx",bytes,"DELIVERY_SETTLEMENT","COUPANG_EATS"),ErrorCode.SERVICE_UNAVAILABLE);
        assertThat(count("import_file")).isZero();
    }
    @Test void unexpiredValidationReusesOriginalWithoutAnotherStorageWrite() throws Exception {
        byte[] bytes=workbook();var validation=validate(bytes);
        assertThat(validate(bytes).validationId()).isEqualTo(validation.validationId());
        verify(storage,times(1)).put(any(),anyString());
    }
    @Test void explicitNullsAndJobProgressHavePublicContractFields() throws Exception {
        String accepted=accept(workbook());
        var result=mapper.valueToTree(service.result(context,importId(accepted)));
        assertThat(result.has("periodFrom")).isTrue(); assertThat(result.path("periodFrom").isNull()).isTrue();
        assertThat(result.has("processedAt")).isTrue(); assertThat(result.path("processedAt").isNull()).isTrue();
        assertThat(result.path("warnings").size()).isZero();
        var job=mapper.valueToTree(service.job(context,accepted).job());
        assertThat(job.has("requestId")).isTrue(); assertThat(job.path("totalCount").asInt()).isEqualTo(1);
        assertThat(job.path("staleTwin").asBoolean()).isFalse();
    }
    @Test void legacyValidationErrorArrayAndParserDigestStillComplete() throws Exception {
        byte[] bytes=withErrorRow(false); var validation=validate(bytes);
        String digest=jdbc.queryForObject("select validation_result_hash from financial.import_file where validation_public_id=?",String.class,validation.validationId());
        jdbc.update("update financial.import_file set validation_errors=?::jsonb where validation_public_id=?",mapper.writeValueAsString(validation.errors()),validation.validationId());
        var reused=validate(bytes);
        assertThat(reused.errors()).isEqualTo(validation.errors()); assertThat(reused.errorRows()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select validation_result_hash from financial.import_file where validation_public_id=?",String.class,validation.validationId())).isEqualTo(digest);
        String job=service.accept(context,validation.validationId(),"SKIP_ERROR_ROWS",key(),"legacy").jobId();
        worker.process(event(job));
        var result=service.result(context,importId(job));
        assertThat(result.status()).isEqualTo("SUCCEEDED"); assertThat(result.skippedRows()).isEqualTo(1);
        assertThat(result.periodFrom()).isNull(); assertThat(result.createdEvents()).isZero();
    }
    String key() { return UUID.randomUUID().toString(); }
    com.ssafy.apseogage.financial.importfile.domain.ImportViews.Validation validate(byte[] bytes) {
        when(storage.put(any(),anyString())).thenReturn("test-object"); when(storage.read("test-object")).thenReturn(bytes);
        return service.validate(context,"synthetic.xlsx",bytes,"DELIVERY_SETTLEMENT","COUPANG_EATS");
    }
    String accept(byte[] bytes) { var validation=validate(bytes); return service.accept(context,validation.validationId(),"ABORT_ALL",key(),"synthetic-request").jobId(); }
    String importId(String job) { return jdbc.queryForObject("select f.public_id from financial.import_file f join financial.sync_job j on j.import_file_id=f.import_file_id where j.public_id=?",String.class,job); }
    EventEnvelope event(String job) { UUID eventId=jdbc.queryForObject("select import_event_id from financial.sync_job where public_id=?",UUID.class,job); return new EventEnvelope(eventId,Topics.FINANCIAL_SYNC_REQUESTED,1,Instant.now(),context.businessId(),Map.of("jobId",job,"jobType","IMPORT","importId",importId(job),"storeId",7713)); }
    static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable action,ErrorCode code) { assertThatThrownBy(action).isInstanceOfSatisfying(BusinessException.class,e -> assertThat(e.errorCode()).isEqualTo(code)); }
    long count(String table) { return jdbc.queryForObject("select count(*) from financial." + table + " where business_id=?", Long.class,context.businessId()); }
    static byte[] withErrorRow(boolean allInvalid) throws Exception {
        try(var book=new XSSFWorkbook(new java.io.ByteArrayInputStream(workbook()));var out=new ByteArrayOutputStream()) {
            var sheet=book.getSheetAt(0); var row=sheet.createRow(4); for(int c=0;c<16;c++) row.createCell(c).setCellValue("0");
            row.getCell(0).setCellValue("invalid"); if(allInvalid) sheet.getRow(3).getCell(0).setCellValue("invalid");
            book.write(out); return out.toByteArray();
        }
    }
    static byte[] workbook() throws Exception {
        String[] paths = {"매출액/총금액","매출액/주문금액","매출액/결제금액","서비스이용료/산정전/공급가액","서비스이용료/산정전/부가세액","서비스이용료/산정전/총액","서비스이용료/산정후/공급가액","서비스이용료/산정후/부가세액","서비스이용료/산정후/총액","광고비/공급가액","광고비/부가세액","광고비/총액","정산금액/산정전/기본요금","정산금액/산정전/프로모션","정산금액/산정후","환급액"};
        try(var book = new XSSFWorkbook(); var out = new ByteArrayOutputStream()) {
            var sheet = book.createSheet("synthetic");
            for(int r=0;r<4;r++) sheet.createRow(r);
            for(int c=0;c<paths.length;c++) {
                String[] levels=paths[c].split("/");
                for(int r=0;r<3;r++) sheet.getRow(r).createCell(c).setCellValue(levels[Math.min(r,levels.length-1)]);
                sheet.getRow(3).createCell(c).setCellValue("0");
            }
            book.write(out); return out.toByteArray();
        }
    }
}
