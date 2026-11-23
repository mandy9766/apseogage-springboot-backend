package com.ssafy.apseogage.auth.auth.application;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.doThrow;
import static org.awaitility.Awaitility.await;
import com.ssafy.apseogage.auth.PostgresTestSupport;
import com.ssafy.apseogage.auth.RedisTestSupport;
import com.ssafy.apseogage.auth.auth.infrastructure.AppUserRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.JwtProvider;
import com.ssafy.apseogage.auth.business.application.PermissionService;
import com.ssafy.apseogage.gateway.auth.infrastructure.GatewayJwtVerifier;
import com.ssafy.apseogage.gateway.auth.infrastructure.RestAuthServiceClient;
import com.ssafy.apseogage.gateway.auth.web.GatewayAuthenticationFilter;
import com.ssafy.apseogage.gateway.common.web.RequestIdFilter;
import io.jsonwebtoken.Jwts;
import java.security.KeyPair;
import java.time.*;
import java.util.UUID;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.*;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.*;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/** Real Auth HTTP + PostgreSQL/Redis + Gateway transport/verifier/filter, sharing a fixed clock. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class, SessionVersionIntegrationTest.FixedTokens.class})
class SessionVersionIntegrationTest {
    static final Instant NOW = Instant.parse("2026-09-19T00:00:00.400Z");
    static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    static final KeyPair KEYS = Jwts.SIG.RS256.keyPair().build();
    @LocalServerPort int port;
    @Autowired LocalAuthService auth;
    @Autowired SessionService sessions;
    @Autowired SocialAccountResolver social;
    @Autowired SessionStateService states;
    @Autowired PermissionService permissions;
    @Autowired AppUserRepository users;
    @Autowired PlatformTransactionManager transactions;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @MockitoSpyBean StringRedisTemplate redis;

    @Test void sameSecondReplayRevokesBothTokensEvenWhenRedisDeleteFailsAndReloginWorks() throws Exception {
        String email = "version-" + UUID.randomUUID() + "@example.com";
        AuthenticatedSession first = auth.signup(email, "Example!2026", "owner", true);
        String user = first.userId().value();
        String key = "edge:perm:" + user;
        permissions.permissionsOf(user);
        String stale = redis.opsForValue().get(key);
        assertThat(stale).isNotNull().contains("\"sessionsInvalidatedAt\":null");
        assertThat(states.current(user).sessionVersion()).isZero();
        assertThat(version(first)).isZero();
        assertGateway(first, 200);
        AuthenticatedSession rotated = sessions.rotate(first.refreshToken());
        assertThat(version(rotated)).isZero();
        assertGateway(rotated, 200);
        doThrow(new RedisConnectionFailureException("simulated DEL outage")).when(redis).delete(key);

        assertThatThrownBy(() -> sessions.rotate(first.refreshToken())).isInstanceOf(RefreshTokenReusedException.class);
        assertThat(states.current(user).sessionVersion()).isEqualTo(1L);
        assertThat(redis.opsForValue().get(key)).isEqualTo(stale);
        assertGateway(first, 401);
        assertGateway(rotated, 401);
        assertThat(jdbc.queryForObject("select count(*) from core.refresh_token t join core.app_user u on u.user_id=t.user_id where u.public_id=? and t.used_at is null and t.revoked_at is null", Long.class, user)).isZero();
        AuthenticatedSession relogin = auth.login(email, "Example!2026");
        assertThat(version(relogin)).isEqualTo(1L);
        assertGateway(relogin, 200);
        sessions.closeAll(users.findByPublicId(user).orElseThrow());
        assertThat(states.current(user).sessionVersion()).isEqualTo(2L);
        assertGateway(relogin, 401);
        assertThat(version(auth.login(email, "Example!2026"))).isEqualTo(2L);
    }

    @Test void repeatedLogoutThroughAuthHttpPreservesNewLoginAccessAndRefresh() throws Exception {
        String email = "logout-replay-" + UUID.randomUUID() + "@example.com";
        AuthenticatedSession first = auth.signup(email, "Example!2026", "owner", true);
        var client = new RestAuthServiceClient("http://localhost:" + port);
        String body = "{\"refreshToken\":\"" + first.refreshToken() + "\"}";
        assertThat(client.logout("logout-first", body).status().value()).isEqualTo(204);
        assertGateway(first, 401);
        AuthenticatedSession next = auth.login(email, "Example!2026");
        assertThat(version(next)).isEqualTo(1L);
        assertGateway(next, 200);

        assertThat(client.logout("logout-replay", body).status().value()).isEqualTo(204);

        assertThat(states.current(next.userId().value()).sessionVersion()).isEqualTo(1L);
        assertGateway(next, 200);
        AuthenticatedSession rotated = sessions.rotate(next.refreshToken());
        assertGateway(rotated, 200);
    }

    @Test void existingSocialLoginIssuesTheCurrentVersion() throws Exception {
        String providerId = "social-" + UUID.randomUUID();
        var first = social.createAndOpen(com.ssafy.apseogage.auth.auth.domain.AuthProvider.KAKAO,
                new SocialProfile(providerId, null, "owner"));
        assertThat(version(first)).isZero();
        sessions.closeAll(users.findByPublicId(first.userId().value()).orElseThrow());
        var next = social.openExisting(com.ssafy.apseogage.auth.auth.domain.AuthProvider.KAKAO, providerId).orElseThrow();
        assertThat(version(next)).isEqualTo(1L);
        assertGateway(first, 401);
        assertGateway(next, 200);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"false,1", "true,2"})
    void managedUserLoadedBeforeRevocationIsRefreshedAfterWaitingForLock(boolean invalidateAgain, long expectedVersion) throws Exception {
        AuthenticatedSession initial = auth.signup("locked-" + UUID.randomUUID() + "@example.com", "Example!2026", "owner", true);
        String userId = initial.userId().value();
        CountDownLatch loaded = new CountDownLatch(1), startIssuance = new CountDownLatch(1);
        try (var blocker = dataSource.getConnection(); var executor = Executors.newSingleThreadExecutor()) {
            blocker.setAutoCommit(false);
            try (var statement = blocker.prepareStatement("update core.app_user set session_version=session_version+1 where public_id=?")) {
                statement.setString(1, userId);
                statement.executeUpdate();
            }
            var issuance = executor.submit(() -> new TransactionTemplate(transactions).execute(status -> {
                var staleUser = users.findByPublicId(userId).orElseThrow();
                assertThat(staleUser.sessionVersion()).isZero();
                loaded.countDown();
                awaitLatch(startIssuance);
                if (invalidateAgain) sessions.closeAll(staleUser);
                return sessions.open(staleUser);
            }));
            try {
                assertThat(loaded.await(10, TimeUnit.SECONDS)).isTrue();
                startIssuance.countDown();
                await().atMost(10, TimeUnit.SECONDS).until(this::waitingForUserLock);
            } finally {
                startIssuance.countDown();
                blocker.commit();
            }
            AuthenticatedSession issued = issuance.get(10, TimeUnit.SECONDS);
            assertThat(version(issued)).isEqualTo(expectedVersion);
            assertThat(states.current(userId).sessionVersion()).isEqualTo(expectedVersion);
            assertGateway(initial, 401);
            assertGateway(issued, 200);
        }
    }

    @Test void revocationWaitingForIssuanceCommitsTheNextVersion() throws Exception {
        AuthenticatedSession initial = auth.signup("order-" + UUID.randomUUID() + "@example.com", "Example!2026", "owner", true);
        String userId = initial.userId().value();
        CountDownLatch issued = new CountDownLatch(1), commit = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var opening = executor.submit(() -> new TransactionTemplate(transactions).execute(status -> {
                var session = sessions.open(users.findByPublicId(userId).orElseThrow());
                issued.countDown();
                awaitLatch(commit);
                return session;
            }));
            assertThat(issued.await(10, TimeUnit.SECONDS)).isTrue();
            var revocation = executor.submit(() -> sessions.closeAll(users.findByPublicId(userId).orElseThrow()));
            try {
                await().atMost(10, TimeUnit.SECONDS).until(this::waitingForUserLock);
            } finally { commit.countDown(); }
            var opened = opening.get(10, TimeUnit.SECONDS);
            revocation.get(10, TimeUnit.SECONDS);
            assertThat(version(opened)).isZero();
            assertThat(states.current(userId).sessionVersion()).isEqualTo(1L);
            assertGateway(opened, 401);
        }
    }

    private boolean waitingForUserLock() {
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from pg_stat_activity where datname=current_database() and wait_event_type='Lock' and query ilike '%app_user%' and query not ilike '%pg_stat_activity%')", Boolean.class));
    }
    private static void awaitLatch(CountDownLatch latch) {
        try { if (!latch.await(15, TimeUnit.SECONDS)) throw new IllegalStateException("latch timeout"); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
    }
    private static long version(AuthenticatedSession session) {
        return new GatewayJwtVerifier(KEYS.getPublic(), CLOCK).verify(session.accessToken()).sessionVersion();
    }
    private void assertGateway(AuthenticatedSession session, int expected) throws Exception {
        var filter = new GatewayAuthenticationFilter(new GatewayJwtVerifier(KEYS.getPublic(), CLOCK),
                new ObjectMapper(), CLOCK, new RestAuthServiceClient("http://localhost:" + port));
        var request = new MockHttpServletRequest("GET", "/api/v1/auth/identities");
        request.addHeader("Authorization", "Bearer " + session.accessToken());
        request.setAttribute(RequestIdFilter.ATTRIBUTE, "req-session-integration");
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        assertThat(response.getStatus()).isEqualTo(expected);
        if (expected == 200) assertThat(chain.getRequest()).isSameAs(request);
        else {
            assertThat(chain.getRequest()).isNull();
            assertThat(response.getContentAsString()).contains("ACCESS_TOKEN_EXPIRED");
        }
    }
    @TestConfiguration(proxyBeanMethods = false)
    static class FixedTokens {
        @Bean @Primary Clock sessionClock() { return CLOCK; }
        @Bean @Primary JwtProvider sessionJwt() {
            return new JwtProvider(KEYS.getPrivate(), KEYS.getPublic(), Duration.ofMinutes(30), CLOCK);
        }
    }
}
