package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.twin.application.TwinVersionWriter;
import com.ssafy.apseogage.financial.twin.domain.*;
import com.ssafy.apseogage.financial.twin.infrastructure.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class PlannedCashProjectionTest {
    @Autowired TwinVersionWriter writer;
    @Autowired BaselineInputReader reader;
    @Autowired TwinInputStateReader fingerprints;
    @Autowired JdbcTemplate jdbc;
    @Autowired Clock clock;
    @Autowired com.ssafy.apseogage.financial.twin.application.TwinViewService views;
    @Autowired tools.jackson.databind.ObjectMapper json;
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private TwinScope scope() { long id=1_000_000+Math.floorMod(UUID.randomUUID().getMostSignificantBits(),100_000_000); return new TwinScope(id,id); }
    private LocalDate today() { return clock.instant().atZone(SEOUL).toLocalDate(); }
    private List<BaselineInput.ScheduledCash> flows(long id,TwinScope scope) { return reader.read(id,scope,clock.instant(),0,true,true).scheduledCash(); }

    @Test void singleAndMonthlyAreFrozenAndOnlyNewVersionsSeeChanges() {
        var s=scope();var date=today();
        var once=insert(s,s.storeId(),date,"IN",500,null,false);
        var monthly=insert(s,s.storeId(),date,"OUT",100,rule(date,31),false);
        var first=writer.create(s,"INITIAL_SYNC");var original=flows(first.twinVersionId(),s);
        assertThat(original).anyMatch(f->f.sourceKey().equals(once) && f.amount()==500);
        assertThat(original.stream().filter(f->f.sourceKey().startsWith(monthly+":"))).hasSize(12);
        jdbc.update("UPDATE financial.cash_flow_event SET amount=900,recurrence_rule=CAST(? AS jsonb) WHERE public_id=?",rule(date,1),monthly);
        assertThat(flows(first.twinVersionId(),s)).isEqualTo(original);
        var second=writer.create(s,"USER_CORRECTION");
        assertThat(flows(second.twinVersionId(),s).stream().filter(f->f.sourceKey().startsWith(monthly+":"))).allMatch(f->f.amount()==900);
    }

    @Test void repeatedRuleOnlyEditChangesFingerprintAndExcludedOrOtherScopesDoNotLeak() {
        var s=scope();var date=today().plusDays(1);
        var own=insert(s,s.storeId(),date,"IN",11,rule(date,20),false);
        var before=fingerprints.read(s).fingerprint();
        jdbc.update("UPDATE financial.cash_flow_event SET recurrence_rule=CAST(? AS jsonb) WHERE public_id=?",rule(date,21),own);
        assertThat(fingerprints.read(s).fingerprint()).isNotEqualTo(before);
        var shared=insert(s,null,date,"IN",22,null,false);
        insert(s,s.storeId()+1,date,"IN",33,null,false);
        insert(scope(),s.storeId(),date,"IN",44,null,false);
        insert(s,s.storeId(),date,"IN",55,null,true);
        var version=writer.create(s,"INITIAL_SYNC");
        assertThat(flows(version.twinVersionId(),s)).allMatch(f->f.sourceKey().startsWith(own+":")||f.sourceKey().equals(shared));
        assertThat(flows(version.twinVersionId(),s)).anyMatch(f->f.sourceKey().equals(shared));
    }

    @Test void twoEqualUserPlansRemainSeparateAndTodayIsNotDropped() {
        var s=scope();var a=insert(s,s.storeId(),today(),"IN",700,null,false);
        var b=insert(s,s.storeId(),today(),"IN",700,null,false);
        var v=writer.create(s,"INITIAL_SYNC");
        assertThat(flows(v.twinVersionId(),s)).extracting(BaselineInput.ScheduledCash::sourceKey).containsExactlyInAnyOrder(a,b);
    }

    @Test void publicTwinExposesFrozenOccurrenceForExistingPaymentReplacementPicker() {
        var s=scope();var date=today().plusDays(1);var id=insert(s,s.storeId(),date,"OUT",80,null,false);
        var v=writer.create(s,"INITIAL_SYNC");
        var context=new com.ssafy.apseogage.financial.common.web.InternalContext(7,s.businessId(),s.storeId(),"gateway-api");
        var body=json.valueToTree(views.twin(context,v.versionNo()));
        assertThat(body.path("scheduledCashflows").toString()).contains(id).contains("80");
        jdbc.update("UPDATE financial.cash_flow_event SET amount=800,is_excluded=true WHERE public_id=?",id);
        var reread=json.valueToTree(views.twin(context,v.versionNo()));
        assertThat(reread).isEqualTo(body);
        var next=writer.create(s,"USER_CORRECTION");
        assertThat(flows(next.twinVersionId(),s)).isEmpty();
    }

    @Test void legacyUncapturedScheduleIsNotBackfilledAndOldInputJsonStillReads() {
        var s=scope();insert(s,s.storeId(),today(),"IN",80,null,false);
        var v=writer.create(s,"INITIAL_SYNC");
        jdbc.update("UPDATE financial.financial_twin_cash_flow SET planned_schedule=null WHERE twin_version_id=?",v.twinVersionId());
        assertThat(flows(v.twinVersionId(),s)).isEmpty();
        var old=json.readValue("{\"sourceKey\":\"cfe_old\",\"direction\":\"IN\",\"amount\":1,\"dueAt\":\"2026-09-19T00:00:00Z\",\"reconciliation\":\"UNMATCHED\"}",BaselineInput.ScheduledCash.class);
        assertThat(old.userPlanned()).isFalse();
    }

    private String rule(LocalDate from,int day) { return "{\"frequency\":\"MONTHLY\",\"interval\":1,\"dayOfMonth\":"+day+",\"effectiveFrom\":\""+from+"\",\"effectiveTo\":null,\"invalidDayPolicy\":\"LAST_CALENDAR_DAY\"}"; }
    private String insert(TwinScope scope,Long store,LocalDate date,String direction,long amount,String rule,boolean excluded) {
        String id="cfe_"+UUID.randomUUID();
        jdbc.update("""
            INSERT INTO financial.cash_flow_event(business_id,store_id,public_id,event_type,direction,amount,flow_status,category,
            expected_at,affects_cash_balance,source_type,is_one_time,is_excluded,user_confirmed,classification_source,
            recurrence_rule,review_status,created_at,updated_at)
            VALUES(?,?,?,'USER_PLANNED',?,?,'PLANNED','UNKNOWN',?,true,'USER',?,?,true,'USER_INPUT',CAST(? AS jsonb),'CONFIRMED','2020-01-01','2020-01-01')
            """,scope.businessId(),store,id,direction,amount,date.atStartOfDay(SEOUL).toOffsetDateTime(),rule==null,excluded,rule);
        return id;
    }
}
