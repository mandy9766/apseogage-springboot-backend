package com.ssafy.apseogage.gateway.twin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.ssafy.apseogage.gateway.auth.application.*;
import com.ssafy.apseogage.gateway.auth.web.*;
import com.ssafy.apseogage.gateway.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.gateway.common.web.RequestIdFilter;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

class TwinMonthDetailGatewayTest {
    private HttpServer server;private MockMvc mvc;private int calls;private String path;private String response;
    private final String base="/api/v1/businesses/biz_own/stores/str_own/twins/18/months/2026-09";
    @BeforeEach void setup() throws Exception {
        response="""
            {"twinVersion":18,"month":"2026-09","asOf":"2026-09-16T00:00:00Z","dataStatus":"INCOMPLETE",
             "summary":{"cashIn":3000,"cashOut":1000,"netCashFlow":2000,"transactionCount":2},
             "page":1,"size":20,"totalElements":2,"totalPages":1,
             "items":[{"id":"cfe_01JAV8Q3M7XKPZ9WY2RTBCDEFG","date":"2026-09-15","direction":"IN","amount":3000,"category":"OTHER","displayName":"김○○","privatePk":999},
                      {"id":null,"date":"2026-09-14","direction":"OUT","amount":1000,"category":"RENT","displayName":null}]}
            """;
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/internal",e->{calls++;path=e.getRequestURI().toString();byte[] bytes=response.getBytes(StandardCharsets.UTF_8);
            e.getResponseHeaders().add("Content-Type","application/json");e.sendResponseHeaders(200,bytes.length);
            e.getResponseBody().write(bytes);e.close();});server.start();
        PermissionLookup lookup=org.mockito.Mockito.mock(PermissionLookup.class);
        org.mockito.Mockito.when(lookup.of(org.mockito.ArgumentMatchers.eq("usr_own"),org.mockito.ArgumentMatchers.any()))
            .thenReturn(new UserPermissions("usr_own",7L,List.of(new UserPermissions.BusinessAccess(
                "biz_own","name","OWNER","str_own",List.of("str_own"),0,31L,Map.of("str_own",41L)))));
        var context=new GatewayUserContext(lookup);var mapper=JsonMapper.builder().build();String url="http://127.0.0.1:"+server.getAddress().getPort();
        mvc=MockMvcBuilders.standaloneSetup(new TwinGatewayController(context,new RestTwinClient(url,mapper),new RestBaselineCalculationClient(url,mapper)))
            .setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC())).addFilters(new RequestIdFilter()).build();
    }
    @AfterEach void stop(){server.stop(0);}

    @Test void authorizedDetailForwardsValidatedPagingAndDropsPrivateFields() throws Exception {
        String json=mvc.perform(get(base+"?direction=ALL&page=1&size=20")
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.summary.netCashFlow").value(2000))
            .andExpect(jsonPath("$.items[0].id").value("cfe_01JAV8Q3M7XKPZ9WY2RTBCDEFG"))
            .andExpect(jsonPath("$.items[1].id").value(org.hamcrest.Matchers.nullValue()))
            .andReturn().getResponse().getContentAsString();
        assertThat(path).isEqualTo("/internal/twin-views/versions/18/months/2026-09?direction=ALL&page=1&size=20");
        assertThat(json).doesNotContain("privatePk","businessId");
    }

    @Test void malformedInputAndPrivateMoneyOrIdentityFailClosed() throws Exception {
        for(String bad:List.of(base+"?direction=BOTH",base+"?page=0",base+"?size=101",
            base.replace("2026-09","2026-13"),base.replace("/18/","/0/"))) {
            mvc.perform(get(bad).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
                .andExpect(status().isBadRequest());
        }
        assertThat(calls).isZero();
        for(String bad:List.of(response.replace("cfe_01JAV8Q3M7XKPZ9WY2RTBCDEFG","987"),
            response.replace("\"amount\":3000","\"amount\":3000.5"),
            response.replace("\"cashIn\":3000","\"cashIn\":9007199254740992"),
            response.replace("\"totalElements\":2","\"totalElements\":1"))) {
            response=bad;
            mvc.perform(get(base).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
                .andExpect(status().isServiceUnavailable());
        }
    }

    @Test void originalFrozenCounterpartyNamesReachMonthlyCashflowConsumers() throws Exception {
        response=response.replace("김○○","김철수").replace("\"size\":20","\"size\":100");
        mvc.perform(get(base+"?direction=ALL&page=1&size=100")
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items[0].displayName").value("김철수"))
            .andExpect(jsonPath("$.items[1].displayName").value(org.hamcrest.Matchers.nullValue()))
            .andExpect(jsonPath("$.summary.netCashFlow").value(2000))
            .andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test void malformedCounterpartyNamesStillFailClosed() throws Exception {
        String valid=response;
        for(String bad:List.of("123", "\""+"가".repeat(256)+"\"")) {
            response=valid.replace("\"김○○\"",bad);
            mvc.perform(get(base).requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
                .andExpect(status().isServiceUnavailable());
        }
    }
}
