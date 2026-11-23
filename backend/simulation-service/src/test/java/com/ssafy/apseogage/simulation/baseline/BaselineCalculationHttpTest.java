package com.ssafy.apseogage.simulation.baseline;

import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.simulation.PostgresTestSupport;
import com.ssafy.apseogage.simulation.baseline.application.*;
import com.ssafy.apseogage.simulation.baseline.infrastructure.BaselineCalculationRepository;
import com.ssafy.apseogage.simulation.engine.infrastructure.*;
import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.net.http.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties="apseogage.baseline.worker.enabled=false")
@ActiveProfiles({"test","api"}) @Import(PostgresTestSupport.class)
class BaselineCalculationHttpTest {
    @LocalServerPort int port;
    @Autowired BaselineCalculationService service;
    @Autowired BaselineCalculationRepository repository;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;
    @BeforeEach void clear(){jdbc.update("delete from simulation.baseline_calculation");}
    HttpResponse<String> request(String method,String query,String body,String user,String store) throws Exception {
        var builder=HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/internal/baseline-results"+query))
                .header("X-Business-Id","77").header("X-Internal-Caller","gateway-api").header("X-Request-Id","http-baseline");
        if(user!=null)builder.header("X-User-Id",user);if(store!=null)builder.header("X-Store-Id",store);
        builder.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body));
        if(body!=null)builder.header("Content-Type","application/json");
        return HttpClient.newHttpClient().send(builder.build(),HttpResponse.BodyHandlers.ofString());
    }

    @Test void noRowIsExplicitNullWithoutGetSideEffectsAndScopeIsRequired() throws Exception {
        var response=request("GET","?storeId=42&twinVersion=18",null,"7","42");assertThat(response.statusCode()).isEqualTo(200);
        var json=mapper.readTree(response.body());assertThat(json.path("status").asText()).isEqualTo("NOT_REQUESTED");
        for(String key:List.of("asOf","inputVersion","assumptionVersion","modelVersion","engineVersion","minimumReserveAmount","monthly","monthlyRisk","daily","dailyRisk")) {
            assertThat(json.has(key)).as(key).isTrue();assertThat(json.get(key).isNull()).as(key).isTrue();
        }
        assertThat(request("GET","?storeId=42&twinVersion=18",null,null,"42").statusCode()).isEqualTo(401);
        assertThat(request("GET","?storeId=42&twinVersion=18",null,"7",null).statusCode()).isEqualTo(404);
        assertThat(request("GET","?storeId=42&twinVersion=18",null,"7","43").statusCode()).isEqualTo(404);
        assertThat(request("GET","?storeId=42&twinVersion=0",null,"7","42").statusCode()).isEqualTo(400);
        assertThat(jdbc.queryForObject("select count(*) from simulation.baseline_calculation",Integer.class)).isZero();
    }

    @Test void retryAbsentIsNotReadyAndPendingIsIdempotentWithoutRecalculation() throws Exception {
        String body="{\"storeId\":42,\"twinVersion\":18}";
        var absent=request("POST","/retry",body,"8","42");assertThat(absent.statusCode()).isEqualTo(409);
        assertThat(mapper.readTree(absent.body()).path("code").asText()).isEqualTo("TWIN_NOT_READY");
        var p=BaselineCalculationTest.payload();service.onTwinUpdated(BaselineCalculationTest.event(p),p);
        var pending=request("POST","/retry",body,"8","42");assertThat(pending.statusCode()).isEqualTo(200);
        assertThat(mapper.readTree(pending.body()).path("status").asText()).isEqualTo("PENDING");
        assertThat(repository.find(77,42,18).orElseThrow().attempt()).isZero();
        assertThat(request("POST","/retry",body,"8","43").statusCode()).isEqualTo(404);
        assertThat(request("POST","/retry","{\"storeId\":42,\"twinVersion\":1.5}","8","42").statusCode()).isEqualTo(400);
    }

    @Test void succeededWireContainsIntegerMoneyAndNullDailyAndGoalWithoutPrivateActor() throws Exception {
        var snapshot=ApprovedBaselineInputAdapterTest.body();
        ApprovedBaselineInputAdapterTest.object(ApprovedBaselineInputAdapterTest.object(snapshot,"approvedBaseline"),"readiness").put("daily",false);
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/internal/twins/77/versions/18",exchange->{byte[] bytes=mapper.writeValueAsBytes(snapshot);exchange.getResponseHeaders().set("Content-Type","application/json");exchange.sendResponseHeaders(200,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();});server.start();
        try {
            var p=BaselineCalculationTest.payload();service.onTwinUpdated(BaselineCalculationTest.event(p),p);
            new BaselineCalculationWorker(repository,new RestTwinSnapshotClient("http://127.0.0.1:"+server.getAddress().getPort()),mapper).runNext();
            var response=request("GET","?storeId=42&twinVersion=18",null,"8","42");assertThat(response.statusCode()).isEqualTo(200);
            var json=mapper.readTree(response.body());assertThat(json.path("status").asText()).isEqualTo("SUCCEEDED");
            assertThat(json.path("monthly").get(0).path("endingBalance").longValue()).isEqualTo(3000);
            assertThat(json.path("monthlyRisk").get("minimumGoalMargin").isNull()).isTrue();
            assertThat(json.get("daily").isNull()).isTrue();assertThat(json.get("dailyRisk").isNull()).isTrue();
            assertThat(json.has("userId")).isFalse();assertThat(json.has("requestId")).isFalse();
        } finally {server.stop(0);}
    }
}
