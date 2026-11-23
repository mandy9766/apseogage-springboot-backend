package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.twin.application.TwinVersionWriter;
import com.ssafy.apseogage.financial.twin.domain.TwinScope;
import java.net.*;
import java.net.http.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import({PostgresTestSupport.class,RedisTestSupport.class})
class TwinAssumptionHttpTest {
    @LocalServerPort int port;
    @Autowired TwinVersionWriter writer;
    @Autowired Clock clock;
    @Autowired ObjectMapper json;
    @Test void actualHttpSaveReplayConflictAndMissingConfirmation() throws Exception {
        long scope=900000+Math.floorMod(UUID.randomUUID().getMostSignificantBits(),100000000);
        writer.create(new TwinScope(scope,scope),"INITIAL_SYNC");
        String key=UUID.randomUUID().toString(),body=body(key);
        var first=send(scope,body);assertThat(first.statusCode()).as(first.body()).isEqualTo(200);
        assertThat(json.readTree(first.body()).path("twinVersion").asLong()).isEqualTo(2);
        var replay=send(scope,body.replace("\"minimumReserveAmount\":100","\"minimumReserveAmount\":999"));
        assertThat(replay.statusCode()).as(replay.body()).isEqualTo(200);assertThat(json.readTree(replay.body())).isEqualTo(json.readTree(first.body()));
        assertThat(send(scope,body.replace(key,UUID.randomUUID().toString())).statusCode()).isEqualTo(409);
        assertThat(send(scope,body.replace("\"taxReserveAmount\":123","\"taxReserveAmount\":124")).statusCode()).isEqualTo(409);
        assertThat(send(scope,body.replace("\"userConfirmed\":true","\"userConfirmed\":false")).statusCode()).isEqualTo(422);
        assertThat(send(scope,body.replace("\"minimumReserveAmount\":100","\"minimumReserveAmount\":100.5")).statusCode()).isEqualTo(400);
        assertThat(send(scope,body.replace("\"taxReserveAmount\":123","\"taxReserveAmount\":\"123\"")).statusCode()).isEqualTo(400);
        assertThat(send(scope,body.replace("\"schemaVersion\":1","\"schemaVersion\":1.5")).statusCode()).isEqualTo(400);
    }
    String body(String key) {
        var m=YearMonth.from(clock.instant().atZone(ZoneId.of("Asia/Seoul")));
        return """
                {"expectedVersion":1,"idempotencyKey":"%s","minimumReserveAmount":100,"userConfirmed":true,
                 "baselineAssumptions":{"schemaVersion":1,"effectiveFrom":"%s","effectiveTo":"%s",
                  "revenue":{"sourceScope":"POS_ONLY","acceptedPartialHistory":true,"monthlyGrowthRate":null,"seasonality":{},"confirmedClosedDates":[],"currentDay":null},
                  "costs":[],"receipts":[],"otherPayments":[],"taxReserveAmount":123,
                  "confirmations":{"operatingCosts":"NONE","receipts":"NONE","debtPayments":"NONE","taxPayments":"NONE","otherPayments":"NONE","cashScope":"CONFIRMED","reconciliation":"CONFIRMED"}}}
                """.formatted(key,m.atDay(1),m.plusMonths(11).atEndOfMonth());
    }
    HttpResponse<String> send(long scope,String body) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/internal/twin-views/current/assumptions"))
                .header("X-User-Id","7").header("X-Business-Id",Long.toString(scope)).header("X-Store-Id",Long.toString(scope))
                .header("X-Internal-Caller","gateway").header("X-Request-Id","approval-http").header("Content-Type","application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
    }
}
