package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.event.*;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.outbox.application.OutboxAppender;
import com.ssafy.apseogage.financial.twin.application.*;
import com.ssafy.apseogage.financial.twin.domain.TwinScope;
import com.ssafy.apseogage.financial.twin.infrastructure.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class,RedisTestSupport.class})
class TwinBuildWorkerTest {
    @Test void failedBuildRestoresDurableTraceAndCallerContext() {
        var job=accept(2591712);
        var failing=org.mockito.Mockito.mock(TwinVersionWriter.class);
        org.mockito.Mockito.when(failing.create(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.any())).thenAnswer(call -> {
            assertThat(org.slf4j.MDC.get("requestId")).isEqualTo("request-test");
            assertThat(org.slf4j.MDC.get("jobId")).isEqualTo(job.jobId());
            throw new IllegalStateException("synthetic failure");
        });
        org.slf4j.MDC.put("requestId","other-caller");
        try {
            new TwinBuildWorker(jobs,failing,mapper,clock,recurring,classification).process(event(job));
            assertThat(jobs.find(job.businessId(),job.jobId()).orElseThrow().status()).isEqualTo("FAILED");
            assertThat(org.slf4j.MDC.get("requestId")).isEqualTo("other-caller");
            assertThat(org.slf4j.MDC.get("jobId")).isNull();
        } finally { org.slf4j.MDC.clear(); }
    }
    @Autowired com.ssafy.apseogage.financial.pattern.application.RecurringDetectionPipeline recurring;
    @Autowired com.ssafy.apseogage.financial.transaction.application.BulkClassificationPass classification;
    @Autowired TwinBuildService service;
    @Autowired TwinBuildRepository jobs;
    @Autowired TwinVersionWriter writer;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;
    @Autowired Clock clock;
    @Autowired OutboxAppender outbox;
    @Autowired PlatformTransactionManager transactions;
    private InternalContext context(long id){return new InternalContext(1,id,id,"gateway-api");}
    private TwinBuildRepository.Job accept(long id) {return service.accept(context(id),new TwinBuildService.Request("INITIAL",null),UUID.randomUUID().toString(),"request-test").job();}
    private EventEnvelope event(TwinBuildRepository.Job job) {return new EventEnvelope(job.eventId(),Topics.FINANCIAL_SYNC_REQUESTED,1,job.createdAt(),job.businessId(),Map.of("jobId",job.jobId(),"jobType","TWIN_BUILD","storeId",job.storeId()));}
    private TwinBuildWorker worker(){return new TwinBuildWorker(jobs,writer,mapper,clock,recurring,classification);}

