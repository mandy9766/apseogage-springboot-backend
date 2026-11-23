package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.assertThat;
import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import java.net.URI;
import java.net.http.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import({PostgresTestSupport.class,RedisTestSupport.class})
class TwinBuildHttpTest {
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired com.ssafy.apseogage.financial.twin.application.TwinVersionWriter writer;
    @Autowired java.time.Clock clock;
    final HttpClient http=HttpClient.newHttpClient();

    @Test void historicalOnlyCashDoesNotInventKnownCurrentMonthZeros() throws Exception {
        long scope=2591614;
        var prior=java.time.YearMonth.from(clock.instant().atZone(java.time.ZoneId.of("Asia/Seoul"))).minusMonths(1);
        var observed=prior.atDay(10).atStartOfDay(java.time.ZoneId.of("Asia/Seoul")).toOffsetDateTime();
        jdbc.update("""
                INSERT INTO financial.cash_flow_event(business_id,store_id,event_type,direction,amount,flow_status,occurred_at,
                  source_type,affects_cash_balance,is_excluded,is_one_time,created_at,updated_at,classification_source,user_confirmed,review_status,public_id)
                VALUES(?,?,'BANK_TRANSACTION','IN',3000,'OBSERVED',?,'BANK',true,false,false,?,?,
                  'UNCLASSIFIED',true,'NEEDS_REVIEW',?)
                """,scope,scope,observed,observed,observed,"cfe_"+UUID.randomUUID());
        writer.create(new com.ssafy.apseogage.financial.twin.domain.TwinScope(scope,scope),"INITIAL_SYNC");
        var twin=send(request("/internal/twin-views/current",scope).GET().build());
        var baseline=send(request("/internal/twin-views/baseline?include=monthly",scope).GET().build());
        assertThat(twin.statusCode()).as(twin.body()).isEqualTo(200);
        assertThat(baseline.statusCode()).as(baseline.body()).isEqualTo(200);
        var diagnostic=json.readTree(twin.body()).path("diagnostic");
        assertThat(diagnostic.path("transactionCount").asInt()).isEqualTo(1);
        assertThat(diagnostic.path("analyzedMonths").get(10).path("cashIn").asLong()).isEqualTo(3000);
        var current=diagnostic.path("analyzedMonths").get(11);
        assertThat(current.path("dataStatus").asString()).isEqualTo("INCOMPLETE");
        for(String field:List.of("cashIn","cashOut","netCashFlow"))assertThat(current.path(field).isNull()).as(field).isTrue();
        var basis=json.readTree(baseline.body()).path("currentMonthBasis");
        for(String field:List.of("actualCashIn","actualCashOut"))assertThat(basis.path(field).isNull()).as("currentMonthBasis."+field).isTrue();
        for(String field:List.of("actualCashIn","actualCashOut","actualNetCashFlow"))assertThat(diagnostic.path(field).isNull()).as("diagnostic."+field).isTrue();
    }

    @Test void retryHttpRequiresOriginalStoreAndRestoresTheSameRetryJob() throws Exception {
        long scope=2591613;
        var first=post(scope,UUID.randomUUID().toString(),"{\"reason\":\"NEW_DATA\"}");
        String id=json.readTree(first.body()).path("jobId").asString();
        jdbc.update("UPDATE financial.twin_build_job SET status='FAILED',retryable=true,error_code='TWIN_BUILD_FAILED' WHERE job_id=?",id);
        String path="/internal/twin-builds/jobs/"+id+"/retry",key=UUID.randomUUID().toString();
        assertThat(send(request(path,scope).setHeader("X-Store-Id",Long.toString(scope+1)).header("Idempotency-Key",key)
                .POST(HttpRequest.BodyPublishers.noBody()).build()).statusCode()).isEqualTo(404);
        var retry=send(request(path,scope).header("Idempotency-Key",key).POST(HttpRequest.BodyPublishers.noBody()).build());
        assertThat(retry.statusCode()).as(retry.body()).isEqualTo(202);
        var body=json.readTree(retry.body());assertThat(body.path("job").path("retryOfJobId").asString()).isEqualTo(id);
        var replay=send(request(path,scope).header("Idempotency-Key",key).POST(HttpRequest.BodyPublishers.noBody()).build());
        assertThat(replay.statusCode()).isEqualTo(200);assertThat(replay.body()).isEqualTo(retry.body());
        var status=send(request("/internal/twin-builds/jobs/"+body.path("job").path("jobId").asString(),scope).GET().build());
        var saved=json.readTree(status.body()).path("job");
        assertThat(saved.path("requestId").asString()).isNotBlank();
        assertThat(saved.path("updatedAt").asString()).isNotBlank();
        assertThat(saved.path("progressPercent").isNull()).isTrue();
    }

