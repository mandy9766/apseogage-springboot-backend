package com.ssafy.apseogage.notification.alert;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.ssafy.apseogage.notification.PostgresTestSupport;
import com.ssafy.apseogage.notification.alert.application.AlertOperations;
import com.ssafy.apseogage.notification.alert.domain.AlertDtos.*;
import com.ssafy.apseogage.notification.alert.infrastructure.AlertRepository;
import com.ssafy.apseogage.notification.common.event.EventEnvelope;
import com.ssafy.apseogage.notification.consumer.application.EventProcessor;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class PostingConsistencyTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired EventProcessor processor;
    @Autowired AlertOperations operations;
    @Autowired AlertRepository repository;
    @Autowired PlatformTransactionManager txManager;
    @Autowired ObjectMapper json;
    @MockitoBean Clock clock;
    @MockitoBean StringRedisTemplate redis;
    static final Instant NOW=Instant.parse("2026-09-15T00:00:00Z");
    static final String SCENARIO="scn_01JAV8Q3M7XKPZ9WY2RTBCDEFG";
    static final String RESULT="res_01JAV8Q3M7XKPZ9WY2RTBCDEFG";
    @BeforeEach void setup() {
        when(clock.instant()).thenReturn(NOW);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        jdbc.update("DELETE FROM notification.processed_event");
        jdbc.update("DELETE FROM notification.alert_source_event");
        jdbc.update("DELETE FROM notification.alert_impact");
        jdbc.update("DELETE FROM notification.alert");
        jdbc.update("DELETE FROM notification.notification_preference");
        var defaults=new Thresholds(new BigDecimal("-.15"),null,new BigDecimal(".03"),1,new BigDecimal(".05"),new BigDecimal("-.30"),1440);
        operations.updateOperatingPolicy("test-operator","Reset test policy",UUID.randomUUID().toString(),defaults);
    }
    EventEnvelope event(long twin) { return event(twin,"CASH_GAP",-2000); }
    EventEnvelope event(long twin,String verdict,long balance) {
        return new EventEnvelope(UUID.randomUUID(),"SCENARIO_RISK_CHANGED",1,NOW,31,json.readValue("""
            {"storeId":1,"scenarioId":"%s","scenarioVersion":1,"twinVersion":%d,"previousResultId":"%s","currentResultId":"%s",
             "verdict":{"before":"SAFE","after":"%s"},"minimumMonthEndBalance":{"before":10000,"after":%d},
             "cashGap":{"change":"NONE"},"dedupKey":"SCENARIO_RISK:%s:twin%d"}
            """.formatted(SCENARIO,twin,RESULT,RESULT,verdict,balance,SCENARIO,twin),Object.class));
    }
    long receipts() { return jdbc.queryForObject("SELECT count(*) FROM notification.alert_recipient",Long.class); }
    @Test void cooldownUsesCommittedPostgresTimeAcrossRedisLossAtExactBoundary() {
        when(redis.opsForValue()).thenThrow(new IllegalStateException("Redis down"));
        operations.updatePreferences(7,31,true,true);
        processor.process(event(1));
        when(clock.instant()).thenReturn(NOW.plus(Duration.ofHours(24)).minusNanos(1));
        processor.process(event(2));
        assertThat(receipts()).isEqualTo(1);
        when(clock.instant()).thenReturn(NOW.plus(Duration.ofHours(24)));
        processor.process(event(3));
        assertThat(receipts()).isEqualTo(2);
        verify(redis,times(2)).opsForValue();
    }
    @Test void rollbackUndoesGuardSourceAndReceiptAndNeverPublishesRedisThenRetrySucceeds() {
        operations.updatePreferences(7,31,true,true);
        EventEnvelope event=event(1);
        assertThatThrownBy(()->new TransactionTemplate(txManager).executeWithoutResult(s->{processor.process(event); throw new IllegalStateException("rollback");})).isInstanceOf(IllegalStateException.class);
        assertThat(receipts()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification.processed_event",Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification.alert_source_event",Long.class)).isZero();
        verifyNoInteractions(redis);
        processor.process(event);
        assertThat(receipts()).isEqualTo(1);
        verify(redis).opsForValue();
    }
    @Test void committedCooldownIsCachedAndDuplicateDoesNotTouchRedis() {
        @SuppressWarnings("unchecked") ValueOperations<String,String> values=mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        operations.updatePreferences(7,31,true,true);
        EventEnvelope event=event(1);
        processor.process(event);
        processor.process(event);
        processor.process(event(1));
        assertThat(receipts()).isEqualTo(1);
        verify(values).set("notification:cooldown:7:31:SCENARIO_RISK_CHANGED:"+SCENARIO,NOW.toString(),Duration.ofMinutes(1440));
    }
    @Test void concurrentDifferentEventsSerializeRecipientCooldown() throws Exception {
        operations.updatePreferences(7,31,true,true);
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()) {
            var gate=new CountDownLatch(1);
            var a=executor.submit(()->{gate.await(); processor.process(event(1)); return true;});
            var b=executor.submit(()->{gate.await(); processor.process(event(2)); return true;});
            gate.countDown(); a.get(10,TimeUnit.SECONDS); b.get(10,TimeUnit.SECONDS);
        }
        assertThat(receipts()).isEqualTo(1);
    }
    @Test void withdrawalHoldingPreferenceLockPreventsWaitingEventFromPosting() throws Exception {
        operations.updatePreferences(7,31,true,true);
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()) {
            var locked=new CountDownLatch(1); var release=new CountDownLatch(1);
            var withdraw=executor.submit(()->new TransactionTemplate(txManager).execute(s->{
                operations.updatePreferences(7,31,false,false); locked.countDown();
                try { if(!release.await(10,TimeUnit.SECONDS)) throw new IllegalStateException("timeout"); } catch(InterruptedException e) { throw new RuntimeException(e); }
                return true;
            }));
            assertThat(locked.await(5,TimeUnit.SECONDS)).isTrue();
            var posting=executor.submit(()->processor.process(event(1)));
            // A separate observer sees the PG backend waiting on the held preference row.
            org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(5)).until(()->
                jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type='Lock' AND query LIKE '%notification.notification_preference%'",Long.class)>0);
            release.countDown(); withdraw.get(10,TimeUnit.SECONDS); posting.get(10,TimeUnit.SECONDS);
        }
        assertThat(receipts()).isZero();
        operations.updatePreferences(7,31,true,true);
        processor.process(event(1));
        assertThat(receipts()).isZero();
    }
    @Test void policyUpdatesAreAuditedAndDbThresholdDrivesFutureDecisionsOnly() {
        operations.updatePreferences(7,31,true,true);
        processor.process(event(1,"SAFE",7000));
        String original=jdbc.queryForObject("SELECT detail_snapshot::text FROM notification.alert",String.class);
        var current=repository.policy().thresholds();
        var changed=new Thresholds(current.salesDropWarning(),null,current.materialCostRatioRiseWarning(),1,current.recurringCostRiseWarning(),new BigDecimal("-.50"),0);
        String version="operator-"+UUID.randomUUID();
        operations.updateOperatingPolicy("operator-7","Review threshold",version,changed);
        processor.process(event(2,"SAFE",7000));
        assertThat(receipts()).isEqualTo(1);
        assertThat(operations.preferences(7,31).thresholds().scenarioCashDropWarning()).isEqualByComparingTo("-.50");
        assertThat(jdbc.queryForObject("SELECT detail_snapshot::text FROM notification.alert",String.class)).isEqualTo(original);
        assertThat(jdbc.queryForObject("SELECT operator_id FROM notification.notification_policy_history WHERE version=?",String.class,version)).isEqualTo("operator-7");
        assertThatThrownBy(()->jdbc.update("UPDATE notification.notification_policy SET version='unaudited' WHERE policy_id=1")).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThatThrownBy(()->jdbc.update("DELETE FROM notification.notification_policy_history WHERE version=?",version)).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThatThrownBy(()->jdbc.update("UPDATE notification.notification_history SET action='MUTATED'")).isInstanceOf(org.springframework.dao.DataAccessException.class);
    }
    @Test void typeWithdrawalHoldingPreferenceLockPreventsWaitingEventFromPosting() throws Exception {
        operations.updatePreferences(7,31,true,true);
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()) {
            var locked=new CountDownLatch(1); var release=new CountDownLatch(1);
            var withdraw=executor.submit(()->new TransactionTemplate(txManager).execute(s->{
                operations.updatePreferences(7,31,true,true,Map.of("SCENARIO_RISK_CHANGED",false)); locked.countDown();
                try { if(!release.await(10,TimeUnit.SECONDS)) throw new IllegalStateException("timeout"); } catch(InterruptedException e) { throw new RuntimeException(e); }
                return true;
            }));
            assertThat(locked.await(5,TimeUnit.SECONDS)).isTrue();
            var posting=executor.submit(()->processor.process(event(1)));
            org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(5)).until(()->
                jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type='Lock' AND query LIKE '%notification.notification_preference%'",Long.class)>0);
            release.countDown(); withdraw.get(10,TimeUnit.SECONDS); posting.get(10,TimeUnit.SECONDS);
        }
        assertThat(receipts()).isZero();
        operations.updatePreferences(7,31,true,true,Map.of("SCENARIO_RISK_CHANGED",true));
        processor.process(event(1)); assertThat(receipts()).isZero();
        processor.process(event(2)); assertThat(receipts()).isEqualTo(1);
    }
    @Test void concurrentIndependentTypePatchesAreMergedUnderTheConsentLock() throws Exception {
        operations.updatePreferences(7,31,true,true);
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()) {
            var gate=new CountDownLatch(1);
            var a=executor.submit(()->{gate.await(); operations.updatePreferences(7,31,true,true,Map.of("SALES_DROP",false)); return true;});
            var b=executor.submit(()->{gate.await(); operations.updatePreferences(7,31,true,true,Map.of("SCENARIO_RISK_CHANGED",false)); return true;});
            gate.countDown(); a.get(10,TimeUnit.SECONDS); b.get(10,TimeUnit.SECONDS);
        }
        assertThat(operations.preferences(7,31).typeSettings()).containsEntry("SALES_DROP",false).containsEntry("SCENARIO_RISK_CHANGED",false);
    }
    @Test void databaseRejectsInvalidTypeSettingsAndLegacyRowsDefaultEnabled() {
        operations.updatePreferences(7,31,true,true);
        for(String invalid:List.of("null","[]","{\"UNKNOWN\":true}","{\"SALES_DROP\":null}","{\"SALES_DROP\":\"false\"}","{\"SALES_DROP\":0}"))
            assertThatThrownBy(()->jdbc.update("UPDATE notification.notification_preference SET type_settings=?::jsonb WHERE user_id=7 AND business_id=31",invalid))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        jdbc.update("UPDATE notification.notification_preference SET type_settings='{}'::jsonb WHERE user_id=7 AND business_id=31");
        processor.process(event(1)); assertThat(receipts()).isEqualTo(1);
    }
    @Test void legacyUserConsentNeverAppliesToAnyBusiness() {
        jdbc.update("INSERT INTO notification.notification_preference(user_id,auto_reevaluation_enabled,in_app_notification_enabled,push_notification_enabled,created_at,updated_at) VALUES(7,true,true,false,?,?)",java.sql.Timestamp.from(NOW),java.sql.Timestamp.from(NOW));
        assertThat(operations.preferences(7,31).inAppAlertEnabled()).isFalse();
        processor.process(event(1));
        assertThat(receipts()).isZero();
        operations.updatePreferences(7,31,true,true);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification.notification_preference WHERE user_id=7",Long.class)).isEqualTo(2);
    }
    @Test void concurrentIdenticalFirstConsentWritesOnlyOneChangeAudit() throws Exception {
        long baseline=jdbc.queryForObject("SELECT count(*) FROM notification.notification_history WHERE action='PREFERENCE_CHANGED' AND user_id=99 AND business_id=987",Long.class);
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()) {
            var gate=new CountDownLatch(1);
            var jobs=new ArrayList<Future<?>>();
            for(int i=0;i<8;i++) jobs.add(executor.submit(()->{gate.await(); operations.updatePreferences(99,987,true,true); return true;}));
            gate.countDown(); for(var job:jobs) job.get(10,TimeUnit.SECONDS);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification.notification_history WHERE action='PREFERENCE_CHANGED' AND user_id=99 AND business_id=987",Long.class)-baseline).isEqualTo(1);
    }
    @Test void readAllUsesStrictCutoffAndPreservesFirstReadTimeAndAudit() {
        operations.updatePreferences(7,31,true,true); processor.process(event(1));
        assertThat(operations.readAll(7,31,NOW).updatedCount()).isZero();
        when(clock.instant()).thenReturn(NOW.plusSeconds(1));
        assertThat(operations.readAll(7,31,NOW.plusNanos(1)).updatedCount()).isEqualTo(1);
        var first=jdbc.queryForObject("SELECT read_at FROM notification.alert_recipient",java.sql.Timestamp.class);
        when(clock.instant()).thenReturn(NOW.plusSeconds(5));
        String id=jdbc.queryForObject("SELECT public_id FROM notification.alert",String.class);
        operations.read(7,31,id); operations.readAll(7,31,NOW.plusSeconds(10));
        assertThat(jdbc.queryForObject("SELECT read_at FROM notification.alert_recipient",java.sql.Timestamp.class)).isEqualTo(first);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification.notification_history WHERE alert_id=(SELECT alert_id FROM notification.alert) AND action='ALERT_READ'",Long.class)).isEqualTo(1);
    }
    @Test void requiredVerdictAndPublicIdentifiersFailClosedAndRollbackSourceClaim() {
        operations.updatePreferences(7,31,true,true);
        for(String field:new String[]{"scenarioId","currentResultId","twinVersion","scenarioVersion","storeId"}) {
            var payload=(tools.jackson.databind.node.ObjectNode)json.valueToTree(event(1).payload());
            payload.remove(field);
            var invalid=new EventEnvelope(UUID.randomUUID(),"SCENARIO_RISK_CHANGED",1,NOW,31,payload);
            assertThatThrownBy(()->processor.process(invalid)).isInstanceOf(IllegalArgumentException.class);
        }
        for(String field:new String[]{"before","after"}) {
            var payload=(tools.jackson.databind.node.ObjectNode)json.valueToTree(event(1).payload());
            ((tools.jackson.databind.node.ObjectNode)payload.get("verdict")).remove(field);
            var invalid=new EventEnvelope(UUID.randomUUID(),"SCENARIO_RISK_CHANGED",1,NOW,31,payload);
            assertThatThrownBy(()->processor.process(invalid)).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(receipts()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification.processed_event",Long.class)).isZero();
    }
}
