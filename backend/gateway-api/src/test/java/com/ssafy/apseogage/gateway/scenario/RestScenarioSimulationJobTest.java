package com.ssafy.apseogage.gateway.scenario;
import static org.assertj.core.api.Assertions.*;
import com.sun.net.httpserver.HttpServer;import java.net.*;import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.*;import tools.jackson.databind.json.JsonMapper;
class RestScenarioSimulationJobTest {
    HttpServer server;RestScenarioSimulationClient client;String body;int statusCode=200;
    String requestPath,requestBody;com.sun.net.httpserver.Headers requestHeaders;
    @BeforeEach void setup()throws Exception{
        body="{\"storeId\":42,\"scenarioId\":\"scn_one\",\"job\":{\"jobId\":\"job_one\",\"type\":\"SIMULATION\",\"status\":\"FAILED\",\"scenarioVersion\":3,\"twinVersion\":14,\"progress\":null,\"error\":{\"code\":\"TWIN_SERVICE_UNAVAILABLE\",\"message\":\"secret credential\",\"retryable\":true},\"resultRef\":null,\"internalPk\":99}}";
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);server.createContext("/internal",ex->{
            assertThat(ex.getRequestHeaders().getFirst("X-User-Id")).isEqualTo("7");
            requestPath=ex.getRequestURI().getPath();requestBody=new String(ex.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);requestHeaders=ex.getRequestHeaders();
            byte[] b=body.getBytes(StandardCharsets.UTF_8);ex.getResponseHeaders().add("Content-Type","application/json");ex.sendResponseHeaders(statusCode,b.length);ex.getResponseBody().write(b);ex.close();});server.start();
        client=new RestScenarioSimulationClient("http://127.0.0.1:"+server.getAddress().getPort(),JsonMapper.builder().build());
    }
    @AfterEach void close(){server.stop(0);}
    @Test void scopedEnvelopeProjectsNoInternalFieldsOrUpstreamMessage(){
        var r=client.job(new RestScenarioSimulationClient.Scope(7,77,null,"trace"),"job_one");
        assertThat(r.storeId()).isEqualTo(42);assertThat(r.scenarioId()).isEqualTo("scn_one");
        assertThat(r.body().toString()).doesNotContain("secret","internalPk","storeId");
    }
    @Test void mismatchedIdentityFailsClosed(){body=body.replace("job_one","job_other");
        assertThatThrownBy(()->client.job(new RestScenarioSimulationClient.Scope(7,77,null,"trace"),"job_one")).isInstanceOf(com.ssafy.apseogage.gateway.common.error.BusinessException.class);
    }
    @Test void optimizationJobKeepsItsActualResultReference(){
        body=body.replace("SIMULATION","OPTIMIZATION").replace("\"resultRef\":null","\"resultRef\":{\"type\":\"OPTIMIZATION_RUN\",\"id\":\"opt_one\"}");
        var reply=client.job(new RestScenarioSimulationClient.Scope(7,77,null,"trace"),"job_one");
        assertThat(reply.body().path("resultRef").path("type").asString()).isEqualTo("OPTIMIZATION_RUN");
    }
    @Test void cancellationSendsOnlyVerifiedBusinessAndPreservesPendingAndCompletedStatuses(){
        var scope=new RestScenarioSimulationClient.Scope(7,77,42L,"trace");
        for(int status: new int[]{202,200}){
            statusCode=status;
            body="{\"jobId\":\"job_one\",\"status\":\""+(status==202?"RUNNING":"CANCELLED")+"\",\"cancelRequestedAt\":\"2026-09-19T00:00:00Z\",\"privateField\":\"secret\"}";
            var reply=client.cancel(scope,"job_one");
            assertThat(reply.status()).isEqualTo(status);
            assertThat(reply.body().has("privateField")).isFalse();
            assertThat(requestPath).isEqualTo("/internal/simulation-jobs/job_one/cancel");
            assertThat(requestBody).isEqualTo("{\"businessId\":77}");
            assertThat(requestHeaders.getFirst("X-Business-Id")).isEqualTo("77");
            assertThat(requestHeaders.getFirst("X-Store-Id")).isEqualTo("42");
            assertThat(requestHeaders.getFirst("X-Internal-Caller")).isEqualTo("gateway-api");
        }
    }
    @Test void finishedCancellationMapsConflict(){
        statusCode=409;body="{\"code\":\"JOB_ALREADY_FINISHED\",\"message\":\"private\"}";
        assertThatThrownBy(()->client.cancel(new RestScenarioSimulationClient.Scope(7,77,42L,"trace"),"job_one"))
                .isInstanceOfSatisfying(com.ssafy.apseogage.gateway.common.error.BusinessException.class,
                        error->assertThat(error.errorCode()).isEqualTo(com.ssafy.apseogage.gateway.common.error.ErrorCode.JOB_ALREADY_FINISHED));
    }
}