    @Test void duplicateEnvelopeCreatesExactlyOneVersionAndPreservesImportIsolation() {
        var job=accept(2591701);worker().process(event(job));worker().process(event(job));
        assertThat(jobs.find(job.businessId(),job.jobId()).orElseThrow().status()).isEqualTo("SUCCEEDED");
        assertThat(versions(job.businessId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.outbox_event WHERE business_id=? AND event_type='FINANCIAL_TWIN_UPDATED'",Integer.class,job.businessId())).isEqualTo(1);
    }
    @Test void envelopeIdentityAndScopeTamperingCannotClaimOrCreate() {
        var job=accept(2591702);var good=event(job);
        var altered=List.of(
                new EventEnvelope(UUID.randomUUID(),good.eventType(),1,good.occurredAt(),good.businessId(),good.payload()),
                new EventEnvelope(good.eventId(),good.eventType(),1,good.occurredAt(),good.businessId()+1,good.payload()),
                new EventEnvelope(good.eventId(),good.eventType(),1,good.occurredAt(),good.businessId(),Map.of("jobId",job.jobId(),"jobType","TWIN_BUILD","storeId",job.storeId()+1)),
                new EventEnvelope(good.eventId(),good.eventType(),1,good.occurredAt(),good.businessId(),Map.of("jobId",job.jobId(),"jobType","TWIN_BUILD","storeId",java.math.BigInteger.ONE.shiftLeft(64).add(java.math.BigInteger.valueOf(job.storeId())))),
                new EventEnvelope(good.eventId(),good.eventType(),2,good.occurredAt(),good.businessId(),good.payload()));
        for(var e:altered)assertThatThrownBy(()->worker().process(e)).isInstanceOf(IllegalArgumentException.class);
        assertThat(jobs.find(job.businessId(),job.jobId()).orElseThrow().status()).isEqualTo("QUEUED");
        assertThat(versions(job.businessId())).isZero();
    }
    @Test void crashAfterWriterCommitRecoversSameGenerationAndFencesOldOwner() {
        var job=accept(2591703);var claimed=jobs.claim(job,UUID.randomUUID(),clock.instant()).orElseThrow();
        var created=writer.create(new TwinScope(job.businessId(),job.storeId()),job.generationReason(),job.generationKey());
        new TransactionTemplate(transactions).executeWithoutResult(status->{
            assertThat(jobs.complete(claimed,created.versionNo(),clock.instant())).isTrue();status.setRollbackOnly();
        });
        assertThat(jobs.find(job.businessId(),job.jobId()).orElseThrow().status()).isEqualTo("RUNNING");
        jdbc.update("UPDATE financial.twin_build_job SET lease_expires_at=now()-interval '1 second' WHERE job_id=?",job.jobId());
        worker().recover();
        var done=jobs.find(job.businessId(),job.jobId()).orElseThrow();
        assertThat(done.status()).isEqualTo("SUCCEEDED");assertThat(done.resultVersion()).isEqualTo(created.versionNo());
        assertThat(jobs.complete(claimed,999,clock.instant())).isFalse();
        assertThat(jobs.renew(claimed,clock.instant())).isFalse();
        assertThat(versions(job.businessId())).isEqualTo(1);
    }
    @Test void retryPreservesGenerationAndIsItselfIdempotent() {
        var original=accept(2591704);var claimed=jobs.claim(original,UUID.randomUUID(),clock.instant()).orElseThrow();
        writer.create(new TwinScope(original.businessId(),original.storeId()),original.generationReason(),original.generationKey());
        jobs.fail(claimed,true,"TWIN_BUILD_INTERRUPTED",clock.instant());
        String key=UUID.randomUUID().toString();
        var retry=service.retry(context(original.businessId()),original.jobId(),key,"retry-request");
        assertThat(retry.job().jobId()).isNotEqualTo(original.jobId());
        assertThat(retry.job().generationKey()).isEqualTo(original.generationKey());
        assertThat(retry.job().retryOfJobId()).isEqualTo(original.jobId());
        assertThat(service.retry(context(original.businessId()),original.jobId(),key,"another-request").job().jobId()).isEqualTo(retry.job().jobId());
        worker().process(event(retry.job()));
        assertThat(versions(original.businessId())).isEqualTo(1);
        assertThatThrownBy(()->service.retry(context(original.businessId()),retry.job().jobId(),UUID.randomUUID().toString(),null))
                .hasMessageContaining("다시 실행할 수 없는");
    }
    @Test void boundedRecoveryFailsExpiredThirdAttemptAndNeverCreatesUnrequestedTwins() {
        var job=accept(2591705);jobs.claim(job,UUID.randomUUID(),clock.instant());
        jdbc.update("UPDATE financial.twin_build_job SET attempt=3,lease_expires_at=now()-interval '1 second' WHERE job_id=?",job.jobId());
        worker().recover();
        var failed=jobs.find(job.businessId(),job.jobId()).orElseThrow();
        assertThat(failed.status()).isEqualTo("FAILED");assertThat(failed.retryable()).isTrue();
        assertThat(versions(job.businessId())).isZero();
    }
    @Test void rollbackRemovesBothJobAndOutboxAndOmittedDateReplaySurvivesNextDay() {
        var tx=new TransactionTemplate(transactions);
        tx.executeWithoutResult(status->{accept(2591706);status.setRollbackOnly();});
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.twin_build_job WHERE business_id=2591706",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.outbox_event WHERE business_id=2591706",Integer.class)).isZero();
        var job=accept(2591707);
        var tomorrow=new TwinBuildService(jobs,outbox,Clock.fixed(clock.instant().plusSeconds(86400),ZoneOffset.UTC));
        var replay=tx.execute(status->tomorrow.accept(context(job.businessId()),new TwinBuildService.Request("INITIAL",null),job.key().toString(),null));
        assertThat(replay.reused()).isTrue();assertThat(replay.job().baseDate()).isEqualTo(job.baseDate());
    }
    @Test void failedJobInsertRollsBackAlreadyAppendedOutbox() {
        assertThatThrownBy(()->service.accept(new InternalContext(0,2591708,2591708L,"gateway-api"),
                new TwinBuildService.Request("INITIAL",null),UUID.randomUUID().toString(),null))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.outbox_event WHERE business_id=2591708",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.twin_build_job WHERE business_id=2591708",Integer.class)).isZero();
    }
    @Test void queuedRecoveryRunsOnlyTheExistingExplicitJob() {
        var job=accept(2591709);
        jdbc.update("UPDATE financial.twin_build_job SET created_at=now()-interval '1 minute' WHERE job_id=?",job.jobId());
        worker().recover();assertThat(jobs.find(job.businessId(),job.jobId()).orElseThrow().status()).isEqualTo("SUCCEEDED");
        assertThat(versions(job.businessId())).isEqualTo(1);
    }
    @Test void importListenerIgnoresTwinVariantAndTwinListenerIgnoresImportVariant() {
        var job=accept(2591710);
        // Null dependency intentionally proves no worker dispatch, not mock call counting.
        new com.ssafy.apseogage.financial.importfile.infrastructure.DeliveryImportListener(mapper,null).receive(mapper.writeValueAsString(event(job)));
        new TwinBuildListener(mapper,null).receive(mapper.writeValueAsString(new EventEnvelope(UUID.randomUUID(),Topics.FINANCIAL_SYNC_REQUESTED,1,
                clock.instant(),job.businessId(),Map.of("jobType","IMPORT","jobId","irrelevant"))));
        assertThat(jobs.find(job.businessId(),job.jobId()).orElseThrow().status()).isEqualTo("QUEUED");
    }
    @Test void renewalExtendsOnlyTheCurrentUnexpiredAttempt() {
        var job=accept(2591713);
        var now=clock.instant();
        var first=jobs.claim(job,UUID.randomUUID(),now).orElseThrow();
        assertThat(jobs.renew(first,now.plusSeconds(250))).isTrue();
        assertThat(jobs.claim(job,UUID.randomUUID(),now.plusSeconds(301))).isEmpty();
        assertThat(jobs.renew(first,now.plusSeconds(551))).isFalse();
        var second=jobs.claim(job,UUID.randomUUID(),now.plusSeconds(551)).orElseThrow();
        assertThat(jobs.renew(first,now.plusSeconds(552))).isFalse();
        assertThat(jobs.renew(second,now.plusSeconds(552))).isTrue();
    }    private int versions(long business) {return jdbc.queryForObject("SELECT count(*) FROM financial.financial_twin_version v JOIN financial.financial_twin t USING(financial_twin_id) WHERE t.business_id=?",Integer.class,business);}
}
