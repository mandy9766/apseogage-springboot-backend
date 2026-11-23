package com.ssafy.apseogage.financial.twin;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.ssafy.apseogage.financial.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.financial.common.web.*;
import com.ssafy.apseogage.financial.twin.application.*;
import com.ssafy.apseogage.financial.twin.presentation.*;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class SystemTwinSnapshotControllerTest {
    private static final String TOKEN = "synthetic-system-token-0123456789-ab";
    private static final String PATH = "/internal/system/twins/77/stores/42/versions/18";
    private final TwinSnapshotService service = mock(TwinSnapshotService.class);
    private MockMvc mvc(String token) {
        return MockMvcBuilders.standaloneSetup(new SystemTwinSnapshotController(service, token),
                new TwinSnapshotController(service, mock(TwinVersionWriter.class)))
                .setCustomArgumentResolvers(new InternalContextResolver())
                .setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC()))
                .addFilters(new RequestIdFilter()).build();
    }
    private MockHttpServletRequestBuilder request(String path, String token, String caller, String requestId) {
        var request = get(path);
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (caller != null) request.header("X-Internal-Caller", caller);
        if (requestId != null) request.header("X-Request-Id", requestId);
        return request;
    }
    private MockHttpServletRequestBuilder request(String path) {
        return request(path, TOKEN, "simulation-service", "req-system");
    }
    @Test void absentWrongTokenCallerAndRequestIdAreDenied() throws Exception {
        var mvc = mvc(TOKEN);
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        for (String token : new String[] {null, "wrong"})
            mvc.perform(request(PATH, token, "simulation-service", "req")).andExpect(status().isUnauthorized());
        for (String caller : new String[] {null, "gateway-api"})
            mvc.perform(request(PATH, TOKEN, caller, "req")).andExpect(status().isUnauthorized());
        for (String id : new String[] {null, "bad id", "a".repeat(65)})
            mvc.perform(request(PATH, TOKEN, "simulation-service", id)).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }
    @Test void missingAndShortConfiguredTokenAreDenied() throws Exception {
        for (String token : List.of("", "short"))
            mvc(token).perform(request(PATH, token, "simulation-service", "req")).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }
    @Test void nonPositiveScopeIsRejectedBeforeReading() throws Exception {
        var mvc = mvc(TOKEN);
        for (String path : List.of("/internal/system/twins/0/stores/42/versions/18",
                "/internal/system/twins/77/stores/-1/versions/18", "/internal/system/twins/77/stores/42/versions/0"))
            mvc.perform(request(path)).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }
    @Test void readsExactScopeWithoutUserAndHidesAbsentScope() throws Exception {
        var snapshot = new TwinSnapshotService.Snapshot(123,18,42L,Instant.EPOCH,Instant.EPOCH,
                "HIGH",365,1000,null,List.of(),List.of(),List.of(),0,0,new com.ssafy.apseogage.financial.twin.infrastructure.TwinSnapshotReader.MonthToDate(1000,0,0),null,null,null,null,null,null);
        when(service.find(77,42L,18)).thenReturn(Optional.of(snapshot));
        var mvc = mvc(TOKEN);
        mvc.perform(request(PATH)).andExpect(status().isOk()).andExpect(jsonPath("$.businessId").value(77))
                .andExpect(jsonPath("$.storeId").value(42)).andExpect(jsonPath("$.versionNo").value(18));
        mvc.perform(request("/internal/system/twins/78/stores/42/versions/18")).andExpect(status().isNotFound());
        mvc.perform(request("/internal/system/twins/77/stores/43/versions/18")).andExpect(status().isNotFound());
    }
    @Test void systemCredentialDoesNotAuthorizeUserRoute() throws Exception {
        mvc(TOKEN).perform(request("/internal/twins/77/versions/18").header("X-Business-Id",77).header("X-Store-Id",42))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }
}
