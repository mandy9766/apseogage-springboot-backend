package com.ssafy.apseogage.gateway.auth.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.ssafy.apseogage.gateway.auth.application.*;
import com.ssafy.apseogage.gateway.auth.infrastructure.GatewayJwtVerifier;
import com.ssafy.apseogage.gateway.business.presentation.BusinessGatewayController;
import com.ssafy.apseogage.gateway.common.api.PublicId;
import com.ssafy.apseogage.gateway.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.gateway.common.web.RequestIdFilter;
import io.jsonwebtoken.Jwts;
import java.security.KeyPair;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.http.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.ObjectMapper;

/** Real signed tokens and common filter: cached permission timestamps cannot authorize a revoked version. */
class LoggedOutTokenRejectionTest {
    private static final Instant NOW = Instant.parse("2026-09-18T00:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final KeyPair KEYS = Jwts.SIG.RS256.keyPair().build();
    private static final String USER = PublicId.generate(PublicId.Prefix.USER).value();
    private AuthServiceClient client;
    private MockMvc mvc;

    @BeforeEach void setup() {
        client = mock(AuthServiceClient.class);
        PermissionLookup permissions = mock(PermissionLookup.class);
        // Intentionally stale, predating every invalidation.
        when(permissions.of(eq(USER), any())).thenReturn(new UserPermissions(USER, 42L, null, List.of()));
        when(client.listBusinesses(eq(42L), any(), any())).thenReturn(
                AuthServiceClient.AuthResponse.of(HttpStatus.OK, MediaType.APPLICATION_JSON, "{}"));
        mvc = MockMvcBuilders.standaloneSetup(new BusinessGatewayController(client, new GatewayUserContext(permissions)))
                .setControllerAdvice(new GlobalExceptionHandler(CLOCK))
                .addFilters(new RequestIdFilter(), new GatewayAuthenticationFilter(
                        new GatewayJwtVerifier(KEYS.getPublic(), CLOCK), new ObjectMapper(), CLOCK, client)).build();
    }

    @Test void rejectsOldAndSameSecondRotatedTokensDespiteStalePermissions() throws Exception {
        when(client.sessionState(eq(USER), any())).thenReturn(new UserSessionState(USER, true, 1L));
        for (Instant issued : List.of(NOW.minusSeconds(600), NOW)) {
            mvc.perform(get("/api/v1/businesses").header("Authorization", "Bearer " + token(issued, 0L, true)))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("ACCESS_TOKEN_EXPIRED"));
        }
    }

    @Test void acceptsReloginVersionInExactlyTheSameSecond() throws Exception {
        when(client.sessionState(eq(USER), any())).thenReturn(new UserSessionState(USER, true, 1L));
        mvc.perform(get("/api/v1/businesses").header("Authorization", "Bearer " + token(NOW, 1L, true)))
                .andExpect(status().isOk());
    }

    @Test void acceptsInitialVersionAndLooksUpEveryRequest() throws Exception {
        when(client.sessionState(eq(USER), any())).thenReturn(
                new UserSessionState(USER, true, 0L), new UserSessionState(USER, true, 1L));
        String token = token(NOW, 0L, true);
        mvc.perform(get("/api/v1/businesses").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/businesses").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("ACCESS_TOKEN_EXPIRED"));
    }

    @Test void rejectsMissingIssuedAtAndLegacyVersion() throws Exception {
        mvc.perform(get("/api/v1/businesses").header("Authorization", "Bearer " + token(NOW, 0L, false)))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mvc.perform(get("/api/v1/businesses").header("Authorization", "Bearer " + token(NOW, null, true)))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("ACCESS_TOKEN_EXPIRED"));
    }

    @Test void malformedOrMissingStateFailsClosed() throws Exception {
        for (UserSessionState state : Arrays.asList(null, new UserSessionState("usr_other", true, 0L),
                new UserSessionState(USER, null, 0L), new UserSessionState(USER, true, null),
                new UserSessionState(USER, false, -1L))) {
            when(client.sessionState(eq(USER), any())).thenReturn(state);
            mvc.perform(get("/api/v1/businesses").header("Authorization", "Bearer " + token(NOW, 0L, true)))
                    .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
        }
    }

    @Test void inactiveAndUnknownUsersAreExpired() throws Exception {
        for (Long version : Arrays.asList(0L, null)) {
            when(client.sessionState(eq(USER), any())).thenReturn(new UserSessionState(USER, false, version));
            mvc.perform(get("/api/v1/businesses").header("Authorization", "Bearer " + token(NOW, 0L, true)))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("ACCESS_TOKEN_EXPIRED"));
        }
    }

    private static String token(Instant issued, Long version, boolean includeIssuedAt) {
        var builder = Jwts.builder().subject(USER).claim("iv", true).claim("sv", version)
                .expiration(Date.from(issued.plusSeconds(1800)));
        if (includeIssuedAt) builder.issuedAt(Date.from(issued));
        return builder.signWith(KEYS.getPrivate(), Jwts.SIG.RS256).compact();
    }
}