    @Test void partialRevenueAndCostReferencesStayFrozenAcrossNewVersions() throws Exception {
        long scope=2591611;
        long source=jdbc.queryForObject("""
                INSERT INTO financial.data_source(business_id,store_id,source_type,connection_status,is_mock,public_id,
                  provides_item_level_sales,provider,created_at,updated_at)
                VALUES(?,?,'POS','DISCONNECTED',true,?,false,'TOSS_PLACE',now(),now()) RETURNING data_source_id
                """,Long.class,scope,scope,"ds_"+UUID.randomUUID());
        jdbc.update("""
                INSERT INTO financial.pos_daily_sales(sales_date,day_of_week,is_business_day,payment_method,gross_sales_amount,
                  cancel_amount,refund_amount,net_sales_amount,order_count,created_at,updated_at,business_id,data_source_id,store_id)
                VALUES(?,'MONDAY',true,'CARD',100,0,0,100,1,now()-interval '1 day',now()-interval '1 day',?,?,?)
                """,clock.instant().atZone(java.time.ZoneId.of("Asia/Seoul")).toLocalDate().minusDays(1),scope,source,scope);
        var twinScope=new com.ssafy.apseogage.financial.twin.domain.TwinScope(scope,scope);
        var first=writer.create(twinScope,"INITIAL_SYNC");
        jdbc.update("""
                INSERT INTO financial.financial_twin_assumption(twin_version_id,assumption_type,value_type,rate_value,
                  effective_from,effective_to,assumption_source,created_at,created_by_user_id)
                VALUES(?,'MATERIAL_COST_RATE','RATE',0.3,now()-interval '2 months',now()+interval '15 months','USER_APPROVED',now()-interval '1 hour',1)
                """,first.twinVersionId());
        writer.create(twinScope,"USER_CORRECTION");
        String path="/internal/twin-views/baseline?twinVersion=2&include=monthly";
        var before=send(request(path,scope).GET().build());assertThat(before.statusCode()).as(before.body()).isEqualTo(200);
        var body=json.readTree(before.body());var next=body.path("monthly").get(1);
        int days=java.time.YearMonth.parse(next.path("month").asString()).lengthOfMonth();
        assertThat(next.path("revenue").asLong()).isEqualTo(100L*days);
        assertThat(next.path("cashIn").isNull()).isTrue();
        // 확정 항목이 있으면 금액은 나가되 완전하다고 말하지 않는다 (FR-TWIN-008, a7ddea4d).
        assertThat(next.path("cost").isNull()).isFalse();
        assertThat(next.path("dataStatus").path("cost").asString()).isEqualTo("INCOMPLETE");
        assertThat(body.path("costComponents").get(0).path("componentId").asString()).isEqualTo("component_1");
        assertThat(before.body()).doesNotContain("assumption_","twinVersionId","sourceId","createdBy");
        jdbc.update("UPDATE financial.pos_daily_sales SET net_sales_amount=99999 WHERE business_id=?",scope);
        writer.create(twinScope,"INCREMENTAL_SYNC");
        assertThat(send(request(path,scope).GET().build()).body()).isEqualTo(before.body());
        assertThat(json.readTree(send(request("/internal/twin-views/current",scope).GET().build()).body()).path("twinVersion").asLong()).isEqualTo(3);
    }

