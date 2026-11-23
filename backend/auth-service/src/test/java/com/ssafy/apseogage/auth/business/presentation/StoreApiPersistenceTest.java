package com.ssafy.apseogage.auth.business.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.auth.PostgresTestSupport;
import com.ssafy.apseogage.auth.RedisTestSupport;
import com.ssafy.apseogage.auth.auth.domain.AppUser;
import com.ssafy.apseogage.auth.auth.infrastructure.AppUserRepository;
import com.ssafy.apseogage.auth.business.application.BusinessService;
import com.ssafy.apseogage.auth.business.application.PermissionService;
import java.time.Instant;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Real internal HTTP mapping, PostgreSQL commits/locks and Redis invalidation. */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class StoreApiPersistenceTest {
    @Autowired MockMvc mvc;
    @Autowired BusinessService businesses;
    @Autowired AppUserRepository users;
    @Autowired JdbcTemplate jdbc;
    @Autowired PermissionService permissions;
    @Autowired StringRedisTemplate redis;
    @Autowired PlatformTransactionManager transactionManager;
    private final JsonMapper json = JsonMapper.builder().build();

    @Test void createsPrimaryStoreAndListsPersistedInheritedSettings() throws Exception {
        Fixture f = fixture();
        JsonNode created = body(create(f, UUID.randomUUID(), "{\"name\":\" Main \"}")
                .andExpect(status().isCreated()).andReturn());
        assertThat(created.path("name").asText()).isEqualTo("Main");
        assertThat(created.path("businessId").asText()).isEqualTo(f.businessId());
        assertThat(created.path("internalBusinessId").asLong()).isPositive();
        assertThat(created.path("internalStoreId").asLong()).isPositive();
        assertThat(created.path("isPrimary").asBoolean()).isTrue();
        assertThat(created.path("industry").asText()).isEqualTo("CAFE");
        assertThat(created.path("minimumReserveAmount").asLong()).isEqualTo(3_000_000);
        assertThat(created.path("inheritedFields").toString())
                .isEqualTo("[\"industry\",\"minimumReserveAmount\"]");
        assertThat(created.has("dataSourceCount")).isFalse();
        assertThat(created.has("twinVersion")).isFalse();
        assertThat(created.has("posLinked")).isFalse();
        list(f, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.stores[0].storeId").value(created.path("storeId").asText()))
                .andExpect(jsonPath("$.primaryStoreId").value(created.path("storeId").asText()))
                .andExpect(jsonPath("$.storeLimit").value(1));
    }

    @Test void idempotencyReplayReturnsExistingStoreAndDifferentBodyConflicts() throws Exception {
        Fixture f = fixture(); UUID key = UUID.randomUUID();
        MvcResult first = create(f, key, "{\"name\":\"Main\"}").andExpect(status().isCreated()).andReturn();
        MvcResult replay = create(f, key, "{\"name\":\"Main\"}").andExpect(status().isOk()).andReturn();
        assertThat(body(replay)).isEqualTo(body(first));
        assertThat(replay.getResponse().getHeader("Location"))
                .isEqualTo("/api/v1/businesses/" + f.businessId() + "/stores/" + body(first).path("storeId").asText());
        create(f, key, "{\"name\":\"Other\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        create(f, UUID.randomUUID(), "{\"name\":\"Main\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STORE_LIMIT_EXCEEDED"));
        assertThat(storeCount(f)).isEqualTo(1);
    }

    @Test void futureOpeningIsPreparingAndStatusFiltersAreApplied() throws Exception {
        Fixture f = fixture();
        create(f, UUID.randomUUID(), "{\"name\":\"Future\",\"openedAt\":\"2099-01-01\"}")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PREPARING"))
                .andExpect(jsonPath("$.openedAt").value("2099-01-01"));
        list(f, "ACTIVE").andExpect(status().isOk()).andExpect(jsonPath("$.stores").isEmpty());
        list(f, "PREPARING,CLOSED").andExpect(status().isOk()).andExpect(jsonPath("$.stores.length()").value(1));
        list(f, "WRONG").andExpect(status().isBadRequest());
    }

    @Test void excludesClosedStoresByDefaultAndCanExplicitlyListThem() throws Exception {
        Fixture f = fixture();
        JsonNode created = body(create(f, UUID.randomUUID(), "{\"name\":\"Main\"}").andExpect(status().isCreated()).andReturn());
        jdbc.update("update core.store set status='CLOSED' where store_id=?", created.path("internalStoreId").asLong());
        list(f, null).andExpect(status().isOk()).andExpect(jsonPath("$.stores").isEmpty());
        list(f, "CLOSED").andExpect(status().isOk()).andExpect(jsonPath("$.stores[0].status").value("CLOSED"));
    }

    @Test void openingBeforeBusinessDateIs422AndDoesNotConsumeIdempotencyKey() throws Exception {
        Fixture f = fixture(); UUID key = UUID.randomUUID();
        create(f, key, "{\"name\":\"Main\",\"openedAt\":\"2023-12-31\"}")
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        create(f, key, "{\"name\":\"Main\",\"openedAt\":\"2024-01-01\"}")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"name\":\" \"}", "{\"name\":\"abcdefghijklmnopqrstuvwxyzabcdefghijklmnopqrstuvwxyz\"}",
            "{\"name\":\"Main\",\"industry\":\"INVALID\"}", "{\"name\":\"Main\",\"minimumReserveAmount\":-1}",
            "{\"name\":\"Main\",\"minimumReserveAmount\":1.5}", "{\"name\":\"Main\",\"minimumReserveAmount\":\"123\"}",
            "{\"name\":\"Main\",\"minimumReserveAmount\":9223372036854775808}",
            "{\"name\":\"Main\",\"openedAt\":\"2024-02-30\"}", "{\"name\":42}"})
    void rejectsInvalidInputWithoutWriting(String request) throws Exception {
        Fixture f = fixture();
        create(f, UUID.randomUUID(), request).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        assertThat(storeCount(f)).isZero();
    }

    @Test void missingIdempotencyAndInternalHeadersAreRejected() throws Exception {
        Fixture f = fixture();
        mvc.perform(post(path(f)).header("X-User-Id", f.user().internalId())
                        .header("X-Internal-Caller", "gateway").header("X-Request-Id", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Main\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get(path(f)).header("X-User-Id", f.user().internalId()))
                .andExpect(status().isUnauthorized());
    }

    @Test void strangerRevokedMembershipAndArchivedBusinessRemainHiddenIncludingReplay() throws Exception {
        Fixture f = fixture(); UUID key = UUID.randomUUID();
        create(f, key, "{\"name\":\"Main\"}").andExpect(status().isCreated());
        Fixture stranger = new Fixture(newUser(), f.businessId());
        create(stranger, key, "{\"name\":\"Main\"}").andExpect(status().isNotFound());
        list(stranger, null).andExpect(status().isNotFound());
        jdbc.update("update core.business_member set status='REVOKED' where user_id=?", f.user().internalId());
        create(f, key, "{\"name\":\"Main\"}").andExpect(status().isNotFound());
        list(f, null).andExpect(status().isNotFound());
        jdbc.update("update core.business_member set status='ACTIVE' where user_id=?", f.user().internalId());
        jdbc.update("update core.business set status='ARCHIVED' where public_id=?", f.businessId());
        list(f, null).andExpect(status().isNotFound());
    }

    @Test void idempotencyKeyIsScopedToUserAndBusiness() throws Exception {
        Fixture f = fixture(); UUID key = UUID.randomUUID();
        create(f, key, "{\"name\":\"Main\"}").andExpect(status().isCreated());
        String otherBusiness = businesses.create(f.user().internalId(), UUID.randomUUID(), "Other", "CAFE", 1L, null)
                .business().businessId();
        create(new Fixture(f.user(), otherBusiness), key, "{\"name\":\"Main\"}").andExpect(status().isCreated());
        AppUser member = newUser(); addMember(f, member);
        create(new Fixture(member, f.businessId()), key, "{\"name\":\"Main\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STORE_LIMIT_EXCEEDED"));
    }

    @Test void concurrentSameKeyCreatesOnceAndReplays() throws Exception {
        Fixture f = fixture(); UUID key = UUID.randomUUID();
        List<Integer> statuses = together(() -> create(f, key, "{\"name\":\"Main\"}").andReturn().getResponse().getStatus(),
                () -> create(f, key, "{\"name\":\"Main\"}").andReturn().getResponse().getStatus());
        assertThat(statuses).containsExactlyInAnyOrder(201, 200);
        assertThat(storeCount(f)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from core.store_idempotency where user_id=?", Long.class, f.user().internalId())).isEqualTo(1);
    }

    @Test void concurrentDifferentKeysStillCreateOnlyOneStore() throws Exception {
        Fixture f = fixture();
        List<Integer> statuses = together(() -> create(f, UUID.randomUUID(), "{\"name\":\"First\"}").andReturn().getResponse().getStatus(),
                () -> create(f, UUID.randomUUID(), "{\"name\":\"Second\"}").andReturn().getResponse().getStatus());
        assertThat(statuses).containsExactlyInAnyOrder(201, 409);
        assertThat(storeCount(f)).isEqualTo(1);
    }

    @Test void creationWaitsForBusinessSettingsCommitBeforeInheriting() throws Exception {
        Fixture f = fixture();
        CountDownLatch updated = new CountDownLatch(1), commit = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var update = pool.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
                businesses.update(f.user().internalId(), f.businessId(), 0, null, "BAKERY", 8_000_000L);
                updated.countDown();
                try { if (!commit.await(15, TimeUnit.SECONDS)) throw new IllegalStateException("commit not released"); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
            }));
            try {
                assertThat(updated.await(10, TimeUnit.SECONDS)).isTrue();
                var creation = pool.submit(() -> create(f, UUID.randomUUID(), "{\"name\":\"Main\"}")
                        .andExpect(status().isCreated()).andReturn());
                await().atMost(Duration.ofSeconds(10)).until(() -> jdbc.queryForObject(
                        "select count(*) from pg_stat_activity where datname=current_database() and wait_event_type='Lock' and query like '%business%'",
                        Long.class) > 0);
                assertThat(creation.isDone()).isFalse();
                commit.countDown();
                JsonNode created = body(creation.get(10, TimeUnit.SECONDS));
                assertThat(created.path("industry").asText()).isEqualTo("BAKERY");
                assertThat(created.path("minimumReserveAmount").asLong()).isEqualTo(8_000_000);
                update.get(10, TimeUnit.SECONDS);
            } finally { commit.countDown(); }
        }
    }

    @Test void businessUpdatesInheritedFieldsAndLeavesExplicitOverridesIntact() throws Exception {
        Fixture inherited = fixture(); Fixture explicit = fixture(); Fixture mixed = fixture();
        UUID key = UUID.randomUUID();
        create(inherited, key, "{\"name\":\"Main\"}").andExpect(status().isCreated());
        create(explicit, UUID.randomUUID(), "{\"name\":\"Main\",\"industry\":\"BAR\",\"minimumReserveAmount\":0}").andExpect(status().isCreated());
        create(mixed, UUID.randomUUID(), "{\"name\":\"Main\",\"industry\":\"BAR\"}").andExpect(status().isCreated());
        for (Fixture f : List.of(inherited, explicit, mixed)) {
            businesses.update(f.user().internalId(), f.businessId(), 0, null, "BAKERY", 7_000_000L);
        }
        list(inherited, null).andExpect(jsonPath("$.stores[0].industry").value("BAKERY"))
                .andExpect(jsonPath("$.stores[0].minimumReserveAmount").value(7_000_000));
        list(explicit, null).andExpect(jsonPath("$.stores[0].industry").value("BAR"))
                .andExpect(jsonPath("$.stores[0].minimumReserveAmount").value(0))
                .andExpect(jsonPath("$.stores[0].inheritedFields").isEmpty());
        list(mixed, null).andExpect(jsonPath("$.stores[0].industry").value("BAR"))
                .andExpect(jsonPath("$.stores[0].minimumReserveAmount").value(7_000_000));
        create(inherited, key, "{\"name\":\"Main\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.minimumReserveAmount").value(7_000_000));
    }

    @Test void creationAndBusinessUpdatesEvictAllActiveMembersOnlyAfterCommit() throws Exception {
        Fixture f = fixture(); AppUser member = newUser(); addMember(f, member);
        cache(f.user(), member);
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            try { create(f, UUID.randomUUID(), "{\"name\":\"Main\"}").andExpect(status().isCreated()); }
            catch (Exception e) { throw new RuntimeException(e); }
            assertCached(f.user(), member);
        });
        assertEvicted(f.user(), member);
        cache(f.user(), member);
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            businesses.update(f.user().internalId(), f.businessId(), 0, "Renamed", null, 5L);
            assertCached(f.user(), member);
        });
        assertEvicted(f.user(), member);
        permissions.permissionsOf(member.publicId().value());
        assertThat(redis.opsForValue().get("edge:perm:" + member.publicId().value()))
                .contains("\"minimumReserveAmount\":5").contains("\"name\":\"Renamed\"");
    }

    @Test void rollbackPreservesCacheAndLeavesNeitherStoreNorIdempotencyRecord() throws Exception {
        Fixture f = fixture(); UUID key = UUID.randomUUID(); cache(f.user());
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            try { create(f, key, "{\"name\":\"Main\"}").andExpect(status().isCreated()); }
            catch (Exception e) { throw new RuntimeException(e); }
            tx.setRollbackOnly();
        });
        assertCached(f.user()); assertThat(storeCount(f)).isZero();
        create(f, key, "{\"name\":\"Main\"}").andExpect(status().isCreated());
    }

    private Fixture fixture() {
        AppUser user = newUser();
        return new Fixture(user, businesses.create(user.internalId(), UUID.randomUUID(), "Business", "CAFE", 3_000_000L,
                LocalDate.of(2024, 1, 1)).business().businessId());
    }
    private AppUser newUser() { return users.saveAndFlush(AppUser.register(UUID.randomUUID() + "@example.com", "Owner", Instant.now())); }
    private String path(Fixture f) { return "/internal/businesses/" + f.businessId() + "/stores"; }
    private ResultActions create(Fixture f, UUID key, String request) throws Exception {
        return mvc.perform(post(path(f)).header("X-User-Id", f.user().internalId()).header("X-Internal-Caller", "gateway")
                .header("X-Request-Id", UUID.randomUUID()).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(request));
    }
    private ResultActions list(Fixture f, String filter) throws Exception {
        var request = get(path(f)).header("X-User-Id", f.user().internalId()).header("X-Internal-Caller", "gateway")
                .header("X-Request-Id", UUID.randomUUID());
        if (filter != null) request.param("status", filter);
        return mvc.perform(request);
    }
    private JsonNode body(MvcResult result) { return json.readTree(result.getResponse().getContentAsByteArray()); }
    private long storeCount(Fixture f) { return jdbc.queryForObject("select count(*) from core.store s join core.business b using(business_id) where b.public_id=?", Long.class, f.businessId()); }
    private void addMember(Fixture f, AppUser user) {
        jdbc.update("insert into core.business_member(role,status,granted_at,created_at,updated_at,business_id,user_id) select 'MANAGER','ACTIVE',now(),now(),now(),business_id,? from core.business where public_id=?", user.internalId(), f.businessId());
    }
    private void cache(AppUser... members) { for (AppUser u : members) permissions.permissionsOf(u.publicId().value()); }
    private void assertCached(AppUser... members) { for (AppUser u : members) assertThat(redis.hasKey("edge:perm:" + u.publicId().value())).isTrue(); }
    private void assertEvicted(AppUser... members) { for (AppUser u : members) assertThat(redis.hasKey("edge:perm:" + u.publicId().value())).isFalse(); }
    private record Fixture(AppUser user, String businessId) {}
    private static <T> List<T> together(Callable<T> first, Callable<T> second) throws Exception {
        CountDownLatch ready = new CountDownLatch(2), start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> { ready.countDown(); start.await(); return first.call(); });
            var b = pool.submit(() -> { ready.countDown(); start.await(); return second.call(); });
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue(); start.countDown();
            return List.of(a.get(25, TimeUnit.SECONDS), b.get(25, TimeUnit.SECONDS));
        }
    }
}
