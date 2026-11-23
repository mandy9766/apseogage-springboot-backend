package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.twin.application.TwinVersionWriter;
import com.ssafy.apseogage.financial.twin.application.TwinMonthDetailService;
import com.ssafy.apseogage.financial.twin.infrastructure.TwinBaselineRepository;
import com.ssafy.apseogage.financial.twin.infrastructure.TwinRepository;
import com.ssafy.apseogage.financial.twin.domain.TwinScope;
import java.time.*;
import java.util.*;
import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.mockito.ArgumentCaptor;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.contains;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class TwinMonthDetailTest {
    @MockitoSpyBean JdbcTemplate jdbc;
    @Autowired TwinVersionWriter writer;
    @Autowired TwinMonthDetailService details;
    @Autowired TwinBaselineRepository baselines;
    @Autowired Clock clock;
    @LocalServerPort int port;
    private static final ZoneId KST=ZoneId.of("Asia/Seoul");

    @Test void frozenAmountsIdentityAndOriginalNameSurviveSourceMutationAndPaging() {
        long business=Math.abs(UUID.randomUUID().getMostSignificantBits()%1_000_000_000)+10_000;
        long store=business+1;
        Instant at=clock.instant().minusSeconds(3600);
        YearMonth month=YearMonth.from(at.atZone(KST));
        Instant occurred=month.atDay(2).atTime(12,0).atZone(KST).toInstant();
        if(occurred.isAfter(at))occurred=month.atDay(1).atStartOfDay(KST).toInstant();
        String in=event(business,store,"IN",3000,"김철수",occurred,"OPERATING_INCOME",true);
        String out=event(business,store,"OUT",1000,"임대인",occurred,"RENT",true);
        event(business,store,"OUT",700,"이체",occurred,"INTERNAL_TRANSFER",true);
        event(business,store,"IN",900,"POS",occurred,"SALES",false);
        var version=writer.create(new TwinScope(business,store),"INITIAL_SYNC");
        var ctx=new InternalContext(7,business,store,"gateway-api");
        jdbc.update("UPDATE financial.cash_flow_event SET counterparty_name='변경됨',category='OTHER',amount=99999 WHERE business_id=?",business);
        var all=details.detail(ctx,version.versionNo(),month.toString(),"ALL",1,1);
        assertThat(all.summary().cashIn()).isEqualTo(3000);
        assertThat(all.summary().cashOut()).isEqualTo(1000);
        assertThat(all.summary().netCashFlow()).isEqualTo(2000);
        assertThat(all.summary().transactionCount()).isEqualTo(2);
        var diagnostic=baselines.find(version.twinVersionId()).orElseThrow().diagnostic().analyzedMonths().stream()
            .filter(m->month.toString().equals(m.month())).findFirst().orElseThrow();
        assertThat(all.summary().cashIn()).isEqualTo(diagnostic.cashIn());
        assertThat(all.summary().cashOut()).isEqualTo(diagnostic.cashOut());
        assertThat(all.totalElements()).isEqualTo(2);
        assertThat(all.totalPages()).isEqualTo(2);
        var second=details.detail(ctx,version.versionNo(),month.toString(),"ALL",2,1);
        assertThat(second.summary()).isEqualTo(all.summary());
        assertThat(List.of(all.items().getFirst().id(),second.items().getFirst().id())).containsExactly(in,out);
        assertThat(all.items().getFirst().displayName()).isEqualTo("김철수");
        assertThat(second.items().getFirst().displayName()).isEqualTo("임대인");
        assertThat(second.items().getFirst().category()).isEqualTo("RENT");
        assertThat(details.detail(ctx,version.versionNo(),month.toString(),"ALL",1,1).items()).isEqualTo(all.items());
        var filtered=details.detail(ctx,version.versionNo(),month.toString(),"OUT",1,20);
        assertThat(filtered.totalElements()).isEqualTo(1);
        assertThat(filtered.summary()).isEqualTo(all.summary());
        event(business,store,"OUT",10000,"신규",occurred,"OTHER",true);
        assertThat(details.detail(ctx,version.versionNo(),month.toString(),"ALL",1,20).summary()).isEqualTo(all.summary());
    }

    @Test void previouslyMaskedSnapshotIsNotReconstructedFromCurrentSource() {
        long business=Math.abs(UUID.randomUUID().getMostSignificantBits()%1_000_000_000)+70_000;
        long store=business+1;
        YearMonth month=YearMonth.from(clock.instant().atZone(KST));
        event(business,store,"IN",100,"홍길동",month.atDay(1).atStartOfDay(KST).toInstant(),"OTHER",true);
        var version=writer.create(new TwinScope(business,store),"INITIAL_SYNC");
        jdbc.update("UPDATE financial.financial_twin_cash_flow SET display_name='홍○○' WHERE twin_version_id=?",version.twinVersionId());
        jdbc.update("UPDATE financial.cash_flow_event SET counterparty_name='현재 다른 이름' WHERE business_id=?",business);
        var detail=details.detail(new InternalContext(7,business,store,"gateway-api"),version.versionNo(),month.toString(),"ALL",1,20);
        assertThat(detail.items().getFirst().displayName()).isEqualTo("홍○○");
        assertThatThrownBy(()->details.detail(new InternalContext(7,business+1,store,"gateway-api"),version.versionNo(),month.toString(),"ALL",1,20))
            .isInstanceOf(BusinessException.class);
    }

    @Test void oldIdentityUnknownAndInvalidScopeOrParametersFailClosed() {
        long business=Math.abs(UUID.randomUUID().getMostSignificantBits()%1_000_000_000)+20_000;
        long store=business+1;
        Instant now=clock.instant().minusSeconds(3600);
        YearMonth month=YearMonth.from(now.atZone(KST));
        event(business,store,"IN",100,"홍길동",month.atDay(1).atStartOfDay(KST).toInstant(),"OTHER",true);
        var version=writer.create(new TwinScope(business,store),"INITIAL_SYNC");
        jdbc.update("UPDATE financial.financial_twin_cash_flow SET source_public_id=NULL,display_name=NULL WHERE twin_version_id=?",version.twinVersionId());
        var ctx=new InternalContext(7,business,store,"gateway-api");
        var old=details.detail(ctx,version.versionNo(),month.toString(),"ALL",1,20);
        assertThat(old.items().getFirst().id()).isNull();
        assertThat(old.items().getFirst().displayName()).isNull();
        assertThatThrownBy(()->details.detail(new InternalContext(7,business,store+1,"gateway-api"),version.versionNo(),month.toString(),"ALL",1,20)).isInstanceOf(BusinessException.class);
        for(String bad:List.of("2026-13","2026-1","latest"))
            assertThatThrownBy(()->details.detail(ctx,version.versionNo(),bad,"ALL",1,20)).isInstanceOf(BusinessException.class);
        for(String bad:List.of("all","IN,OUT","123"))
            assertThatThrownBy(()->details.detail(ctx,version.versionNo(),month.toString(),bad,1,20)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->details.detail(ctx,0,month.toString(),"ALL",1,20)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->details.detail(ctx,version.versionNo(),month.toString(),"ALL",0,20)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->details.detail(ctx,version.versionNo(),month.toString(),"ALL",1,101)).isInstanceOf(BusinessException.class);
    }

    @Test void sourceKnownCutoffAndTieOrderAreStableAndUnsafeTotalsAreRejected() {
        long business=Math.abs(UUID.randomUUID().getMostSignificantBits()%1_000_000_000)+30_000;
        long store=business+1;
        Instant now=clock.instant().minusSeconds(3600);
        YearMonth month=YearMonth.from(now.atZone(KST));
        Instant occurred=month.atDay(1).atStartOfDay(KST).toInstant();
        String first=event(business,store,"IN",100,"홍길동",occurred,"OTHER",true);
        String second=event(business,store,"IN",200,"김지수",occurred,"OTHER",true);
        String late=event(business,store,"OUT",500,"늦음",occurred,"OTHER",true);
        jdbc.update("UPDATE financial.cash_flow_event SET created_at=now()+interval '1 day',updated_at=now()+interval '1 day' WHERE public_id=?",late);
        var version=writer.create(new TwinScope(business,store),"INITIAL_SYNC");
        var ctx=new InternalContext(7,business,store,"gateway-api");
        var page1=details.detail(ctx,version.versionNo(),month.toString(),"ALL",1,1);
        var page2=details.detail(ctx,version.versionNo(),month.toString(),"ALL",2,1);
        assertThat(page1.summary().cashIn()).isEqualTo(300);
        assertThat(page1.summary().cashOut()).isZero();
        assertThat(page1.totalElements()).isEqualTo(2);
        assertThat(List.of(page1.items().getFirst().id(),page2.items().getFirst().id()))
            .containsExactlyElementsOf(List.of(first,second).stream().sorted().toList());
        assertThat(details.detail(ctx,version.versionNo(),month.toString(),"ALL",1,1).items()).isEqualTo(page1.items());
        assertThat(details.detail(ctx,version.versionNo(),month.minusMonths(1).toString(),"ALL",1,20).dataStatus()).isEqualTo("INCOMPLETE");
        jdbc.update("UPDATE financial.financial_twin_cash_flow SET amount=9007199254740991 WHERE twin_version_id=? AND source_public_id IN (?,?)",
            version.twinVersionId(),first,second);
        assertThatThrownBy(()->details.detail(ctx,version.versionNo(),month.toString(),"ALL",1,20))
            .isInstanceOf(BusinessException.class);
    }

    @Test void actualInternalHttpPreservesExplicitLegacyNullsAndRejectsBadQuery() throws Exception {
        long business=Math.abs(UUID.randomUUID().getMostSignificantBits()%1_000_000_000)+40_000;
        long store=business+1;
        YearMonth month=YearMonth.from(clock.instant().atZone(KST));
        event(business,store,"IN",100,"홍길동",month.atDay(1).atStartOfDay(KST).toInstant(),"OTHER",true);
        var version=writer.create(new TwinScope(business,store),"INITIAL_SYNC");
        jdbc.update("UPDATE financial.financial_twin_cash_flow SET source_public_id=NULL,display_name=NULL WHERE twin_version_id=?",version.twinVersionId());
        String path="/internal/twin-views/versions/"+version.versionNo()+"/months/"+month;
        var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path))
            .header("X-User-Id","7").header("X-Business-Id",Long.toString(business))
            .header("X-Store-Id",Long.toString(store)).header("X-Internal-Caller","gateway-api").GET().build();
        var reply=HttpClient.newHttpClient().send(request,HttpResponse.BodyHandlers.ofString());
        assertThat(reply.statusCode()).as(reply.body()).isEqualTo(200);
        assertThat(reply.body()).contains("\"id\":null","\"displayName\":null");
        var invalid=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path+"?size=101"))
            .header("X-User-Id","7").header("X-Business-Id",Long.toString(business))
            .header("X-Store-Id",Long.toString(store)).header("X-Internal-Caller","gateway-api").GET().build();
        assertThat(HttpClient.newHttpClient().send(invalid,HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(400);
    }

    @Test void historicalVersionWithoutAnyBaselineStillReturnsFrozenEvidenceAsIncomplete() {
        long business=Math.abs(UUID.randomUUID().getMostSignificantBits()%1_000_000_000)+50_000;
        long store=business+1;
        YearMonth month=YearMonth.from(clock.instant().atZone(KST));
        String id=event(business,store,"IN",333,"홍길동",month.atDay(1).atStartOfDay(KST).toInstant(),"OTHER",true);
        var version=writer.create(new TwinScope(business,store),"INITIAL_SYNC");
        // Model a pre-baseline historical row set: no projection or diagnostic exists at all.
        jdbc.update("DELETE FROM financial.diagnostic_snapshot WHERE twin_version_id=?",version.twinVersionId());
        jdbc.update("DELETE FROM financial.financial_twin_baseline WHERE twin_version_id=?",version.twinVersionId());
        assertThat(baselines.find(version.twinVersionId())).isEmpty();
        jdbc.update("UPDATE financial.financial_twin_cash_flow SET source_public_id=NULL,display_name=NULL WHERE twin_version_id=?",version.twinVersionId());
        var old=details.detail(new InternalContext(7,business,store,"gateway-api"),version.versionNo(),month.toString(),"ALL",1,20);
        assertThat(old.dataStatus()).isEqualTo("INCOMPLETE");
        assertThat(old.summary().cashIn()).isEqualTo(333);
        assertThat(old.summary().cashOut()).isZero();
        assertThat(old.summary().transactionCount()).isEqualTo(1);
        assertThat(old.items()).hasSize(1);
        assertThat(old.items().getFirst().id()).isNull();
        assertThat(old.items().getFirst().displayName()).isNull();
        assertThat(id).startsWith("cfe_");
    }

    @Test void captureOriginalNamesAcrossBoundedBatchBoundaryAndPreservesAbsentNames() {
        long business=Math.abs(UUID.randomUUID().getMostSignificantBits()%1_000_000_000)+60_000;
        long store=business+1;
        YearMonth month=YearMonth.from(clock.instant().atZone(KST));
        Instant occurred=month.atDay(1).atStartOfDay(KST).toInstant();
        int named=TwinRepository.DISPLAY_BATCH_SIZE+2;
        for(int i=0;i<named;i++)event(business,store,"IN",1,"김철수",occurred,"OTHER",true);
        event(business,store,"IN",1,null,occurred,"OTHER",true);
        event(business,store,"IN",1,"   ",occurred,"OTHER",true);
        clearInvocations(jdbc);
        var version=writer.create(new TwinScope(business,store),"INITIAL_SYNC");
        var batches=ArgumentCaptor.forClass(BatchPreparedStatementSetter.class);
        verify(jdbc,times(2)).batchUpdate(contains("UPDATE financial.financial_twin_cash_flow SET display_name"),batches.capture());
        assertThat(batches.getAllValues().stream().map(BatchPreparedStatementSetter::getBatchSize).toList())
            .containsExactly(TwinRepository.DISPLAY_BATCH_SIZE,2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.financial_twin_cash_flow WHERE twin_version_id=?",Integer.class,version.twinVersionId()))
            .isEqualTo(named+2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.financial_twin_cash_flow WHERE twin_version_id=? AND display_name='김철수'",Integer.class,version.twinVersionId()))
            .isEqualTo(named);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.financial_twin_cash_flow WHERE twin_version_id=? AND display_name IS NULL",Integer.class,version.twinVersionId()))
            .isEqualTo(2);
        jdbc.update("UPDATE financial.cash_flow_event SET counterparty_name='변경됨' WHERE business_id=?",business);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.financial_twin_cash_flow WHERE twin_version_id=? AND display_name='김철수'",Integer.class,version.twinVersionId()))
            .isEqualTo(named);
    }

    private String event(long business,long store,String direction,long amount,String name,Instant occurred,String category,boolean cash) {
        String id=PublicId.generate(PublicId.Prefix.CASH_FLOW_EVENT).value();
        jdbc.update("""
            INSERT INTO financial.cash_flow_event(business_id,store_id,event_type,direction,amount,flow_status,occurred_at,category,
                source_type,affects_cash_balance,is_excluded,is_one_time,created_at,updated_at,classification_source,user_confirmed,review_status,public_id,counterparty_name)
            VALUES(?,?,'BANK_TRANSACTION',?,?,'OBSERVED',?,?, 'BANK',?,false,false,?,?, 'UNCLASSIFIED',true,'NEEDS_REVIEW',?,?)
            """,business,store,direction,amount,OffsetDateTime.ofInstant(occurred,ZoneOffset.UTC),category,cash,
            OffsetDateTime.ofInstant(clock.instant().minusSeconds(7200),ZoneOffset.UTC),OffsetDateTime.ofInstant(clock.instant().minusSeconds(7200),ZoneOffset.UTC),id,name);
        return id;
    }
}
