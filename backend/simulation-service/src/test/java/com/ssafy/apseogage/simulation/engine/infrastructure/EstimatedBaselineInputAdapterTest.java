package com.ssafy.apseogage.simulation.engine.infrastructure;

import static org.assertj.core.api.Assertions.*;
import static com.ssafy.apseogage.simulation.engine.infrastructure.ApprovedBaselineInputAdapterTest.*;
import com.ssafy.apseogage.simulation.engine.domain.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

public class EstimatedBaselineInputAdapterTest {
    @Test void ordinaryCardHttpConsumerUsesEstimatedLedgerAndItsOwnReserve() throws Exception {
        var server=com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/internal/twins/77/versions/18",exchange->{
            var bytes=new tools.jackson.databind.ObjectMapper().writeValueAsBytes(estimated());
            exchange.getResponseHeaders().set("Content-Type","application/json");exchange.sendResponseHeaders(200,bytes.length);
            exchange.getResponseBody().write(bytes);exchange.close();
        });server.start();
        try {
            var client=new RestTwinSnapshotClient("http://127.0.0.1:"+server.getAddress().getPort());
            var input=client.fetchProjectionInputs(77,42,18,Money.of(555),"card-job",8L);
            assertThat(input.daily().minimumReserve()).isEqualTo(Money.of(555));
            assertThat(new SimulationEngine().runDaily(input.daily()).risk().minimumBalance()).isEqualTo(Money.of(-2000));
        } finally {server.stop(0);}
    }
    @Test void computesEstimatedLedgerWithoutApprovalAndKeepsRealRequester() {
        var input=ApprovedBaselineInputAdapter.adapt(estimated(),77,42,18,Money.ZERO);
        assertThat(input.frozenUserId()).isEqualTo(7L);
        assertThat(new SimulationEngine().runMonthly(input.projection().monthly()).months().getFirst().endingBalance()).isEqualTo(Money.of(3000));
    }
    @ParameterizedTest @ValueSource(strings={"both","approval","confirmation","futureEvidence","model","asOf","hash","context","version","scope","missingEvidence"})
    void rejectsInvalidEstimate(String change) {
        var b=estimated();var e=object(b,"estimatedBaseline");
        switch(change) {
            case "both" -> b.put("approvedBaseline",body().get("approvedBaseline"));
            case "approval" -> e.put("approvedByUserId",7L);
            case "confirmation" -> object(e,"assumptions").put("confirmations",Map.of("operatingCosts","CONFIRMED"));
            case "futureEvidence" -> e.put("evidence",List.of(evidence("2026-09-18T00:00:00Z")));
            case "model" -> e.put("modelVersion","other-model");
            case "asOf" -> e.put("asOf","2026-09-18T00:00:00Z");
            case "hash" -> e.put("assumptionVersion","bad");
            case "context" -> e.remove("requestId");
            case "version" -> e.put("inputVersion",2);
            case "scope" -> b.put("businessId",99L);
            case "missingEvidence" -> e.put("evidence",List.of());
        }
        assertThatThrownBy(()->ApprovedBaselineInputAdapter.adapt(b,77,42,18,Money.ZERO)).isInstanceOf(IllegalArgumentException.class);
    }
    public static Map<String,Object> estimated() {
        var b=body();var e=object(b,"approvedBaseline");b.remove("approvedBaseline");
        e.remove("approvedByUserId");e.remove("confirmedAt");e.put("inputVersion",3);
        e.put("asOf",b.get("asOf"));e.put("modelVersion","revenue-v1");e.put("origin","SYSTEM_ESTIMATED");
        e.put("evidence",List.of(evidence("2026-09-16T00:00:00Z")));
        b.put("estimatedBaseline",e);return b;
    }
    private static Map<String,Object> evidence(String observedAt) {
        return Map.of("itemId","revenue","origin","SYSTEM_ESTIMATED","method","RECENT_OBSERVATIONS",
                "sourceRefs",List.of(Map.of("sourceRef","source_public","observedAt",observedAt)),"limitations",List.of("ESTIMATE"));
    }
}
