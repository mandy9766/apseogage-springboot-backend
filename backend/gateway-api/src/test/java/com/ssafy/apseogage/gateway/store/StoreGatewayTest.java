package com.ssafy.apseogage.gateway.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.ssafy.apseogage.gateway.RedisTestSupport;
import com.ssafy.apseogage.gateway.auth.application.PermissionLookup;
import com.ssafy.apseogage.gateway.auth.application.UserPermissions;
import com.ssafy.apseogage.gateway.auth.web.GatewayAuthenticationFilter;
import com.ssafy.apseogage.gateway.common.web.RequestIdFilter;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Real Gateway controller/client, private HTTP test servers; not a deployed-service integration claim. */
@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("test")
@Import(RedisTestSupport.class)
class StoreGatewayTest {

    static final String BUSINESS = "biz_STORE_TEST";
    static final String STORE = "str_STORE_TEST";
    static final String PATH = "/api/v1/businesses/" + BUSINESS + "/stores";
    static final String REQUEST_ID = "c0865f5c-d6ca-4f51-8866-b9483b8db042";
    static final String KEY = "120277d9-8591-45f2-a008-18086f01ca19";
    static final String PRIVATE_STORE = """
        {"internalBusinessId":71,"internalStoreId":93,"businessId":"biz_STORE_TEST",
         "storeId":"str_STORE_TEST","name":"Cafe","address":null,"status":"ACTIVE",
         "isPrimary":true,"industry":"CAFE","minimumReserveAmount":3000000,
         "inheritedFields":["industry","minimumReserveAmount"],"openedAt":null,
         "createdAt":"2026-09-16T14:00:00+09:00"}
        """;
    static final AtomicInteger authCalls = new AtomicInteger();
    static final AtomicInteger financialCalls = new AtomicInteger();
    static volatile int authStatus;
    static volatile String authBody;
    static volatile int financialStatus;
    static volatile String financialBody;
    static volatile Map<String, List<String>> authHeaders;
    static volatile Map<String, List<String>> financialHeaders;
    static volatile String financialPath;
    static volatile String authQuery;
    static final HttpServer auth = server(true);
    static final HttpServer financial = server(false);

    @Autowired MockMvc mvc;
    @MockitoBean PermissionLookup permissions;

    @DynamicPropertySource
    static void urls(DynamicPropertyRegistry properties) {
        properties.add("apseogage.auth.base-url", () -> "http://127.0.0.1:" + auth.getAddress().getPort());
        properties.add("apseogage.financial.base-url", () -> "http://127.0.0.1:" + financial.getAddress().getPort());
    }

    @BeforeEach
    void setup() {
        authCalls.set(0); financialCalls.set(0);
        authStatus = 201; authBody = PRIVATE_STORE;
        financialStatus = 200;
        financialBody = "{\"dataSourceCount\":2,\"posLinked\":true,\"twinVersion\":7}";
        when(permissions.of(anyString(), anyString())).thenReturn(new UserPermissions("usr_OWNER", 42L,
            List.of(new UserPermissions.BusinessAccess(BUSINESS, "Cafe", "OWNER", null,
                List.of(), 3000000, 71L, Map.of()))));
    }