    @Test void concurrentDifferentKeysPermitOnlyOneActiveJob() throws Exception {
        long scope=2591612;
        try(var executor=Executors.newFixedThreadPool(2)) {
            var gate=new CountDownLatch(1);var calls=new ArrayList<Future<HttpResponse<String>>>();
            for(int i=0;i<2;i++)calls.add(executor.submit(()->{gate.await();return post(scope,UUID.randomUUID().toString(),"{\"reason\":\"INITIAL\"}");}));
            gate.countDown();var statuses=new ArrayList<Integer>();
            for(var f:calls)statuses.add(f.get(30,TimeUnit.SECONDS).statusCode());
            assertThat(statuses).containsExactlyInAnyOrder(202,409);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.twin_build_job WHERE business_id=?",Integer.class,scope)).isEqualTo(1);
    }

    @Test void frozenPublicViewKeepsTwelveUnknownMonthsAndNeverMutatesOnGet() throws Exception {
        long scope=2591605;
        writer.create(new com.ssafy.apseogage.financial.twin.domain.TwinScope(scope,scope),"INITIAL_SYNC");
        var response=send(request("/internal/twin-views/baseline?include=monthly,daily",scope).GET().build());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        var body=json.readTree(response.body());
        assertThat(body.path("baselineId").asText()).startsWith("bsl_");
        assertThat(body.path("simulationReady").asBoolean()).isFalse();
        assertThat(body.path("monthly").size()).isEqualTo(12);
        var base=java.time.YearMonth.parse(body.path("baseMonth").asText());
        for(int i=0;i<12;i++) {
            var month=body.path("monthly").get(i);
            assertThat(month.path("month").asText()).isEqualTo(base.plusMonths(i).toString());
            for(String field:List.of("revenue","cost","cashIn","cashOut","netCashFlow","endingBalance"))assertThat(month.path(field).isNull()).as(field).isTrue();
        }
        for(String field:List.of("engineVersion","dailyRisk","monthlyRisk","minimumReserveAmount","daily"))assertThat(body.path(field).isNull()).as(field).isTrue();
        var twin=send(request("/internal/twin-views/current",scope).GET().build());
        assertThat(twin.statusCode()).as(twin.body()).isEqualTo(200);
        assertThat(json.readTree(twin.body()).path("currentCash").isNull()).isTrue();
        assertThat(twin.headers().firstValue("ETag")).contains("\"1\"");
        assertThat(twin.body()).doesNotContain("businessId","storeId","twinVersionId","sourceKey");
        assertThat(send(request("/internal/twin-views/versions/1",scope+1).GET().build()).statusCode()).isEqualTo(404);
        assertThat(send(request("/internal/twin-views/baseline?include=weekly",scope).GET().build()).statusCode()).isEqualTo(400);
        assertThat(send(request("/internal/twin-views/baseline?include=",scope).GET().build()).statusCode()).isEqualTo(400);
        assertThat(send(request("/internal/twin-views/baseline?twinVersion=",scope).GET().build()).statusCode()).isEqualTo(400);
        assertThat(send(request("/internal/twin-views/versions/0",scope).GET().build()).statusCode()).isEqualTo(400);
        assertThat(send(request("/internal/twin-views/baseline?include=monthly,daily",scope).GET().build()).body()).isEqualTo(response.body());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.financial_twin_version v JOIN financial.financial_twin t USING(financial_twin_id) WHERE t.business_id=?",Integer.class,scope)).isEqualTo(1);
    }

    @Test void pendingSharedCandidatesAllowAnalysisWithoutImplicitConfirmation() throws Exception {
        long scope=2591607;
        jdbc.update("""
                INSERT INTO financial.recurring_pattern(business_id,direction,frequency,interval_value,average_amount,
                pattern_status,created_at,updated_at,public_id,category_source,needs_review,occurrence_count)
                VALUES (?,'OUT','MONTHLY',1,100,'DETECTED',now(),now(),?,'MERCHANT_RULE',false,3)
                """,scope,"rp_"+UUID.randomUUID());
        var accepted=post(scope,UUID.randomUUID().toString(),"{\"reason\":\"INITIAL\"}");
        assertThat(accepted.statusCode()).as(accepted.body()).isEqualTo(202);
        assertThat(jdbc.queryForObject("SELECT pattern_status FROM financial.recurring_pattern WHERE business_id=?",
                String.class,scope)).isEqualTo("DETECTED");
    }

    @Test void durableReplayAndConflictsAreScopedOverRealHttp() throws Exception {
        long scope=2591601; String key=UUID.randomUUID().toString();
        var first=post(scope,key,"{\"reason\":\"INITIAL\"}");
        assertThat(first.statusCode()).as(first.body()).isEqualTo(202);
        var again=post(scope,key.toUpperCase(),"{\"reason\":\"INITIAL\"}");
        assertThat(again.statusCode()).isEqualTo(200);
        assertThat(again.body()).isEqualTo(first.body());
        assertThat(json.readTree(first.body()).path("type").asText()).isEqualTo("TWIN_BUILD");
        assertThat(post(scope,key,"{\"reason\":\"NEW_DATA\"}").statusCode()).isEqualTo(409);
        assertThat(post(scope,UUID.randomUUID().toString(),"{\"reason\":\"INITIAL\"}").statusCode()).isEqualTo(409);
        assertThat(post(scope+1,key,"{\"reason\":\"INITIAL\"}").statusCode()).isEqualTo(202);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.twin_build_job WHERE business_id=?",Integer.class,scope)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.outbox_event WHERE business_id=? AND event_type='FINANCIAL_SYNC_REQUESTED'",Integer.class,scope)).isEqualTo(1);
        String id=json.readTree(first.body()).path("jobId").asText();
        assertThat(send(request("/internal/twin-builds/jobs/"+id,scope+1).GET().build()).statusCode()).isEqualTo(404);
        assertThat(send(request("/internal/twin-builds/current-job",scope).GET().build()).body()).contains(id);
    }

    @Test void concurrentSameKeyCreatesOneJobAndOneOutbox() throws Exception {
        long scope=2591603; String key=UUID.randomUUID().toString();
        try(var executor=Executors.newFixedThreadPool(6)) {
            var start=new CountDownLatch(1);
            var calls=new ArrayList<Future<HttpResponse<String>>>();
            for(int i=0;i<6;i++) calls.add(executor.submit(()->{start.await();return post(scope,key,"{\"reason\":\"INITIAL\"}");}));
            start.countDown(); var ids=new HashSet<String>(); int created=0;
            for(var f:calls) { var r=f.get(30,TimeUnit.SECONDS); assertThat(r.statusCode()).as(r.body()).isIn(200,202);
                if(r.statusCode()==202)created++; ids.add(json.readTree(r.body()).path("jobId").asText()); }
            assertThat(created).isEqualTo(1); assertThat(ids).hasSize(1);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.outbox_event WHERE business_id=?",Integer.class,scope)).isEqualTo(1);
    }

    @Test void malformedDateKeyAndMissingStoreFailClosed() throws Exception {
        assertThat(post(2591604,"1-1-1-1-1","{\"reason\":\"INITIAL\"}").statusCode()).isEqualTo(400);
        assertThat(post(2591604,UUID.randomUUID().toString(),"{\"reason\":\"INITIAL\",\"baseDate\":\"2020-01-01\"}").statusCode()).isEqualTo(400);
        assertThat(post(2591604,UUID.randomUUID().toString(),"{\"reason\":\"INTERNAL\"}").statusCode()).isEqualTo(400);
        var r=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/internal/twin-builds"))
                .header("X-Business-Id","2591604").header("X-User-Id","1").header("X-Internal-Caller","gateway-api")
                .header("Idempotency-Key",UUID.randomUUID().toString()).header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"reason\":\"INITIAL\"}")).build();
        assertThat(send(r).statusCode()).isEqualTo(401);
    }

    HttpResponse<String> post(long scope,String key,String body) throws Exception {
        return send(request("/internal/twin-builds",scope).header("Idempotency-Key",key)
                .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build());
    }
    HttpRequest.Builder request(String path,long scope) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path)).header("X-Business-Id",Long.toString(scope))
                .header("X-Store-Id",Long.toString(scope)).header("X-User-Id","1").header("X-Internal-Caller","gateway-api");
    }
    HttpResponse<String> send(HttpRequest r) throws Exception {return http.send(r,HttpResponse.BodyHandlers.ofString());}
}
