package com.ssafy.apseogage.financial.transaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.transaction.application.GeneralClassificationGateway;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.*;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class GeneralClassificationHttpTest {
    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    @Autowired ObjectMapper json;
    @MockitoBean GeneralClassificationGateway ai;
    final HttpClient http = HttpClient.newHttpClient();
    @BeforeEach void setup() {
        jdbc.sql("DELETE FROM financial.cash_flow_event WHERE business_id = 93200").update();
        insert("cfe_93200pos", "POS_SALE", "POS", "IN", "POS 매출", false);
        insert("cfe_93200bank", "BANK_TRANSACTION", "BANK", "OUT", "월세 식자재", false);
        insert("cfe_93200unknown", "BANK_TRANSACTION", "BANK", "IN", "인증 1234", false);
        insert("cfe_93200confirmed", "BANK_TRANSACTION", "BANK", "OUT", "월세", true);
    }
    void insert(String id, String type, String source, String direction, String description, boolean confirmed) {
        jdbc.sql("""
            INSERT INTO financial.cash_flow_event(business_id,store_id,public_id,event_type,source_type,direction,
                amount,flow_status,occurred_at,category,classification_source,user_confirmed,description,
                review_status,is_excluded,is_one_time,affects_cash_balance,created_at,updated_at)
            VALUES(93200,93201,:id,:type,:source,:direction,100,'OBSERVED',now(),:category,:classification,
                :confirmed,:description,'NEEDS_REVIEW',false,false,:cash,now(),now())
            """).param("id",id).param("type",type).param("source",source).param("direction",direction)
            .param("category", confirmed ? "PAYROLL" : "UNKNOWN").param("classification", confirmed ? "USER_INPUT" : "UNCLASSIFIED")
            .param("confirmed",confirmed).param("description",description).param("cash",!source.equals("POS")).update();
    }
    HttpResponse<String> request(String id, long business, long store) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/internal/stores/93201/transactions/"+id+"/classification-suggestion"))
            .header("X-User-Id","1").header("X-Business-Id",Long.toString(business)).header("X-Store-Id",Long.toString(store))
            .header("X-Internal-Caller","gateway-api").POST(HttpRequest.BodyPublishers.noBody()).build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }
    @Test void existingPosCanReceiveSuggestionWithoutBulkRewriting() throws Exception {
        var response = request("cfe_93200pos",93200,93201);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(json.readTree(response.body()).path("category").asText()).isEqualTo("SALES");
        assertThat(jdbc.sql("SELECT category FROM financial.cash_flow_event WHERE public_id='cfe_93200pos'").query(String.class).single()).isEqualTo("UNKNOWN");
        assertThat(jdbc.sql("SELECT affects_cash_balance FROM financial.cash_flow_event WHERE public_id='cfe_93200pos'").query(Boolean.class).single()).isFalse();
        verifyNoInteractions(ai);
    }
    @Test void bankUsesSafeProposalAndRetainsUserConfirmationBoundary() throws Exception {
        when(ai.suggest(eq("OUT"),anyList())).thenReturn(new GeneralClassificationGateway.Suggestion("MATERIAL_COST",new BigDecimal("0.91"),"식자재 근거"));
        var response=request("cfe_93200bank",93200,93201);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(json.readTree(response.body()).path("source").asText()).isEqualTo("AI_INTERPRETED");
        assertThat(jdbc.sql("SELECT user_confirmed FROM financial.cash_flow_event WHERE public_id='cfe_93200bank'").query(Boolean.class).single()).isFalse();
        verify(ai).suggest("OUT",java.util.List.of("월세 식자재"));
    }
    @Test void unknownAndUserDecisionArePreserved() throws Exception {
        when(ai.suggest(eq("IN"), anyList())).thenReturn(new GeneralClassificationGateway.Suggestion("UNKNOWN", BigDecimal.ZERO, "근거 부족"));
        assertThat(json.readTree(request("cfe_93200unknown",93200,93201).body()).path("category").asText()).isEqualTo("UNKNOWN");
        verify(ai).suggest("IN", java.util.List.of("인증 1234"));
        assertThat(json.readTree(request("cfe_93200confirmed",93200,93201).body()).path("category").asText()).isEqualTo("PAYROLL");
        verifyNoMoreInteractions(ai);
    }
    @Test void foreignBusinessAndHeaderStoreAreNotFound() throws Exception {
        assertThat(request("cfe_93200pos",93299,93201).statusCode()).isEqualTo(404);
        assertThat(request("cfe_93200pos",93200,93299).statusCode()).isEqualTo(404);
        verifyNoInteractions(ai);
    }
}
