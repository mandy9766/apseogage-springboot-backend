package com.ssafy.apseogage.financial.anomaly;

import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.twin.application.TwinVersionWriter;
import com.ssafy.apseogage.financial.twin.domain.TwinScope;
import java.time.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class,RedisTestSupport.class})
class AnomalyCaptureTest {
    @Autowired TwinVersionWriter writer;
    @Autowired JdbcTemplate jdbc;
    private final long business=1000000+Math.abs(UUID.randomUUID().getMostSignificantBits()%100000000);
    private final long store=business+1;
    private final LocalDate yesterday=LocalDate.now(ZoneId.of("Asia/Seoul")).minusDays(1);
    @Test void normalTwinCaptureCreatesAnomalyAndOutboxAtomicallyAndReplayIsIdempotent() {
        for(int i=1;i<=10;i++) expense(store,30000,yesterday.minusDays(i),false);
        String publicId=expense(store,100000,yesterday,false);
        var key=UUID.randomUUID(); var scope=new TwinScope(business,store);
        var first=writer.create(scope,"USER_CORRECTION",key);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.anomaly_detection WHERE business_id=? AND alert_type='LARGE_EXPENSE'",Long.class,business)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.outbox_event WHERE business_id=? AND event_type='ANOMALY_DETECTED'",Long.class,business)).isEqualTo(1);
        String evidence=jdbc.queryForObject("SELECT evidence::text FROM financial.anomaly_detection WHERE business_id=?",String.class,business);
        assertThat(evidence).contains(publicId,"30000","100000");
        assertThat(writer.create(scope,"USER_CORRECTION",key).twinVersionId()).isEqualTo(first.twinVersionId());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.anomaly_detection WHERE business_id=?",Long.class,business)).isEqualTo(1);
    }
    @Test void otherStoresSharedRowsExcludedAndFutureExpensesCannotCompleteSample() {
        for(int i=1;i<=9;i++) expense(store,30000,yesterday.minusDays(i),false);
        expense(store+1,30000,yesterday.minusDays(10),false);
        expense(null,30000,yesterday.minusDays(11),false);
        expense(store,30000,yesterday.minusDays(12),true);
        expense(store,100000,yesterday,false);
        expense(store,100000,yesterday.plusDays(5),false);
        writer.create(new TwinScope(business,store),"USER_CORRECTION");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.anomaly_detection WHERE business_id=?",Long.class,business)).isZero();
    }
    @Test void disabledPolicyIsPreservedAndOperationalEditIsAudited() {
        var scope = new TwinScope(business, store);
        writer.create(scope, "USER_CORRECTION");
        jdbc.update("UPDATE financial.anomaly_detection_policy SET is_enabled=false WHERE business_id=? AND alert_type='LARGE_EXPENSE'", business);
        for (int i=1;i<=10;i++) expense(store,30000,yesterday.minusDays(i),false);
        expense(store,100000,yesterday,false);
        writer.create(scope, "USER_CORRECTION");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.anomaly_detection WHERE business_id=?",Long.class,business)).isZero();
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM financial.anomaly_policy_history h
            JOIN financial.anomaly_detection_policy p ON p.anomaly_detection_policy_id=h.policy_id
            WHERE p.business_id=? AND p.alert_type='LARGE_EXPENSE' AND h.before_value IS NOT NULL
            """, Long.class, business)).isEqualTo(1);
    }
    @Test void unconfirmedMerchantWithdrawalsCreateAlertWithoutConfirmingClassification() {
        for(int i=1;i<=12;i++) merchantExpense(store,35000,yesterday.minusDays(i),false);
        String candidate=merchantExpense(store,480000,yesterday,false);
        writer.create(new TwinScope(business,store),"USER_CORRECTION");
        String payload=jdbc.queryForObject("SELECT payload_snapshot::text FROM financial.anomaly_detection WHERE business_id=? AND alert_type='LARGE_EXPENSE'",String.class,business);
        assertThat(payload).contains("PREVIOUS_28D_MERCHANT","한우리마트","480000","35000",candidate);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.cash_flow_event WHERE business_id=? AND user_confirmed",Long.class,business)).isZero();
        // 판정 표본 12건을 날짜 오름차순으로, 이번 값을 마지막에 — 화면 꺾은선 (Spec 2026-09-28-demo-summary-and-anomaly-chart).
        String evidence="SELECT payload_snapshot->'evidence' FROM financial.anomaly_detection WHERE business_id=? AND alert_type='LARGE_EXPENSE'";
        assertThat(jdbc.queryForObject("SELECT jsonb_array_length(e) FROM ("+evidence+") t(e)",Integer.class,business)).isEqualTo(2+12+1);
        assertThat(jdbc.queryForObject("SELECT e->0->>'label' FROM ("+evidence+") t(e)",String.class,business)).isEqualTo("비교 기준");
        assertThat(jdbc.queryForObject("SELECT e->2->>'label' FROM ("+evidence+") t(e)",String.class,business)).isEqualTo("평소 "+yesterday.minusDays(12));
        assertThat(jdbc.queryForObject("SELECT e->2->>'amount' FROM ("+evidence+") t(e)",String.class,business)).isEqualTo("35000");
        assertThat(jdbc.queryForObject("SELECT e->14->>'label' FROM ("+evidence+") t(e)",String.class,business)).isEqualTo("이번 "+yesterday);
        assertThat(jdbc.queryForObject("SELECT e->14->>'amount' FROM ("+evidence+") t(e)",String.class,business)).isEqualTo("480000");
        assertThat(jdbc.queryForObject("SELECT payload::text FROM financial.outbox_event WHERE business_id=? AND event_type='ANOMALY_DETECTED'",String.class,business))
            .contains("평소 "+yesterday.minusDays(1),"이번 "+yesterday);
    }

    @Test void merchantComparisonExcludesSharedOtherStoreExcludedAndInternalTransfers() {
        for(int i=1;i<=9;i++) merchantExpense(store,35000,yesterday.minusDays(i),false);
        merchantExpense(store+1,35000,yesterday.minusDays(10),false);
        merchantExpense(null,35000,yesterday.minusDays(11),false);
        merchantExpense(store,35000,yesterday.minusDays(12),true);
        String transfer=merchantExpense(store,35000,yesterday.minusDays(13),false);
        jdbc.update("UPDATE financial.cash_flow_event SET category='INTERNAL_TRANSFER' WHERE public_id=?",transfer);
        merchantExpense(store,35000,yesterday.minusDays(29),false);
        merchantExpense(store,480000,yesterday,false);
        writer.create(new TwinScope(business,store),"USER_CORRECTION");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.anomaly_detection WHERE business_id=?",Long.class,business)).isZero();
    }

    private String merchantExpense(Long storeId,long amount,LocalDate date,boolean excluded) {
        String id=expense(storeId,amount,date,excluded);
        jdbc.update("UPDATE financial.cash_flow_event SET counterparty_name='한우리마트',category='UNKNOWN',classification_source='UNCLASSIFIED',user_confirmed=false,review_status='NEEDS_REVIEW' WHERE public_id=?",id);
        return id;
    }

    private String expense(Long storeId,long amount,LocalDate date,boolean excluded) {
        String id=PublicId.generate(PublicId.Prefix.CASH_FLOW_EVENT).value();
        jdbc.update("""
          INSERT INTO financial.cash_flow_event(business_id,store_id,event_type,direction,amount,flow_status,occurred_at,
          category,source_type,affects_cash_balance,is_excluded,is_one_time,classification_source,user_confirmed,
          review_status,public_id,created_at,updated_at)
          VALUES(?,?,'BANK_TRANSACTION','OUT',?,'OBSERVED',?,'OTHER','BANK',true,?,false,'USER',true,'CONFIRMED',?,now(),now())
          """,business,storeId,amount,date.atStartOfDay(ZoneId.of("Asia/Seoul")).toOffsetDateTime(),excluded,id);
        return id;
    }
}