    @Test
    void createCombinesRealRepliesWithoutExposingInternalIds() throws Exception {
        mvc.perform(authenticated(post(PATH)).header("Idempotency-Key", KEY)
                .header("X-User-Id", "999").header("X-Business-Id", "999").header("X-Store-Id", "999")
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Cafe\"}"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.storeId").value(STORE))
            .andExpect(jsonPath("$.dataSourceCount").value(2)).andExpect(jsonPath("$.twinVersion").value(7))
            .andExpect(jsonPath("$.internalBusinessId").doesNotExist())
            .andExpect(jsonPath("$.internalStoreId").doesNotExist());
        assertThat(authHeaders.get("X-user-id")).containsExactly("42");
        assertThat(authHeaders.get("X-internal-caller")).containsExactly("gateway");
        assertThat(authHeaders.get("Idempotency-key")).containsExactly(KEY);
        assertThat(financialHeaders.get("X-user-id")).containsExactly("42");
        assertThat(financialHeaders.get("X-business-id")).containsExactly("71");
        assertThat(financialHeaders.get("X-store-id")).containsExactly("93");
        assertThat(financialPath).isEqualTo("/internal/stores/93/onboarding-summary");
    }

    @Test
    void listUsesActualSummaryAndKeepsPublicShape() throws Exception {
        listReply(PRIVATE_STORE);
        mvc.perform(authenticated(get(PATH).param("status", "CLOSED")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.stores[0].onboardingComplete").value(true))
            .andExpect(jsonPath("$.stores[0].posLinked").value(true))
            .andExpect(jsonPath("$.stores[0].internalStoreId").doesNotExist())
            .andExpect(jsonPath("$.internalBusinessId").doesNotExist())
            .andExpect(jsonPath("$.primaryStoreId").value(STORE)).andExpect(jsonPath("$.storeLimit").value(1));
        assertThat(authQuery).isEqualTo("status=CLOSED");
    }

    @Test
    void emptyStoresDoNotCallFinancial() throws Exception {
        authStatus = 200;
        authBody = "{\"internalBusinessId\":71,\"stores\":[],\"primaryStoreId\":null,\"storeLimit\":1}";
        mvc.perform(authenticated(get(PATH))).andExpect(status().isOk())
            .andExpect(jsonPath("$.stores").isEmpty()).andExpect(jsonPath("$.primaryStoreId").isEmpty());
        assertThat(financialCalls).hasValue(0);
    }

    @Test
    void financialFailureAfterCreationIsNotFakeSuccessAndReplayWorks() throws Exception {
        financialStatus = 503; financialBody = "{\"privateDebug\":\"db offline\"}";
        mvc.perform(authenticated(post(PATH)).header("Idempotency-Key", KEY)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Cafe\"}"))
            .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
            .andExpect(jsonPath("$.privateDebug").doesNotExist());
        authStatus = 200; financialStatus = 200;
        financialBody = "{\"dataSourceCount\":0,\"posLinked\":false,\"twinVersion\":null}";
        mvc.perform(authenticated(post(PATH)).header("Idempotency-Key", KEY)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Cafe\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.storeId").value(STORE))
            .andExpect(jsonPath("$.dataSourceCount").value(0));
    }

    @Test
    void malformedFinancialSummaryFailsClosed() throws Exception {
        listReply(PRIVATE_STORE); financialBody = "{}";
        mvc.perform(authenticated(get(PATH))).andExpect(status().isServiceUnavailable());
    }

    @Test
    void wrongBusinessFromAuthNeverReachesFinancial() throws Exception {
        listReply(PRIVATE_STORE.replace("\"internalBusinessId\":71", "\"internalBusinessId\":999"));
        mvc.perform(authenticated(get(PATH))).andExpect(status().isServiceUnavailable());
        assertThat(financialCalls).hasValue(0);
    }

    @Test
    void authConflictDoesNotCallFinancial() throws Exception {
        authStatus = 409;
        authBody = "{\"code\":\"STORE_LIMIT_EXCEEDED\",\"message\":\"Store limit\",\"details\":[]}";
        mvc.perform(authenticated(post(PATH)).header("Idempotency-Key", KEY)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Cafe\"}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STORE_LIMIT_EXCEEDED"));
        assertThat(financialCalls).hasValue(0);
    }

    @Test
    void otherBusinessIs404WithoutUpstreamCalls() throws Exception {
        mvc.perform(authenticated(get("/api/v1/businesses/biz_OTHER/stores")))
            .andExpect(status().isNotFound());
        assertThat(authCalls).hasValue(0); assertThat(financialCalls).hasValue(0);
    }

    @Test
    void missingUserAndBadIdempotencyAreRejected() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(authenticated(post(PATH)).header("Idempotency-Key", "wrong")
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isBadRequest());
        assertThat(authCalls).hasValue(0);
    }

    private static MockHttpServletRequestBuilder authenticated(MockHttpServletRequestBuilder request) {
        return request.requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE, "usr_OWNER")
            .requestAttr(RequestIdFilter.ATTRIBUTE, REQUEST_ID);
    }

    private static void listReply(String store) {
        authStatus = 200;
        authBody = "{\"internalBusinessId\":71,\"stores\":[" + store
            + "],\"primaryStoreId\":\"" + STORE + "\",\"storeLimit\":1}";
    }

    private static HttpServer server(boolean isAuth) {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", exchange -> {
                if (isAuth) {
                    authCalls.incrementAndGet(); authHeaders = Map.copyOf(exchange.getRequestHeaders());
                    authQuery = exchange.getRequestURI().getRawQuery();
                } else {
                    financialCalls.incrementAndGet(); financialHeaders = Map.copyOf(exchange.getRequestHeaders());
                    financialPath = exchange.getRequestURI().getPath();
                }
                exchange.getRequestBody().readAllBytes();
                byte[] body = (isAuth ? authBody : financialBody).getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(isAuth ? authStatus : financialStatus, body.length);
                try (var output = exchange.getResponseBody()) { output.write(body); }
            });
            server.start(); return server;
        } catch (Exception error) { throw new ExceptionInInitializerError(error); }
    }
}
