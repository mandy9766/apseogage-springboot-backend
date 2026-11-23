package com.ssafy.apseogage.simulation.baseline;

import static org.assertj.core.api.Assertions.*;
import static com.ssafy.apseogage.simulation.engine.infrastructure.ApprovedBaselineInputAdapterTest.*;
import com.ssafy.apseogage.simulation.PostgresTestSupport;
import com.ssafy.apseogage.simulation.baseline.application.*;
import com.ssafy.apseogage.simulation.baseline.infrastructure.BaselineCalculationRepository;
import com.ssafy.apseogage.simulation.common.event.*;
import com.ssafy.apseogage.simulation.engine.infrastructure.RestTwinSnapshotClient;
import com.ssafy.apseogage.simulation.run.application.IdempotencyGuard;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties="apseogage.baseline.worker.enabled=false")
@ActiveProfiles("test") @Import(PostgresTestSupport.class)
class BaselineCalculationTest {
    @Autowired BaselineCalculationRepository repository;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;
    @Autowired TransactionTemplate transaction;
    @Autowired IdempotencyGuard guard;
    BaselineCalculationService service;
    BaselineCalculationWorker worker;
    HttpServer server;
    Map<String,Object> snapshot;
    AtomicInteger calls=new AtomicInteger();
    int responseStatus;

