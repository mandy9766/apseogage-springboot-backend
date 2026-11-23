package com.ssafy.apseogage.financial.transaction;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.twin.application.TwinVersionWriter;
import com.ssafy.apseogage.financial.twin.domain.TwinScope;
import java.net.URI;
import java.net.http.*;
import java.time.Clock;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Domain fixture acceptance, deliberately distinct from Seed 1.1.0 or public worker E2E. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class TransactionTwinPropagationTest {
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired TwinVersionWriter writer;
    @Autowired Clock clock;
    final HttpClient http = HttpClient.newHttpClient();

    @Test void oneTimeInvalidatesLinkedCandidatesPreservesHistoryAndRequiresExplicitReconfirmation() throws Exception {
        long scope = 2471901;
        String event = "cfe_onetime247";
        jdbc.update("""
            INSERT INTO financial.cash_flow_event(business_id,store_id,event_type,direction,amount,flow_status,
              occurred_at,category,source_type,affects_cash_balance,is_excluded,is_one_time,
              created_at,updated_at,classification_source,user_confirmed,review_status,public_id,
              counterparty_name_normalized)
            VALUES(?,?,'BANK_TRANSACTION','OUT',7300,'OBSERVED',now(),'UNKNOWN','BANK',true,false,false,
              now(),now(),'UNCLASSIFIED',false,'NEEDS_REVIEW',?,'supplier247')
            """, scope, scope, event);
        for(String candidate : java.util.List.of("rp_linked247", "rp_excluded247", "rp_unrelated247",
                "rp_shared247", "rp_foreignstore247", "rp_foreignbusiness247")) {
            jdbc.update("""
                INSERT INTO financial.recurring_pattern(business_id,store_id,public_id,direction,frequency,
                  interval_value,merchant_name_normalized,average_amount,expected_day,occurrence_count,confidence,
                  pattern_status,suggested_category,confirmed_category,category_source,needs_review,created_at,updated_at)
                VALUES(?, ?, ?, 'OUT','MONTHLY',1,?,7300,1,3,0.9,?,'RENT','SUPPLY','MERCHANT_RULE',false,now(),now())
                """, candidate.equals("rp_foreignbusiness247") ? scope+1 : scope,
                candidate.equals("rp_shared247") || candidate.equals("rp_foreignbusiness247") ? null
                    : candidate.equals("rp_foreignstore247") ? scope+1 : scope, candidate, candidate,
                candidate.equals("rp_excluded247") ? "EXCLUDED" : "CONFIRMED");
            if(!candidate.equals("rp_unrelated247")) jdbc.update("""
                INSERT INTO financial.recurring_pattern_event(recurring_pattern_id,cash_flow_event_id,created_at)
                SELECT p.recurring_pattern_id,c.cash_flow_event_id,now()
                FROM financial.recurring_pattern p,financial.cash_flow_event c WHERE p.public_id=? AND c.public_id=?
                """, candidate,event);
        }
        var twinScope = new TwinScope(scope,scope);
        var first = writer.create(twinScope,"INITIAL_SYNC");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.financial_twin_pattern WHERE twin_version_id=?",Integer.class,first.twinVersionId())).isEqualTo(3);
        patch(scope,event,"{\"oneTime\":true,\"applyScope\":\"THIS_ONLY\"}");
        assertThat(jdbc.queryForObject("SELECT review_reason FROM financial.recurring_pattern WHERE public_id='rp_linked247'",String.class)).isEqualTo("EVIDENCE_CHANGED");
        assertThat(jdbc.queryForObject("SELECT review_reason FROM financial.recurring_pattern WHERE public_id='rp_shared247'",String.class)).isEqualTo("EVIDENCE_CHANGED");
        assertThat(jdbc.queryForObject("SELECT pattern_status FROM financial.recurring_pattern WHERE public_id='rp_foreignstore247'",String.class)).isEqualTo("CONFIRMED");
        assertThat(jdbc.queryForObject("SELECT pattern_status FROM financial.recurring_pattern WHERE public_id='rp_foreignbusiness247'",String.class)).isEqualTo("CONFIRMED");
        assertThat(jdbc.queryForObject("SELECT pattern_status FROM financial.recurring_pattern WHERE public_id='rp_excluded247'",String.class)).isEqualTo("EXCLUDED");
        assertThat(jdbc.queryForObject("SELECT pattern_status FROM financial.recurring_pattern WHERE public_id='rp_unrelated247'",String.class)).isEqualTo("CONFIRMED");
        var second = writer.refresh(twinScope).orElseThrow();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.financial_twin_pattern WHERE twin_version_id=?",Integer.class,second.twinVersionId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.financial_twin_pattern WHERE twin_version_id=?",Integer.class,first.twinVersionId())).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.financial_twin_cash_flow WHERE twin_version_id=?",Integer.class,second.twinVersionId())).isEqualTo(1);
        var rejected = http.send(request(scope,"/internal/stores/"+scope+"/recurring-candidates/rp_linked247")
            .header("Content-Type","application/json").method("PATCH",HttpRequest.BodyPublishers.ofString("{\"status\":\"CONFIRMED\"}")).build(),HttpResponse.BodyHandlers.ofString());
        assertThat(rejected.statusCode()).as(rejected.body()).isEqualTo(400);
        // Even a stale cross-store evidence link cannot authorize re-confirmation.
        jdbc.update("""
            INSERT INTO financial.cash_flow_event(business_id,store_id,event_type,direction,amount,flow_status,
              occurred_at,source_type,affects_cash_balance,is_excluded,is_one_time,created_at,updated_at,
              classification_source,user_confirmed,review_status,public_id)
            VALUES(?,?,'BANK_TRANSACTION','OUT',9000,'OBSERVED',now(),'BANK',true,false,false,
              now(),now(),'UNCLASSIFIED',false,'NEEDS_REVIEW','cfe_foreignevidence247')
            """,scope,scope+1);
        jdbc.update("""
            INSERT INTO financial.recurring_pattern_event(recurring_pattern_id,cash_flow_event_id,created_at)
            SELECT p.recurring_pattern_id,c.cash_flow_event_id,now()
            FROM financial.recurring_pattern p,financial.cash_flow_event c
            WHERE p.public_id='rp_shared247' AND c.public_id='cfe_foreignevidence247'
            """);
        assertThat(confirmCandidate(scope,"rp_shared247").statusCode()).isEqualTo(400);
        patch(scope,event,"{\"oneTime\":false,\"applyScope\":\"THIS_ONLY\"}");
        assertThat(jdbc.queryForObject("SELECT pattern_status FROM financial.recurring_pattern WHERE public_id='rp_linked247'",String.class)).isEqualTo("DETECTED");
        var confirmed = http.send(request(scope,"/internal/stores/"+scope+"/recurring-candidates/rp_linked247")
            .header("Content-Type","application/json").method("PATCH",HttpRequest.BodyPublishers.ofString("{\"status\":\"CONFIRMED\"}")).build(),HttpResponse.BodyHandlers.ofString());
        assertThat(confirmed.statusCode()).as(confirmed.body()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT confirmed_category FROM financial.recurring_pattern WHERE public_id='rp_linked247'",String.class)).isEqualTo("SUPPLY");
        assertThat(confirmCandidate(scope,"rp_shared247").statusCode()).isEqualTo(200);
        // Shared cash evidence is also eligible from the authorized current-store request.
        patch(scope,event,"{\"oneTime\":true,\"applyScope\":\"THIS_ONLY\"}");
        jdbc.update("UPDATE financial.cash_flow_event SET store_id=NULL WHERE public_id='cfe_foreignevidence247'");
        assertThat(confirmCandidate(scope,"rp_shared247").statusCode()).isEqualTo(200);
    }

    private HttpResponse<String> confirmCandidate(long scope, String candidate) throws Exception {
        return http.send(request(scope,"/internal/stores/"+scope+"/recurring-candidates/"+candidate)
            .header("Content-Type","application/json")
            .method("PATCH",HttpRequest.BodyPublishers.ofString("{\"status\":\"CONFIRMED\"}")).build(),HttpResponse.BodyHandlers.ofString());
    }

    @Test void correctionExclusionAndRestorationReachNewAnalysisButPreserveHistory() throws Exception {
        long scope = 4501701;
        String id = "cfe_" + UUID.randomUUID();
        var observed = clock.instant().minusSeconds(60).atOffset(java.time.ZoneOffset.UTC);
        long event = jdbc.queryForObject("""
                INSERT INTO financial.cash_flow_event(business_id,store_id,event_type,direction,amount,flow_status,
                  occurred_at,category,source_type,affects_cash_balance,is_excluded,is_one_time,
                  created_at,updated_at,classification_source,user_confirmed,review_status,public_id)
                VALUES(?,?,'BANK_TRANSACTION','OUT',7300,'OBSERVED',?,'UNKNOWN','BANK',true,false,false,
                  ?,?,'UNCLASSIFIED',false,'NEEDS_REVIEW',?) RETURNING cash_flow_event_id
                """, Long.class, scope, scope, observed, observed, observed, id);
        var twinScope = new TwinScope(scope, scope);
        var first = writer.create(twinScope, "INITIAL_SYNC");
        JsonNode history = get(scope, "/internal/twin-views/versions/1");
        assertThat(history.path("diagnostic").path("transactionCount").asInt()).isEqualTo(1);

        patch(scope, id, "{\"applyScope\":\"THIS_ONLY\",\"category\":\"MATERIAL_COST\"}");
        assertThat(get(scope, "/internal/twin-views/current").path("twinVersion").asLong()).isEqualTo(1);
        var corrected = writer.refresh(twinScope).orElseThrow();
        assertThat(corrected.versionNo()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT category FROM financial.financial_twin_cash_flow WHERE twin_version_id=? AND source_cash_flow_event_id=?",
                String.class, corrected.twinVersionId(), event)).isEqualTo("MATERIAL_COST");
        var second = get(scope, "/internal/twin-views/versions/2");
        assertThat(second.path("diagnostic").path("unclassifiedCount").asInt()).isZero();
        var basis = get(scope, "/internal/twin-views/baseline?twinVersion=2&include=monthly");
        assertThat(basis.path("currentMonthBasis").path("actualCashOut").asLong()).isEqualTo(7300);

        patch(scope, id, "{\"applyScope\":\"THIS_ONLY\",\"excluded\":true,\"excludeReason\":\"PERSONAL\"}");
        var excluded = writer.refresh(twinScope).orElseThrow();
        assertThat(excluded.versionNo()).isEqualTo(3);
        assertThat(excluded.cashFlowCount()).isZero();
        var third = get(scope, "/internal/twin-views/current");
        assertThat(third.path("diagnostic").path("transactionCount").asInt()).isZero();
        // With no remaining evidence, the existing partial analysis must keep unknown values null.
        assertThat(get(scope, "/internal/twin-views/baseline?include=monthly")
                .path("currentMonthBasis").path("actualCashOut").isNull()).isTrue();
        assertThat(get(scope, "/internal/twin-views/versions/1")).isEqualTo(history);
        assertThat(get(scope, "/internal/twin-views/versions/2")).isEqualTo(second);
        assertThat(get(scope, "/internal/twin-views/baseline?twinVersion=2&include=monthly")).isEqualTo(basis);
        assertThat(jdbc.queryForObject("SELECT category FROM financial.financial_twin_cash_flow WHERE twin_version_id=? AND source_cash_flow_event_id=?",
                String.class, first.twinVersionId(), event)).isEqualTo("UNKNOWN");

        patch(scope, id, "{\"applyScope\":\"THIS_ONLY\",\"excluded\":false}");
        assertThat(writer.refresh(twinScope).orElseThrow().versionNo()).isEqualTo(4);
        assertThat(get(scope, "/internal/twin-views/baseline?include=monthly")
                .path("currentMonthBasis").path("actualCashOut").asLong()).isEqualTo(7300);
        assertThat(writer.refresh(twinScope)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.cash_flow_event WHERE cash_flow_event_id=?",
                Integer.class, event)).isEqualTo(1);
    }

    private void patch(long scope, String id, String body) throws Exception {
        var response = http.send(request(scope, "/internal/stores/" + scope + "/transactions/" + id)
                .header("Content-Type", "application/json")
                .method("PATCH", HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(json.readTree(response.body()).path("twinRebuildRequired").asBoolean()).isTrue();
    }

    private JsonNode get(long scope, String path) throws Exception {
        var response = http.send(request(scope, path).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return json.readTree(response.body());
    }

    private HttpRequest.Builder request(long scope, String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("X-Business-Id", Long.toString(scope)).header("X-Store-Id", Long.toString(scope))
                .header("X-User-Id", "1").header("X-Internal-Caller", "gateway-api");
    }
}
