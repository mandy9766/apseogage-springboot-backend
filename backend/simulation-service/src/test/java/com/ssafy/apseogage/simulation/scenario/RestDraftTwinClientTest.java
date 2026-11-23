package com.ssafy.apseogage.simulation.scenario;
import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.simulation.scenario.application.*;
import com.ssafy.apseogage.simulation.scenario.infrastructure.RestDraftTwinClient;
import com.ssafy.apseogage.simulation.scenario.application.ScenarioStorageService.Scope;
import com.sun.net.httpserver.HttpServer;
import java.net.*;import java.nio.charset.StandardCharsets;import java.util.*;
import org.junit.jupiter.api.*;
import tools.jackson.databind.json.JsonMapper;
class RestDraftTwinClientTest {
    HttpServer server;RestDraftTwinClient client;int calls;String snapshot,view,reference,frozen;tools.jackson.databind.node.ObjectNode computed;com.ssafy.apseogage.simulation.baseline.application.BaselineCalculationService calculations;List<String> paths;
    @BeforeEach void setup() throws Exception {
        calls=0;paths=new ArrayList<>();view="{\"twinVersion\":14,\"simulationReady\":false}";
        snapshot="{\"businessId\":77,\"storeId\":42,\"twinVersionId\":88,\"versionNo\":14}";
        reference=snapshot;
        frozen="""
          {"twinVersion":14,"simulationReady":false,"readiness":{"monthly":true},"asOf":"2026-09-17T00:00:00Z",
           "assumptionVersion":"approved-1","minimumReserveAmount":999,"forecastBasis":{"modelVersion":"forecast-1"}}
          """;
        var mapper=JsonMapper.builder().build();
        var result=(tools.jackson.databind.node.ObjectNode)mapper.readTree(frozen);computed=result;
        result.put("businessId",77).put("storeId",42).put("inputVersion",2).put("status","SUCCEEDED").put("modelVersion","forecast-1");
        var months=result.putArray("monthly");for(int i=0;i<12;i++)months.addObject();
        calculations=org.mockito.Mockito.mock(com.ssafy.apseogage.simulation.baseline.application.BaselineCalculationService.class);
        org.mockito.Mockito.when(calculations.response(org.mockito.ArgumentMatchers.any())).thenReturn(result);
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/internal",ex->{calls++;paths.add(ex.getRequestURI().toString());
            assertThat(ex.getRequestHeaders().getFirst("X-User-Id")).isEqualTo("7");
            assertThat(ex.getRequestHeaders().getFirst("X-Business-Id")).isEqualTo("77");
            assertThat(ex.getRequestHeaders().getFirst("X-Store-Id")).isEqualTo("42");
            String body=ex.getRequestURI().getPath().endsWith("baseline")?frozen:ex.getRequestURI().getPath().contains("twin-views")?view:ex.getRequestURI().getPath().contains("references")?reference:snapshot;
            byte[] bytes=body.getBytes(StandardCharsets.UTF_8);ex.getResponseHeaders().add("Content-Type","application/json");
            ex.sendResponseHeaders(200,bytes.length);ex.getResponseBody().write(bytes);ex.close();});server.start();
        client=new RestDraftTwinClient("http://127.0.0.1:"+server.getAddress().getPort(),JsonMapper.builder().build());
    }
    @AfterEach void stop(){server.stop(0);}
    @Test void latestIsResolvedThenExactSnapshotIsVerified(){
        assertThat(client.resolve(new Scope(7,77,42),null)).isEqualTo(new DraftTwinPort.Basis(77,42,88,14));
        assertThat(paths).containsExactly("/internal/twin-views/current","/internal/twins/77/versions/14");
    }
    @Test void incompleteReadinessStillAllowsOwnedDraftWithoutRequestingCalculation(){
        frozen=frozen.replace("true","false");computed.put("status","NOT_REQUESTED");
        assertThat(client.resolve(new Scope(7,77,42),14L)).isEqualTo(new DraftTwinPort.Basis(77,42,88,14));
        assertThat(paths).containsExactly("/internal/twin-views/versions/14","/internal/twins/77/versions/14");
        org.mockito.Mockito.verifyNoInteractions(calculations);
    }
    @Test void mismatchedScopeOrVersionAndFractionalIdsAreRejected(){
        for(String bad:List.of(snapshot.replace("77","999"),snapshot.replace("14","13"),snapshot.replace("88","88.5"))){
            snapshot=bad;assertThatThrownBy(()->client.resolve(new Scope(7,77,42),14L)).isInstanceOf(com.ssafy.apseogage.simulation.common.error.BusinessException.class);
        }
    }
    @Test void pendingCalculationDoesNotBlockEditing(){
        computed.put("status","PENDING");
        assertThat(client.resolve(new Scope(7,77,42),14L).internalVersionId()).isEqualTo(88);
        org.mockito.Mockito.verifyNoInteractions(calculations);
    }
    @Test void requestedVersionMustMatchResolvedVersion(){
        assertThatThrownBy(()->client.resolve(new Scope(7,77,42),13L))
            .isInstanceOf(com.ssafy.apseogage.simulation.common.error.BusinessException.class);
        assertThat(paths).containsExactly("/internal/twin-views/versions/13");
    }
    @Test void existingReferenceCanBeReadWithoutSimulationReadiness(){view=view.replace("true","false");
        assertThat(client.reference(new Scope(7,77,42),88).versionNo()).isEqualTo(14);
        assertThat(paths).containsExactly("/internal/twin-version-references/88");
    }
}