    @BeforeEach void setup() throws Exception {
        jdbc.update("delete from simulation.baseline_calculation");
        jdbc.update("delete from simulation.processed_event where processor='baseline-calculation'");
        snapshot=body();responseStatus=200;calls.set(0);
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/internal/twins/77/versions/18",exchange -> {
            calls.incrementAndGet();
            assertThat(exchange.getRequestHeaders().getFirst("X-Business-Id")).isEqualTo("77");
            assertThat(exchange.getRequestHeaders().getFirst("X-Store-Id")).isEqualTo("42");
            assertThat(exchange.getRequestHeaders().getFirst("X-User-Id")).isIn("7","8");
            byte[] json=mapper.writeValueAsBytes(snapshot);
            exchange.getResponseHeaders().set("Content-Type","application/json");
            exchange.sendResponseHeaders(responseStatus,json.length);exchange.getResponseBody().write(json);exchange.close();
        });server.start();
        var client=new RestTwinSnapshotClient("http://127.0.0.1:"+server.getAddress().getPort());
        service=new BaselineCalculationService(repository,guard,transaction,client,mapper);
        worker=new BaselineCalculationWorker(repository,client,mapper);
    }
    @AfterEach void stop(){server.stop(0);}
    static EventEnvelope event(Map<String,Object> payload){return new EventEnvelope(UUID.randomUUID(),Topics.FINANCIAL_TWIN_UPDATED,1,Instant.parse("2026-09-17T00:00:00Z"),77,payload);}
    static Map<String,Object> payload(){return new LinkedHashMap<>(Map.of("storeId",42L,"twinVersion",18L,"changeReason","ASSUMPTION_CHANGE","baselineCalculation",Map.of("userId",7L,"requestId","baseline-18","inputVersion",2)));}
    void accept(){var p=payload();service.onTwinUpdated(event(p),p);}
    String status(){return (String)service.result(77,42,18).get("status");}

    @Test void oldEventsDoNotEnqueueAndDisabledAutomaticReevaluationDoesNotBlockBaseline() {
        var old=new LinkedHashMap<>(payload());old.remove("baselineCalculation");service.onTwinUpdated(event(old),old);
        assertThat(status()).isEqualTo("NOT_REQUESTED");assertThat(calls).hasValue(0);
        accept();assertThat(status()).isEqualTo("PENDING");assertThat(calls).hasValue(0);
        worker.runNext();assertThat(status()).isEqualTo("SUCCEEDED");
        var result=service.result(77,42,18);
        assertThat(object(result,"dailyRisk").get("minimumBalance")).isEqualTo(-2000L);
        assertThat(object(result,"monthlyRisk").get("minimumMonthEndBalance")).isEqualTo(3000L);
        assertThat(object(result,"monthlyRisk")).containsEntry("minimumGoalMargin",null);
        assertThat(result).containsEntry("minimumReserveAmount",0L).containsEntry("asOf","2026-09-17T00:00:00Z");
    }

    @Test void estimateEventFreezesAndCompletesWithoutApproval() {
        snapshot=com.ssafy.apseogage.simulation.engine.infrastructure.EstimatedBaselineInputAdapterTest.estimated();
        var p=payload();p.put("baselineCalculation",Map.of("userId",7L,"requestId","baseline-18","inputVersion",3));
        service.onTwinUpdated(event(p),p);worker.runNext();assertThat(status()).isEqualTo("SUCCEEDED");
        assertThat(service.result(77,42,18)).containsEntry("inputVersion",3L);
        assertThat(repository.find(77,42,18).orElseThrow().inputJson()).contains("estimatedBaseline").doesNotContain("approvedByUserId","confirmedAt");
    }
    @Test void duplicateEventsNeverOverwriteSuccessOrRefetchInput() {
        var p=payload();var e=event(p);service.onTwinUpdated(e,p);service.onTwinUpdated(e,p);
        worker.runNext();String saved=mapper.writeValueAsString(service.result(77,42,18));
        service.onTwinUpdated(event(p),p);worker.runNext();
        assertThat(mapper.writeValueAsString(service.result(77,42,18))).isEqualTo(saved);
        assertThat(jdbc.queryForObject("select count(*) from simulation.baseline_calculation",Integer.class)).isEqualTo(1);
        assertThat(calls).hasValue(1);
    }

    @Test void malformedVersionOrContextRollsBackDedupAndQueue() {
        for(var field:List.of("storeId","twinVersion")) {
            var p=payload();p.put(field,0L);assertThatThrownBy(()->service.onTwinUpdated(event(p),p)).isInstanceOf(IllegalArgumentException.class);
        }
        var p=payload();p.put("baselineCalculation",Map.of("userId",7,"requestId","baseline-18","inputVersion",4));
        assertThatThrownBy(()->service.onTwinUpdated(event(p),p)).isInstanceOf(IllegalArgumentException.class);
        assertThat(status()).isEqualTo("NOT_REQUESTED");
        assertThat(jdbc.queryForObject("select count(*) from simulation.processed_event where processor='baseline-calculation'",Integer.class)).isZero();
    }

    @Test void listenerRejectsUnknownSchemaAndMalformedWireAndQueueConflictRollsBackDedup() {
        var listener=new com.ssafy.apseogage.simulation.baseline.presentation.BaselineTwinUpdatedListener(service,mapper);
        var p=payload();var event=event(p);
        listener.onMessage(new org.apache.kafka.clients.consumer.ConsumerRecord<>(Topics.FINANCIAL_TWIN_UPDATED,0,0,"77",mapper.writeValueAsString(event)));
        assertThat(status()).isEqualTo("PENDING");
        var unknown=new EventEnvelope(UUID.randomUUID(),Topics.FINANCIAL_TWIN_UPDATED,2,event.occurredAt(),77,p);
        assertThatThrownBy(()->listener.onMessage(new org.apache.kafka.clients.consumer.ConsumerRecord<>(Topics.FINANCIAL_TWIN_UPDATED,0,1,"77",mapper.writeValueAsString(unknown))))
                .isInstanceOf(com.ssafy.apseogage.simulation.common.config.KafkaConsumerErrorConfig.UnsupportedSchemaVersionException.class);
        assertThatThrownBy(()->listener.onMessage(new org.apache.kafka.clients.consumer.ConsumerRecord<>(Topics.FINANCIAL_TWIN_UPDATED,0,2,"77","private-invalid-payload")))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Invalid baseline event envelope");
        var conflict=payload();conflict.put("baselineCalculation",Map.of("userId",8,"requestId","wrong-context","inputVersion",2));
        assertThatThrownBy(()->service.onTwinUpdated(event(conflict),conflict)).isInstanceOf(IllegalArgumentException.class);
        assertThat(jdbc.queryForObject("select count(*) from simulation.processed_event where processor='baseline-calculation'",Integer.class)).isEqualTo(1);
        assertThat(repository.find(77,42,18).orElseThrow().userId()).isEqualTo(7);
    }

    @Test void firstHttpFailurePersistsAndExplicitRetryReusesOriginalContext() {
        accept();responseStatus=503;worker.runNext();
        assertThat(status()).isEqualTo("FAILED");assertThat(service.result(77,42,18)).containsEntry("retryable",true);
        responseStatus=200;service.retry(77,42,18,8,"retry-request");
        assertThat(status()).isEqualTo("PENDING");worker.runNext();assertThat(status()).isEqualTo("SUCCEEDED");
        assertThat(repository.find(77,42,18).orElseThrow().userId()).isEqualTo(7);
        assertThat(repository.find(77,42,18).orElseThrow().requestId()).isEqualTo("baseline-18");
    }

    @Test void failureAfterFrozenInputRetriesIdenticalBodyWithoutAnotherWorkerFetch() {
        accept();
        var failingRepository=new BaselineCalculationRepository(jdbc) {
            @Override public boolean succeed(Row row,String json) {
                throw new org.springframework.dao.TransientDataAccessResourceException("test-only-result-write-failure");
            }
        };
        var client=new RestTwinSnapshotClient("http://127.0.0.1:"+server.getAddress().getPort());
        new BaselineCalculationWorker(failingRepository,client,mapper).runNext();
        assertThat(status()).isEqualTo("FAILED");
        var before=repository.find(77,42,18).orElseThrow();assertThat(before.inputJson()).isNotBlank();
        assertThat(before.errorCode()).isEqualTo("ENGINE_FAILED");
        service.retry(77,42,18,8,"retry-request");worker.runNext();
        assertThat(status()).isEqualTo("SUCCEEDED");assertThat(calls).hasValue(2);
        var after=repository.find(77,42,18).orElseThrow();assertThat(after.inputJson()).isEqualTo(before.inputJson());
        assertThat(after.inputHash()).isEqualTo(before.inputHash());
        assertThat(object(service.result(77,42,18),"dailyRisk").get("minimumBalance")).isEqualTo(-2000L);
    }

    @Test void exactDecimalSurvivesHttpFreezeReloadAndRetryAndNearbyValueCannotReuseIdentity() {
        var exact=new java.math.BigDecimal("0.1234567890123456789");
        var revenue=new LinkedHashMap<String,Object>();revenue.put("monthlyGrowthRate",exact);
        object(object(snapshot,"approvedBaseline"),"assumptions").put("revenue",revenue);
        accept();worker.runNext();assertThat(status()).isEqualTo("SUCCEEDED");
        var frozen=repository.find(77,42,18).orElseThrow();
        String path="'{approvedBaseline,assumptions,revenue,monthlyGrowthRate}'";
        assertThat(jdbc.queryForObject("select input_json #>> "+path+" from simulation.baseline_calculation",String.class))
                .isEqualTo("0.1234567890123456789");
        assertThat(jdbc.queryForObject("select jsonb_typeof(input_json #> "+path+") from simulation.baseline_calculation",String.class))
                .isEqualTo("number");
        jdbc.update("update simulation.baseline_calculation set status='FAILED',result_json=null,retryable=true,error_code='ENGINE_FAILED'");
        // The read path must reconstitute the original decimal before validating its fingerprint.
        assertThat(status()).isEqualTo("FAILED");
        revenue.put("monthlyGrowthRate",new java.math.BigDecimal("0.1234567890123456788"));
        assertThatThrownBy(()->service.retry(77,42,18,8,"retry-request"))
                .isInstanceOf(com.ssafy.apseogage.simulation.common.error.BusinessException.class);
        assertThat(status()).isEqualTo("FAILED");
        assertThat(repository.find(77,42,18).orElseThrow().inputHash()).isEqualTo(frozen.inputHash());
        revenue.put("monthlyGrowthRate",exact);
        service.retry(77,42,18,8,"retry-request");worker.runNext();
        assertThat(status()).isEqualTo("SUCCEEDED");assertThat(calls).hasValue(3);
        assertThat(repository.find(77,42,18).orElseThrow().inputJson()).isEqualTo(frozen.inputJson());
        assertThat(repository.find(77,42,18).orElseThrow().inputHash()).isEqualTo(frozen.inputHash());
    }

    @Test void mismatchedFrozenContextIsTerminalFailureAndRetryCannotReplaceReserve() {
        accept();object(snapshot,"approvedBaseline").put("userId",9L);worker.runNext();
        assertThat(status()).isEqualTo("FAILED");assertThat(service.result(77,42,18)).containsEntry("retryable",false);
        assertThatThrownBy(()->service.retry(77,42,18,8,"retry-request")).isInstanceOf(RuntimeException.class);
        assertThat(status()).isEqualTo("FAILED");
    }

    @Test void restartRecoversExpiredLeaseAndFencesOldOwner() {
        accept();var first=repository.claim(UUID.randomUUID(),Duration.ofSeconds(30)).orElseThrow();
        jdbc.update("update simulation.baseline_calculation set lease_expires_at=now()-interval '1 second'");
        var second=repository.claim(UUID.randomUUID(),Duration.ofSeconds(30)).orElseThrow();
        assertThat(repository.fail(first,"ENGINE_FAILED",true)).isFalse();
        assertThat(repository.succeed(first,"{}")).isFalse();
        assertThat(second.attempt()).isEqualTo(first.attempt()+1);
        worker.execute(second);assertThat(status()).isEqualTo("SUCCEEDED");
    }

    @Test void concurrentClaimsHaveOneOwnerAndFailedPersistenceDoesNotLoseInput() throws Exception {
        accept();var pool=Executors.newFixedThreadPool(2);
        try {
            var jobs=pool.invokeAll(List.<Callable<Boolean>>of(()->repository.claim(UUID.randomUUID(),Duration.ofSeconds(30)).isPresent(),()->repository.claim(UUID.randomUUID(),Duration.ofSeconds(30)).isPresent()));
            assertThat(List.of(jobs.get(0).get(),jobs.get(1).get())).containsExactlyInAnyOrder(true,false);
        } finally {pool.shutdownNow();}
        jdbc.update("update simulation.baseline_calculation set lease_expires_at=now()-interval '1 second'");
        worker.runNext();var saved=repository.find(77,42,18).orElseThrow();assertThat(saved.inputJson()).isNotBlank();
        jdbc.update("update simulation.baseline_calculation set status='FAILED',result_json=null,retryable=true,error_code='ENGINE_FAILED'");
        String frozen=saved.inputJson();object(snapshot,"approvedBaseline").put("minimumReserveAmount",1L);
        assertThatThrownBy(()->service.retry(77,42,18,8,"retry-request")).isInstanceOf(RuntimeException.class);
        assertThat(repository.find(77,42,18).orElseThrow().inputJson()).isEqualTo(frozen);
        assertThat(status()).isEqualTo("FAILED");
    }

    @Test void unsupportedDailyIsNullAndSafeInputsCannotPublishUnsafeBalances() {
        object(object(snapshot,"approvedBaseline"),"readiness").put("daily",false);
        accept();worker.runNext();assertThat(service.result(77,42,18)).containsEntry("daily",null).containsEntry("dailyRisk",null);
        jdbc.update("delete from simulation.baseline_calculation");
        snapshot=body();snapshot.put("currentCashBalance",9_007_199_254_740_990L);
        snapshot.put("monthToDate",Map.of("monthStartBalance",9_007_199_254_738_990L,"actualCashIn",3000L,"actualCashOut",1000L));
        ledger(snapshot).getFirst().put("amount",0L);rows(snapshot).getFirst().put("remainingCashOut",0L);rows(snapshot).getFirst().put("cashOut",1000L);
        accept();worker.runNext();assertThat(status()).isEqualTo("FAILED");assertThat(service.result(77,42,18)).containsEntry("retryable",false).containsEntry("monthly",null);
    }
}
