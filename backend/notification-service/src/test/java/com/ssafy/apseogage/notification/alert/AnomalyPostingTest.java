package com.ssafy.apseogage.notification.alert;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.ssafy.apseogage.notification.PostgresTestSupport;
import com.ssafy.apseogage.notification.alert.application.AlertOperations;
import com.ssafy.apseogage.notification.common.event.EventEnvelope;
import com.ssafy.apseogage.notification.consumer.application.EventProcessor;
import com.ssafy.apseogage.notification.consumer.domain.ProcessedEvent;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
public class AnomalyPostingTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired EventProcessor processor;
    @Autowired AlertOperations operations;
    @Autowired ObjectMapper json;
    @Autowired org.springframework.transaction.PlatformTransactionManager txManager;
    @MockitoBean Clock clock;
    @MockitoBean StringRedisTemplate redis;
    static final Instant NOW=Instant.parse("2026-09-19T00:00:00Z");
    @BeforeEach void setup() {
        when(clock.instant()).thenReturn(NOW); when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        jdbc.update("DELETE FROM notification.processed_event");
        jdbc.update("DELETE FROM notification.alert_source_event");
        jdbc.update("DELETE FROM notification.alert_impact");
        jdbc.update("DELETE FROM notification.alert");
        jdbc.update("DELETE FROM notification.notification_preference");
    }
    public static ObjectNode payload(ObjectMapper json,String suffix,long store) {
        return (ObjectNode)json.readTree("""
            {"anomalyId":"ano_01JAV8Q3M7XKPZ9WY2RTBCDEF%s","storeId":%d,"twinVersion":2,
             "alertType":"SALES_DROP","severity":"WARNING","dedupKey":"ANOMALY:ano_01JAV8Q3M7XKPZ9WY2RTBCDEF%s","scopeKey":"daily-sales",
             "title":"매출 감소","body":"완료일 매출이 기준보다 감소했어요.",
             "previousValue":{"label":"기준 매출","amount":100000},"currentValue":{"label":"현재 매출","amount":85000},"changeRate":-0.15,
             "causeEventIds":["cfe_01JAV8Q3M7XKPZ9WY2RTBCDEFG"],"relatedRef":null,
             "detector":{"detectorVersion":"anomaly-1.0","baselineWindow":"previous-4-weeks","minimumSamples":3,"sampleCount":4,"exceptionRule":[]},
             "evidence":[{"label":"현재 매출","amount":85000}],
             "changes":[{"metric":"SALES_AMOUNT","unit":"KRW","before":100000,"after":85000}],
             "appliedRule":{"version":"anomaly-1.0","conditions":[{"metric":"SALES_AMOUNT","operator":"LESS_THAN_OR_EQUAL","value":-0.15,"unit":"RATIO"}]}}
            """.formatted(suffix,store,suffix));
    }
    EventEnvelope event(String suffix,long store) { return wrap(payload(json,suffix,store)); }
    EventEnvelope wrap(Object payload) { return new EventEnvelope(UUID.randomUUID(),"ANOMALY_DETECTED",1,NOW,31,payload); }
    long receipts() { return jdbc.queryForObject("SELECT count(*) FROM notification.alert_recipient",Long.class); }
    @Test void postsWithoutAutoConsentAndPreservesMoneyLabelsAndEvidence() {
        operations.updatePreferences(7,31,false,true); operations.updatePreferences(8,32,false,true);
        processor.process(event("G",1));
        assertThat(receipts()).isEqualTo(1);
        String id=jdbc.queryForObject("SELECT public_id FROM notification.alert",String.class);
        var detail=operations.detail(7,31,id);
        assertThat(detail.type()).isEqualTo("SALES_DROP");
        assertThat(detail.previousValue().label()).isEqualTo("기준 매출");
        assertThat(detail.currentValue().amount()).isEqualTo(85000);
        assertThat(detail.changes().getFirst().metric()).isEqualTo("SALES_AMOUNT");
        assertThat(detail.relatedRef()).isNull();
        assertThatThrownBy(()->operations.detail(8,32,id)).isInstanceOf(RuntimeException.class);
    }
    @Test void duplicateCooldownStoreBoundaryAndReplay() {
        operations.updatePreferences(7,31,false,true);
        var first=event("G",1); processor.process(first); processor.process(first); processor.process(event("G",1));
        processor.process(event("H",1)); processor.process(event("J",2));
        assertThat(receipts()).isEqualTo(2);
        when(clock.instant()).thenReturn(NOW.plus(Duration.ofHours(24)).minusNanos(1)); processor.process(event("K",1));
        assertThat(receipts()).isEqualTo(2);
        when(clock.instant()).thenReturn(NOW.plus(Duration.ofHours(24))); processor.process(event("M",1));
        assertThat(receipts()).isEqualTo(3);
        processor.process(event("N",3),ProcessedEvent.Mode.REPLAY,"1.0.0");
        assertThat(receipts()).isEqualTo(3);
    }
    @Test void suppressionIsDurableAndTypeSettingsAreHonored() {
        operations.updatePreferences(7,31,false,false); processor.process(event("G",1));
        operations.updatePreferences(7,31,false,true); processor.process(event("G",1)); assertThat(receipts()).isZero();
        operations.updatePreferences(7,31,false,true,Map.of("SALES_DROP",false));
        processor.process(event("H",1)); assertThat(receipts()).isZero();
        operations.updatePreferences(7,31,false,true,Map.of("SALES_DROP",true));
        processor.process(event("J",1)); assertThat(receipts()).isEqualTo(1);
    }
    @Test void emptyAndPartialMapsPreserveLegacyEnabledTypes() {
        operations.updatePreferences(7,31,false,true,Map.of());
        processor.process(event("G",1)); assertThat(receipts()).isEqualTo(1);
        operations.updatePreferences(7,31,false,true,Map.of("MATERIAL_COST_RATIO_SPIKE",false));
        processor.process(event("H",2)); assertThat(receipts()).isEqualTo(2);
        assertThatThrownBy(()->jdbc.update("UPDATE notification.notification_preference SET type_settings='{\"SALES_DROP\":\"true\"}'::jsonb"))
            .isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(operations.preferences(7,31).typeSettings()).containsEntry("MATERIAL_COST_RATIO_SPIKE",false);
        processor.process(event("J",3)); assertThat(receipts()).isEqualTo(3);
    }
    @Test void allSevenTypesKeepTypedEvidenceIncludingNullableAndEmptySources() {
        operations.updatePreferences(7,31,false,true);
        var types=Map.of("SALES_DROP","SALES_AMOUNT","MATERIAL_COST_RATIO_SPIKE","MATERIAL_COST_RATIO","SETTLEMENT_AMOUNT_MISMATCH","SETTLEMENT_AMOUNT",
            "SETTLEMENT_DELAY","SETTLEMENT_DELAY_DAYS","RECURRING_COST_CHANGED","RECURRING_COST","LARGE_EXPENSE","EXPENSE_AMOUNT","FORECAST_DEVIATION","NET_CASHFLOW");
        int index=0;
        for(var entry:types.entrySet()) {
            var p=payload(json,String.valueOf("GHJKMNP".charAt(index++)),1);p.put("alertType",entry.getKey());p.putArray("causeEventIds");
            var change=(ObjectNode)p.get("changes").get(0);var condition=(ObjectNode)p.get("appliedRule").get("conditions").get(0);
            change.put("metric",entry.getValue());condition.put("metric",entry.getValue());
            if(entry.getKey().equals("MATERIAL_COST_RATIO_SPIKE")) {
                change.put("unit","RATIO").put("before",0.3).put("after",0.34);
                condition.put("unit","RATIO").put("value",0.03).put("operator","GREATER_THAN_OR_EQUAL");
                p.remove("previousValue");p.remove("currentValue");p.remove("changeRate");p.remove("relatedRef");
            } else if(entry.getKey().equals("SETTLEMENT_DELAY")) {
                change.put("unit","DAYS").put("before",0).put("after",2);
                condition.put("unit","DAYS").put("value",1).put("operator","GREATER_THAN_OR_EQUAL");
                p.putNull("previousValue");p.putNull("currentValue");
            }
            processor.process(wrap(p));
            String id=jdbc.queryForObject("SELECT public_id FROM notification.alert WHERE alert_type=?",String.class,entry.getKey());
            var detail=operations.detail(7,31,id);
            assertThat(detail.changes().getFirst().unit()).isEqualTo(change.get("unit").asText());
            assertThat(detail.causeEventIds()).isEmpty();
            assertThat(detail.severity()).isEqualTo("WARNING");
            if(!change.get("unit").asText().equals("KRW")) {assertThat(detail.previousValue()).isNull();assertThat(detail.currentValue()).isNull();}
        }
        assertThat(receipts()).isEqualTo(7);
    }
    @Test void rollbackLeavesNeitherDedupNorReceiptAndRetryPosts() {
        operations.updatePreferences(7,31,false,true);
        var event=event("G",1);
        assertThatThrownBy(()->new org.springframework.transaction.support.TransactionTemplate(txManager).executeWithoutResult(s->{processor.process(event);throw new IllegalStateException("rollback");})).isInstanceOf(IllegalStateException.class);
        assertThat(receipts()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification.alert_source_event",Long.class)).isZero();
        processor.process(event);assertThat(receipts()).isEqualTo(1);
    }
    @Test void concurrentSourcesSerializeCooldownPerRecipient() throws Exception {
        operations.updatePreferences(7,31,false,true);
        try(var pool=java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            var start=new java.util.concurrent.CountDownLatch(1);
            var a=pool.submit(()->{start.await();processor.process(event("G",1));return true;});
            var b=pool.submit(()->{start.await();processor.process(event("H",1));return true;});
            start.countDown();a.get(10,java.util.concurrent.TimeUnit.SECONDS);b.get(10,java.util.concurrent.TimeUnit.SECONDS);
        }
        assertThat(receipts()).isEqualTo(1);
    }
    @Test void invalidPayloadRollsBackGuardAndSourceClaim() {
        operations.updatePreferences(7,31,false,true);
        for(String field:List.of("anomalyId","storeId","twinVersion","alertType","severity","dedupKey","scopeKey","causeEventIds","detector","changes","appliedRule")) {
            var payload=payload(json,"G",1); payload.remove(field);
            assertThatThrownBy(()->processor.process(wrap(payload))).as(field).isInstanceOf(IllegalArgumentException.class);
        }
        var payload=payload(json,"G",1); payload.put("severity","CRITICAL");
        assertThatThrownBy(()->processor.process(wrap(payload))).isInstanceOf(IllegalArgumentException.class);
        assertThat(receipts()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification.processed_event",Long.class)).isZero();
    }
}
