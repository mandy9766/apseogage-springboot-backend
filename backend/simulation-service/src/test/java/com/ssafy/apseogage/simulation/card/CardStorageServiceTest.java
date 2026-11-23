package com.ssafy.apseogage.simulation.card;

import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.simulation.card.application.CardStorageService;
import com.ssafy.apseogage.simulation.card.application.CardValidationService;
import com.ssafy.apseogage.simulation.card.application.CardStorageService.Scope;
import com.ssafy.apseogage.simulation.card.application.CardStorageService.TimelineMove;
import com.ssafy.apseogage.simulation.card.domain.*;
import com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardIdempotencyRepository;
import com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardSnapshotRepository;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy.ProfileType;
import com.ssafy.apseogage.simulation.scenario.infrastructure.JdbcScenarioVersionRepository;
import com.ssafy.apseogage.simulation.common.error.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;

/** Real PostgreSQL transactions; not an HTTP/auth integration test. */
@Testcontainers
class CardStorageServiceTest {
    @Container static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17.11")
            .withDatabaseName("card_crud").withInitScript("db/init-test-schema.sql");
    static AnnotationConfigApplicationContext context;
    static JdbcTemplate jdbc;
    static CardStorageService service;
    static final Scope SCOPE = new Scope(7, 77, 42);
    static final OffsetDateTime NOW = OffsetDateTime.parse("2026-09-10T12:00:00+09:00");

    @TestConfiguration @EnableTransactionManagement
    static class Config {
        @Bean DataSource dataSource() {
            return new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        }
        @Bean DataSourceTransactionManager transactionManager(DataSource source) { return new DataSourceTransactionManager(source); }
        @Bean JdbcCardSnapshotRepository cards(DataSource source) { return new JdbcCardSnapshotRepository(source); }
        @Bean JdbcScenarioVersionRepository versions(DataSource source) { return new JdbcScenarioVersionRepository(source); }
        @Bean JdbcCardIdempotencyRepository idempotency(DataSource source) { return new JdbcCardIdempotencyRepository(source); }
        @Bean CardStorageService service(JdbcCardSnapshotRepository cards, JdbcScenarioVersionRepository versions,
                JdbcCardIdempotencyRepository idempotency) {
            return new CardStorageService(cards, versions, idempotency, Clock.fixed(NOW.toInstant(), ZoneId.of("Asia/Seoul")));
        }
        @Bean CardValidationService validation(CardStorageService service) { return new CardValidationService(service); }
    }
    @BeforeAll static void open() {
        Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("simulation").defaultSchema("simulation").table("flyway_schema_history_simulation")
                .locations("classpath:db/migration").load().migrate();
        context = new AnnotationConfigApplicationContext(Config.class);
        jdbc = new JdbcTemplate(context.getBean(DataSource.class));
        service = context.getBean(CardStorageService.class);
    }
    @AfterAll static void close() { if (context != null) context.close(); }
    @BeforeEach void seed() {
        // This class owns the disposable database; no shared application database.
        jdbc.execute("TRUNCATE simulation.scenario CASCADE");
        Long scenario = jdbc.queryForObject("""
            INSERT INTO simulation.scenario(business_id,store_id,created_by_user_id,name,status,created_at,updated_at,public_id)
            VALUES(77,42,7,'Draft','DRAFT',now(),now(),'scn_test') RETURNING scenario_id
            """, Long.class);
        Long version = jdbc.queryForObject("""
            INSERT INTO simulation.scenario_version(scenario_id,base_twin_version_id,version_no,created_at,created_by_user_id,
              operation_mode,wizard_step,reserve_policy_type,reserve_floor_amount,reserve_basis,effective_reserve_amount,
              reserve_source,operating_policy)
            VALUES(?,14,1,now(),7,'BALANCED','CARDS','PROFILE',300000,'legacy-basis',300000,'PROFILE',
              '{"profileType":"MAX_REVENUE","reserveRatio":null,"basis":"BASELINE_REVENUE","targetMetric":"MONTH_END_CASH_BALANCE","policyVersion":"V6_20260908"}')
            RETURNING scenario_version_id
            """, Long.class, scenario);
        jdbc.update("UPDATE simulation.scenario SET current_version_id=? WHERE scenario_id=?", version, scenario);
        jdbc.update("""
            INSERT INTO simulation.search_policy(scenario_version_id,fixed_conditions,searchable_variables,preferences,
              excluded_options,financial_constraints,max_candidates,max_retries,created_at,reserve_policy_type,reserve_floor,reserve_basis)
            VALUES(?,'{"keep":"original"}','{}','{}','[]','{}',100,2,now(),'PROFILE',300000,'original')
            """, version);
    }
    static CardEffectSnapshot direct() {
        return CardEffectSnapshot.builder().name("Cost").direction("OUT").effectType("ONE_TIME")
                .inputMode("DIRECT").valueType("AMOUNT").unit("AMOUNT").amount(15000L).recurrence("NONE")
                .paymentTerms("{\"mode\":\"LUMP_SUM\",\"installmentMonths\":1,\"upfrontRate\":0}")
                .startOffsetMonth(0).durationMonths(1).displayOrder(0).effectSource("USER").userConfirmed(true)
                .periodAnchor("EACH_EXECUTION").effectRole("DIRECT").enabled(true).valueDirection("INCREASE")
                .valueOperation("DELTA").scopeType("STORE").changeCause("COST_CHANGE").costLink("{\"driver\":\"FIXED\"}").build();
    }
    static CardEffectSnapshot butterfly() {
        return CardEffectSnapshot.builder().name("Operating cost").direction("OUT").effectType("COST_RATE")
                .inputMode("DIRECT").valueType("RATE").unit("RATE").rate(new BigDecimal("0.10")).recurrence("NONE")
                .startOffsetMonth(0).durationMonths(3).displayOrder(1).effectSource("USER").userConfirmed(true)
                .periodAnchor("FIRST_EXECUTION").effectRole("BUTTERFLY").enabled(false).valueDirection("INCREASE")
                .valueOperation("DELTA").rateBasis("BASELINE_OPERATING_EXPENSE").scopeType("STORE").changeCause("USER_ESTIMATE").build();
    }
    static CardSnapshot input() {
        return CardSnapshot.builder().kind("DECISION").actionType("ADVERTISING").title("Campaign")
                .source("USER_INPUT").locked(false).enabled(true).userConfirmed(true).scheduleMode("USER_SELECTED")
                .creationMethod("DIRECT").runDurationMonths(1).effects(List.of(direct(), butterfly()))
                .executionMonths(List.of(new CardSnapshot.ExecutionMonth(YearMonth.of(2026,10),"USER_SELECTED",true,NOW,"chosen",0,NOW),
                        new CardSnapshot.ExecutionMonth(YearMonth.of(2026,12),"USER_SELECTED",true,NOW,"chosen again",1,NOW)))
                .allowedMonths(List.of()).build();
    }
    /**
     * 기존 단언을 그대로 두기 위한 도우미 — CARD-02 멱등 기록(Spec 결정 ⑧)이 붙으면서
     * {@code add} 가 키·해시를 받고 {@link CardStorageService.Creation} 을 돌려주게 됐다.
     *
     * <p><b>호출마다 다른 키를 준다.</b> 같은 키를 재사용하면 이 클래스의 "두 번째 카드를 만든다"
     * 류 검증이 재사용(200)으로 바뀌어 검증 대상이 달라진다. 멱등성 자체는
     * {@link CardIdempotencyTest} 가 따로 검증한다.
     */
    static CardStorageService.Snapshot addCard(Scope scope, String scenarioId, long expectedVersion, CardSnapshot input) {
        String key = UUID.randomUUID().toString();
        return service.add(scope, scenarioId, expectedVersion, input, key, "hash-" + key).snapshot();
    }
    static CardPatch.CardPatchBuilder patch() { return CardPatch.builder(); }
    static <T> CardPatch.Change<T> change(T value) { return CardPatch.Change.of(value); }
    void fails(ErrorCode code, org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action).isInstanceOfSatisfying(BusinessException.class, ex -> assertThat(ex.errorCode()).isEqualTo(code));
    }

    @Test void preflightReadsPersistedIncompleteInputWithoutCreatingAVersion() {
        var saved = addCard(SCOPE, "scn_test", 1, input().toBuilder().runDurationMonths(null).build());
        String id = saved.cards().getFirst().cardId();
        var validation = context.getBean(CardValidationService.class);
        var result = validation.checkCurrentInputs(SCOPE, "scn_test", 2, YearMonth.of(2026, 9),
                Map.of(id, CardExecutionValidator.InputOrigin.CURRENT));
        assertThat(result.scenarioVersion()).isEqualTo(2);
        assertThat(result.baseMonth()).isEqualTo(YearMonth.of(2026, 9));
        CardExecutionValidatorTest.has(result.cardIssues().get(id), "INCOMPLETE_CARD_EXISTS", "runDurationMonths");
        assertThat(service.read(SCOPE, "scn_test")).isEqualTo(saved);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM simulation.scenario_version", Long.class)).isEqualTo(2);
    }

    @Test void preflightRejectsStaleVersionAndHidesOtherBusinessAndStore() {
        addCard(SCOPE, "scn_test", 1, input());
        var validation = context.getBean(CardValidationService.class);
        var base = YearMonth.of(2026, 9);
        var origin = Map.<String, CardExecutionValidator.InputOrigin>of();
        fails(ErrorCode.VERSION_CONFLICT, () -> validation.checkCurrentInputs(SCOPE, "scn_test", 1, base, origin));
        fails(ErrorCode.RESOURCE_NOT_FOUND, () -> validation.checkCurrentInputs(new Scope(7, 88, 42), "scn_test", 2, base, origin));
        fails(ErrorCode.RESOURCE_NOT_FOUND, () -> validation.checkCurrentInputs(new Scope(7, 77, 43), "scn_test", 2, base, origin));
        fails(ErrorCode.RESOURCE_NOT_FOUND, () -> validation.checkCurrentInputs(SCOPE, "scn_missing", 2, base, origin));
    }

    @Test void preflightUsesCallerFixedMonthAndPreservesReadyStorageStatusOnPeriodError() {
        var saved = addCard(SCOPE, "scn_test", 1, input().toBuilder()
                .executionMonths(List.of(input().executionMonths().getFirst())).build());
        String id = saved.cards().getFirst().cardId();
        var validation = context.getBean(CardValidationService.class);
        assertThat(validation.checkCurrentInputs(SCOPE, "scn_test", 2, YearMonth.of(2026, 9),
                Map.of(id, CardExecutionValidator.InputOrigin.CURRENT)).cardIssues().get(id)).isEmpty();
        var expired = validation.checkCurrentInputs(SCOPE, "scn_test", 2, YearMonth.of(2027, 1),
                Map.of(id, CardExecutionValidator.InputOrigin.CURRENT));
        CardExecutionValidatorTest.has(expired.cardIssues().get(id), "INVALID_EXECUTION_MONTHS", "executionMonths[0].month");
        assertThat(service.read(SCOPE, "scn_test")).isEqualTo(saved);
        assertThat(saved.cards().getFirst().status()).isEqualTo("READY");
    }

    @Test void preflightClassifiesMixedLegacyAndCurrentCardsSeparatelyWithoutDefaults() {
        var old = addCard(SCOPE, "scn_test", 1, input().toBuilder().runDurationMonths(null).build());
        String legacyId = old.cards().getFirst().cardId();
        var mixed = addCard(SCOPE, "scn_test", 2, input().toBuilder().runDurationMonths(null).build());
        String newId = mixed.cards().stream().map(CardSnapshot::cardId).filter(id -> !id.equals(legacyId)).findFirst().orElseThrow();
        var validation = context.getBean(CardValidationService.class);
        var result = validation.checkCurrentInputs(SCOPE, "scn_test", 3, YearMonth.of(2026, 9),
                Map.of(legacyId, CardExecutionValidator.InputOrigin.LEGACY, newId, CardExecutionValidator.InputOrigin.CURRENT));
        CardExecutionValidatorTest.has(result.cardIssues().get(legacyId), "LEGACY_CARD_RECONFIRMATION_REQUIRED", "runDurationMonths");
        CardExecutionValidatorTest.has(result.cardIssues().get(newId), "INCOMPLETE_CARD_EXISTS", "runDurationMonths");
        assertThat(result.cardIssues().get(newId)).noneMatch(issue -> issue.code() == ErrorCode.LEGACY_CARD_RECONFIRMATION_REQUIRED);
        assertThatThrownBy(() -> validation.checkCurrentInputs(SCOPE, "scn_test", 3, YearMonth.of(2026, 9),
                Map.of(legacyId, CardExecutionValidator.InputOrigin.LEGACY))).isInstanceOf(IllegalArgumentException.class);
        assertThat(service.read(SCOPE, "scn_test")).isEqualTo(mixed);
    }
    @Test void addsAndReadsBothIndependentEffectsWithServerIds() {
        var saved = addCard(SCOPE,"scn_test",1,input());
        assertThat(saved.scenarioVersion()).isEqualTo(2);
        var card = saved.cards().getFirst();
        assertThat(card.cardId()).startsWith("card_");
        assertThat(card.effects()).extracting(CardEffectSnapshot::effectId).doesNotHaveDuplicates().allMatch(Objects::nonNull);
        assertThat(card.effects().getFirst().amount()).isEqualTo(15000);
        assertThat(card.effects().get(1).rate()).isEqualByComparingTo("0.10");
        assertThat(card.effects().get(1).enabled()).isFalse();
        assertThat(card.effects().get(1).rateBasis()).isEqualTo("BASELINE_OPERATING_EXPENSE");
        assertThat(card.status()).isEqualTo("READY");
        assertThat(card.executionMonths()).extracting(m -> m.month().toString()).containsExactly("2026-10","2026-12");
        assertThat(service.read(SCOPE,"scn_test")).isEqualTo(saved);
        assertThat(service.readVersion(SCOPE,"scn_test",1).cards()).isEmpty();
    }
    @Test void editsOnlyTargetAndPreservesEveryOldVersionAndEffectId() {
        var first = addCard(SCOPE,"scn_test",1,input());
        var before = addCard(SCOPE,"scn_test",2,input().toBuilder().title("Second").build());
        var card = before.cards().getFirst();
        var effects = new ArrayList<>(card.effects());
        effects.set(0,effects.getFirst().toBuilder().amount(2800000L).build());
        var after = service.update(SCOPE,"scn_test",3,card.cardId(),patch().effects(change(effects)).build());
        assertThat(after.scenarioVersion()).isEqualTo(4);
        assertThat(after.cards().getFirst().cardId()).isEqualTo(card.cardId());
        assertThat(after.cards().getFirst().effects().getFirst().effectId()).isEqualTo(card.effects().getFirst().effectId());
        assertThat(after.cards().getFirst().effects().get(1)).isEqualTo(card.effects().get(1));
        assertThat(after.cards().get(1)).isEqualTo(before.cards().get(1));
        assertThat(service.readVersion(SCOPE,"scn_test",2)).isEqualTo(first);
        assertThat(service.readVersion(SCOPE,"scn_test",3)).isEqualTo(before);
    }
    @Test void lockDisableAndDeleteKeepHistoricalValues() {
        var saved = addCard(SCOPE,"scn_test",1,input());
        String id = saved.cards().getFirst().cardId();
        var locked = service.update(SCOPE,"scn_test",2,id,patch().locked(change(true)).enabled(change(false)).build());
        assertThat(locked.cards().getFirst().status()).isEqualTo("INACTIVE");
        assertThat(locked.cards().getFirst().locked()).isTrue();
        assertThat(locked.cards().getFirst().effects()).isEqualTo(saved.cards().getFirst().effects());
        var deleted = service.delete(SCOPE,"scn_test",3,id);
        assertThat(deleted.cards()).isEmpty();
        assertThat(service.readVersion(SCOPE,"scn_test",2)).isEqualTo(saved);
        assertThat(service.readVersion(SCOPE,"scn_test",3)).isEqualTo(locked);
    }
    @Test void rejectsMovingLockedCardWithoutUnlocking() {
        var saved = addCard(SCOPE,"scn_test",1,input().toBuilder().locked(true).build());
        var id = saved.cards().getFirst().cardId();
        fails(ErrorCode.CARD_LOCKED, () -> service.update(SCOPE,"scn_test",2,id,patch().executionMonths(change(List.of())).build()));
        assertThat(service.read(SCOPE,"scn_test")).isEqualTo(saved);
        var unlocked = service.update(SCOPE,"scn_test",2,id,patch().locked(change(false)).executionMonths(change(List.of())).build());
        assertThat(unlocked.cards().getFirst().executionMonths()).isEmpty();
        assertThat(unlocked.cards().getFirst().status()).isEqualTo("INCOMPLETE");
    }
    @Test void movesLockedCardWhenPatchAssertsLock() {
        // 잠금은 자동 이동 금지다 — locked 를 함께 보낸 사용자 편집은 잠긴 카드를 옮긴다 (Spec 2026-09-25 B-2).
        var saved = addCard(SCOPE,"scn_test",1,input().toBuilder().locked(true).build());
        var id = saved.cards().getFirst().cardId();
        var month = List.of(new CardSnapshot.ExecutionMonth(YearMonth.of(2026,11),"USER_SELECTED",true,NOW,null,0,NOW));
        var moved = service.update(SCOPE,"scn_test",2,id,patch().locked(change(true)).executionMonths(change(month)).build());
        assertThat(moved.cards().getFirst().locked()).isTrue();
        assertThat(moved.cards().getFirst().executionMonths()).extracting(CardSnapshot.ExecutionMonth::month)
                .containsExactly(YearMonth.of(2026,11));
    }
    @Test void lockedAutoPlacedScheduleMayStartOutsideCandidates() {
        var candidates = List.of(YearMonth.of(2027,1), YearMonth.of(2027,2));
        var outside = List.of(YearMonth.of(2027,3));
        var kept = CardStorageService.schedule("AUTO_PLACED", outside, candidates, 2, true, NOW);
        assertThat(kept.allowedMonths()).extracting(CardSnapshot.AllowedMonth::month).containsExactlyElementsOf(candidates);
        fails(ErrorCode.INVALID_EXECUTION_MONTHS, () -> CardStorageService.schedule("AUTO_PLACED", outside, candidates, 2, false, NOW));
    }
    @Test void preservesMissingAndExplicitZeroAndPatchOmission() {
        var saved = addCard(SCOPE,"scn_test",1,input().toBuilder()
                .effects(List.of(direct().toBuilder().amount(null).startOffsetMonth(null).build()))
                .runDurationMonths(null).executionMonths(List.of()).build());
        var card = saved.cards().getFirst();
        assertThat(card.status()).isEqualTo("INCOMPLETE");
        assertThat(card.effects().getFirst().amount()).isNull();
        var filled = card.effects().getFirst().toBuilder().amount(0L).startOffsetMonth(0).build();
        var edited = service.update(SCOPE,"scn_test",2,card.cardId(),patch().effects(change(List.of(filled))).build());
        assertThat(edited.cards().getFirst().effects().getFirst().amount()).isZero();
        assertThat(edited.cards().getFirst().runDurationMonths()).isNull();
        assertThat(service.readVersion(SCOPE,"scn_test",2)).isEqualTo(saved);
    }
    @Test void omittedEffectsKeepAllValuesAndExplicitNullClearsNullablePeriod() {
        var saved = addCard(SCOPE,"scn_test",1,input());
        var card = saved.cards().getFirst();
        var edited = service.update(SCOPE,"scn_test",2,card.cardId(),patch().runDurationMonths(change(null)).title(change("Edited")).build());
        assertThat(edited.cards().getFirst().effects()).isEqualTo(card.effects());
        assertThat(edited.cards().getFirst().runDurationMonths()).isNull();
        assertThat(edited.cards().getFirst().status()).isEqualTo("INCOMPLETE");
    }
    @Test void wrongScopeScenarioCardAndEffectAreHidden() {
        var saved = addCard(SCOPE,"scn_test",1,input());
        String id = saved.cards().getFirst().cardId();
        fails(ErrorCode.RESOURCE_NOT_FOUND, () -> service.read(new Scope(7,78,42),"scn_test"));
        fails(ErrorCode.RESOURCE_NOT_FOUND, () -> service.read(new Scope(7,77,43),"scn_test"));
        fails(ErrorCode.RESOURCE_NOT_FOUND, () -> service.update(SCOPE,"scn_other",2,id,patch().title(change("No")).build()));
        fails(ErrorCode.RESOURCE_NOT_FOUND, () -> service.delete(SCOPE,"scn_test",2,"card_other"));
        var second = addCard(SCOPE,"scn_test",2,input());
        var foreign = second.cards().get(1).effects().getFirst();
        fails(ErrorCode.RESOURCE_NOT_FOUND, () -> service.update(SCOPE,"scn_test",3,id,patch().effects(change(List.of(foreign))).build()));
        assertThat(service.read(SCOPE,"scn_test")).isEqualTo(second);
    }
    @Test void rejectsNegativeValuesAndMalformedEffectsWithoutVersionAdvance() {
        fails(ErrorCode.VALIDATION_ERROR, () -> addCard(SCOPE,"scn_test",1,input().toBuilder()
                .effects(List.of(direct().toBuilder().amount(-1L).build())).build()));
        fails(ErrorCode.VALIDATION_ERROR, () -> addCard(SCOPE,"scn_test",1,input().toBuilder().effects(List.of()).build()));
        assertThat(service.read(SCOPE,"scn_test").scenarioVersion()).isEqualTo(1);
    }
    @Test void replacingEffectsDropsOmittedOnesOnlyInNewVersionAndNewEffectsGetIds() {
        var saved = addCard(SCOPE,"scn_test",1,input());
        var card = saved.cards().getFirst();
        var edited = service.update(SCOPE,"scn_test",2,card.cardId(),patch().effects(change(List.of(card.effects().getFirst(),butterfly()))).build());
        assertThat(edited.cards().getFirst().effects().get(1).effectId()).isNotEqualTo(card.effects().get(1).effectId());
        assertThat(service.readVersion(SCOPE,"scn_test",2)).isEqualTo(saved);
    }
    @Test void concurrentSameVersionHasOneWinner() throws Exception {
        var barrier = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            Callable<String> command = () -> {
                barrier.await(10,TimeUnit.SECONDS);
                try { addCard(SCOPE,"scn_test",1,input()); return "OK"; }
                catch (BusinessException e) { return e.errorCode().name(); }
            };
            var first = executor.submit(command); var second = executor.submit(command);
            assertThat(List.of(first.get(20,TimeUnit.SECONDS),second.get(20,TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("OK","VERSION_CONFLICT");
        }
        assertThat(service.read(SCOPE,"scn_test").cards()).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM simulation.scenario_version",Long.class)).isEqualTo(2);
    }
    @Test void databaseFailureRollsBackVersionCardsAndPointer() {
        assertThatThrownBy(() -> addCard(SCOPE,"scn_test",1,input().toBuilder().guidanceSnapshot("not-json").build()))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(service.read(SCOPE,"scn_test").scenarioVersion()).isEqualTo(1);
        assertThat(service.read(SCOPE,"scn_test").cards()).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM simulation.scenario_version",Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM simulation.search_policy",Long.class)).isEqualTo(1);
    }
    @Test void copiesVersionPolicyAndSearchConstraintsWithoutChangingOriginal() {
        String original = jdbc.queryForObject("SELECT (to_jsonb(v)-ARRAY['scenario_version_id','version_no','created_at','created_by_user_id','snapshot_name'])::text FROM simulation.scenario_version v",String.class);
        String policy = jdbc.queryForObject("SELECT (to_jsonb(p)-ARRAY['search_policy_id','scenario_version_id'])::text FROM simulation.search_policy p",String.class);
        addCard(SCOPE,"scn_test",1,input());
        assertThat(jdbc.queryForList("SELECT (to_jsonb(v)-ARRAY['scenario_version_id','version_no','created_at','created_by_user_id','snapshot_name'])::text FROM simulation.scenario_version v",String.class))
                .containsExactly(original,original);
        assertThat(jdbc.queryForList("SELECT snapshot_name FROM simulation.scenario_version ORDER BY version_no",String.class))
                .containsExactly(null,"Draft");
        assertThat(jdbc.queryForList("SELECT (to_jsonb(p)-ARRAY['search_policy_id','scenario_version_id'])::text FROM simulation.search_policy p",String.class))
                .containsExactly(policy,policy);
    }
    @Test void savedActiveArchivedCannotBeEditedUntilLifecycleContractIsReady() {
        for (String status : List.of("SAVED","ACTIVE","ARCHIVED")) {
            jdbc.update("UPDATE simulation.scenario SET status=?",status);
            fails(ErrorCode.VALIDATION_ERROR, () -> addCard(SCOPE,"scn_test",1,input()));
            assertThat(service.read(SCOPE,"scn_test").scenarioVersion()).isEqualTo(1);
        }
    }
    @Test void legacyNullMetadataIsReadableAndNotInventedOnOtherCardEdit() {
        var saved = addCard(SCOPE,"scn_test",1,input());
        jdbc.update("UPDATE simulation.scenario_card_effect SET effect_role=NULL,enabled=NULL,rate_basis=NULL,period_anchor=NULL");
        var legacy = service.read(SCOPE,"scn_test").cards().getFirst();
        assertThat(legacy.effects().getFirst().enabled()).isNull();
        var edited = service.update(SCOPE,"scn_test",2,legacy.cardId(),patch().title(change("Keep legacy")).build());
        assertThat(edited.cards().getFirst().effects()).isEqualTo(legacy.effects());
        assertThat(edited.cards().getFirst().status()).isEqualTo("INCOMPLETE");
    }
    @Test void duplicateEffectIdsCannotBeUsedTwice() {
        var saved = addCard(SCOPE,"scn_test",1,input());
        var card = saved.cards().getFirst(); var effect = card.effects().getFirst();
        fails(ErrorCode.VALIDATION_ERROR, () -> service.update(SCOPE,"scn_test",2,card.cardId(),patch().effects(change(List.of(effect,effect))).build()));
        assertThat(service.read(SCOPE,"scn_test")).isEqualTo(saved);
    }
    @Test void explicitlyConfirmsCardWithoutRewritingOldConfirmation() {
        var saved=addCard(SCOPE,"scn_test",1,input().toBuilder().userConfirmed(false).build());
        assertThat(saved.cards().getFirst().status()).isEqualTo("INCOMPLETE");
        var updated=service.update(SCOPE,"scn_test",2,saved.cards().getFirst().cardId(),patch().userConfirmed(change(true)).build());
        assertThat(updated.cards().getFirst().status()).isEqualTo("READY");
        assertThat(updated.cards().getFirst().userConfirmed()).isTrue();
        assertThat(service.readVersion(SCOPE,"scn_test",2)).isEqualTo(saved);
    }

    // --- CARD-07 applyTimeline (BE-032, Spec 2026-09-14-be032-operating-policy-and-card-schedule-storage) ---

    static OperatingPolicy keepReserve(String ratio) {
        return new OperatingPolicy(ProfileType.KEEP_RESERVE,new BigDecimal(ratio),
                "BASELINE_REVENUE","MONTH_END_CASH_BALANCE","V6_20260908");
    }
    static OperatingPolicy maxRevenue() {
        return new OperatingPolicy(ProfileType.MAX_REVENUE,null,
                "BASELINE_REVENUE","MONTH_END_CASH_BALANCE","V6_20260908");
    }
    /** {@code scn_test} 시나리오의 특정 버전 행만 짚어서 읽는다(REVIEW MEDIUM-4 — 전역 LIMIT 1은 다른
     * 시나리오·버전과 뒤섞일 수 있는 약한 단언이었다). */
    String operatingPolicyJsonAt(long versionNo) {
        return jdbc.queryForObject("""
                SELECT v.operating_policy::text FROM simulation.scenario_version v
                JOIN simulation.scenario s ON s.scenario_id=v.scenario_id
                WHERE s.public_id='scn_test' AND v.version_no=?
                """,String.class,versionNo);
    }

    @Test void applyTimelineRejectsNonContiguousRepeatedRuns() {
        // BR-047 — 카드는 한 번 실행한다. 여러 달은 AUTO_PLACED 후보(allowedMonths)로 보낸다.
        var saved=addCard(SCOPE,"scn_test",1,input());
        var cardId=saved.cards().getFirst().cardId();
        var move=new TimelineMove(cardId,"USER_SELECTED",
                List.of(YearMonth.of(2027,3),YearMonth.of(2026,11),YearMonth.of(2027,1)),List.of(),2);
        fails(ErrorCode.INVALID_EXECUTION_MONTHS, () -> service.applyTimeline(SCOPE,"scn_test",2,List.of(move),null));
        assertThat(service.read(SCOPE,"scn_test")).isEqualTo(saved);
    }

    @Test void applyTimelineStoresSingleUserSelectedStartAsConfirmed() {
        var saved=addCard(SCOPE,"scn_test",1,input());
        var cardId=saved.cards().getFirst().cardId();
        var move=new TimelineMove(cardId,"USER_SELECTED",List.of(YearMonth.of(2027,1)),List.of(),2);
        var after=service.applyTimeline(SCOPE,"scn_test",2,List.of(move),null);
        assertThat(after.scenarioVersion()).isEqualTo(3);
        var months=after.cards().getFirst().executionMonths();
        assertThat(months).extracting(m->m.month().toString()).containsExactly("2027-01");
        assertThat(months).allMatch(m->"USER_SELECTED".equals(m.selectionSource()) && m.confirmed() && m.placementReason()==null);
        assertThat(months).extracting(CardSnapshot.ExecutionMonth::displayOrder).containsExactly(0);
        assertThat(after.cards().getFirst().runDurationMonths()).isEqualTo(2);
        assertThat(after.cards().getFirst().allowedMonths()).isEmpty();
    }

    @Test void applyTimelineKeepsExecutionAndAllowedMonthsTogetherForAutoPlacedCards() {
        var saved=addCard(SCOPE,"scn_test",1,input().toBuilder().scheduleMode("AUTO_PLACED")
                .executionMonths(List.of()).allowedMonths(List.of()).build());
        var cardId=saved.cards().getFirst().cardId();
        var move=new TimelineMove(cardId,"AUTO_PLACED",
                List.of(YearMonth.of(2026,11)),List.of(YearMonth.of(2026,11),YearMonth.of(2027,1)),1);
        var after=service.applyTimeline(SCOPE,"scn_test",2,List.of(move),null);
        var card=after.cards().getFirst();
        assertThat(card.executionMonths()).extracting(m->m.month().toString()).containsExactly("2026-11");
        assertThat(card.executionMonths().getFirst().selectionSource()).isEqualTo("AUTO_PLACED");
        assertThat(card.allowedMonths()).extracting(m->m.month().toString()).containsExactly("2026-11","2027-01");
    }

    @Test void applyTimelineStoresOperatingPolicyAndLeavesUntouchedCardsUnchanged() {
        var first=addCard(SCOPE,"scn_test",1,input());
        var withSecond=addCard(SCOPE,"scn_test",2,input().toBuilder().title("Second").build());
        var target=withSecond.cards().getFirst();
        var untouched=withSecond.cards().get(1);
        var move=new TimelineMove(target.cardId(),"USER_SELECTED",List.of(YearMonth.of(2026,11)),List.of(),1);
        var after=service.applyTimeline(SCOPE,"scn_test",3,List.of(move),keepReserve("0.30"));
        assertThat(after.scenarioVersion()).isEqualTo(4);
        assertThat(after.cards().get(1)).isEqualTo(untouched);
        assertThat(operatingPolicyJsonAt(after.scenarioVersion())).contains("\"profileType\": \"KEEP_RESERVE\"","\"reserveRatio\": 0.30");
    }

    @Test void applyTimelineWithoutPolicyKeepsPreviousOperatingPolicyUnchanged() {
        var saved=addCard(SCOPE,"scn_test",1,input());
        var before=operatingPolicyJsonAt(saved.scenarioVersion());
        var cardId=saved.cards().getFirst().cardId();
        var move=new TimelineMove(cardId,"USER_SELECTED",List.of(YearMonth.of(2026,11)),List.of(),1);
        var after=service.applyTimeline(SCOPE,"scn_test",2,List.of(move),null);
        assertThat(operatingPolicyJsonAt(after.scenarioVersion())).isEqualTo(before);
    }

    @Test void applyTimelineCanChangeOperatingPolicyAloneWithoutTouchingCardSchedule() {
        var saved=addCard(SCOPE,"scn_test",1,input());
        var after=service.applyTimeline(SCOPE,"scn_test",2,List.of(),maxRevenue());
        assertThat(after.scenarioVersion()).isEqualTo(3);
        assertThat(after.cards().getFirst().executionMonths()).isEqualTo(saved.cards().getFirst().executionMonths());
        assertThat(operatingPolicyJsonAt(after.scenarioVersion())).contains("\"profileType\": \"MAX_REVENUE\"","\"reserveRatio\": null");
    }

    @Test void applyTimelineRejectsVersionConflictWithoutCreatingNewVersion() {
        var saved=addCard(SCOPE,"scn_test",1,input());
        var cardId=saved.cards().getFirst().cardId();
        var move=new TimelineMove(cardId,"USER_SELECTED",List.of(YearMonth.of(2026,11)),List.of(),1);
        fails(ErrorCode.VERSION_CONFLICT, () -> service.applyTimeline(SCOPE,"scn_test",1,List.of(move),null));
        assertThat(service.read(SCOPE,"scn_test")).isEqualTo(saved);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM simulation.scenario_version",Long.class)).isEqualTo(2);
    }

    @Test void applyTimelineRejectsMovingLockedCardWithoutUnlocking() {
        var saved=addCard(SCOPE,"scn_test",1,input().toBuilder().locked(true).build());
        var cardId=saved.cards().getFirst().cardId();
        var move=new TimelineMove(cardId,"USER_SELECTED",List.of(YearMonth.of(2027,6)),List.of(),1);
        fails(ErrorCode.CARD_LOCKED, () -> service.applyTimeline(SCOPE,"scn_test",2,List.of(move),null));
        assertThat(service.read(SCOPE,"scn_test")).isEqualTo(saved);
    }

    // --- BE-034 §구현범위 4: AUTO_PLACED 실행 월의 허용 월 소속 저장 시점 검증 ---

    @Test void applyTimelineRejectsAutoPlacedExecutionMonthOutsideAllowedMonths() {
        var saved=addCard(SCOPE,"scn_test",1,input().toBuilder().scheduleMode("AUTO_PLACED")
                .executionMonths(List.of()).allowedMonths(List.of()).build());
        var cardId=saved.cards().getFirst().cardId();
        var move=new TimelineMove(cardId,"AUTO_PLACED",
                List.of(YearMonth.of(2027,2)),List.of(YearMonth.of(2026,11),YearMonth.of(2027,1)),1);
        fails(ErrorCode.INVALID_EXECUTION_MONTHS, () -> service.applyTimeline(SCOPE,"scn_test",2,List.of(move),null));
        assertThat(service.read(SCOPE,"scn_test")).isEqualTo(saved);
    }

    @Test void applyTimelineAllowsUserSelectedExecutionMonthOutsideAllowedMonths() {
        // allowedMonths 는 AUTO_PLACED 전용 제약이다 — USER_SELECTED 는 직접 고른 월이라 적용하지 않는다.
        var saved=addCard(SCOPE,"scn_test",1,input());
        var cardId=saved.cards().getFirst().cardId();
        var move=new TimelineMove(cardId,"USER_SELECTED",
                List.of(YearMonth.of(2027,6)),List.of(YearMonth.of(2026,11)),1);
        var after=service.applyTimeline(SCOPE,"scn_test",2,List.of(move),null);
        assertThat(after.cards().getFirst().executionMonths()).extracting(m->m.month().toString())
                .containsExactly("2027-06");
    }

    @Test void applyTimelineRejectsDuplicateCardIdInMoves() {
        var saved=addCard(SCOPE,"scn_test",1,input());
        var cardId=saved.cards().getFirst().cardId();
        var moveA=new TimelineMove(cardId,"USER_SELECTED",List.of(YearMonth.of(2026,11)),List.of(),1);
        var moveB=new TimelineMove(cardId,"USER_SELECTED",List.of(YearMonth.of(2027,1)),List.of(),1);
        fails(ErrorCode.VALIDATION_ERROR, () -> service.applyTimeline(SCOPE,"scn_test",2,List.of(moveA,moveB),null));
        assertThat(service.read(SCOPE,"scn_test")).isEqualTo(saved);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM simulation.scenario_version",Long.class)).isEqualTo(2);
    }

    // --- REVIEW HIGH-2/3/5, MEDIUM-1/2 fixes ---

    @Test void applyTimelineRejectsDuplicateExecutionMonthsInsteadOfSilentlyMerging() {
        var saved=addCard(SCOPE,"scn_test",1,input());
        var cardId=saved.cards().getFirst().cardId();
        var move=new TimelineMove(cardId,"USER_SELECTED",
                List.of(YearMonth.of(2026,11),YearMonth.of(2026,11)),List.of(),1);
        fails(ErrorCode.INVALID_EXECUTION_MONTHS, () -> service.applyTimeline(SCOPE,"scn_test",2,List.of(move),null));
        assertThat(service.read(SCOPE,"scn_test")).isEqualTo(saved);
    }

    @Test void applyTimelineRejectsOverlappingRuns() {
        var saved=addCard(SCOPE,"scn_test",1,input());
        var cardId=saved.cards().getFirst().cardId();
        // 겹치는 두 시작 월도 "2개 이상" 으로 거부된다 — 겹친 달을 몇 번 셀지 정할 일이 생기지 않는다.
        var move=new TimelineMove(cardId,"USER_SELECTED",
                List.of(YearMonth.of(2026,11),YearMonth.of(2026,12)),List.of(),2);
        fails(ErrorCode.INVALID_EXECUTION_MONTHS, () -> service.applyTimeline(SCOPE,"scn_test",2,List.of(move),null));
        assertThat(service.read(SCOPE,"scn_test")).isEqualTo(saved);
    }

    @Test void applyTimelineAcceptsRunThatContinuesPastTheYear() {
        // BR-047 — 기간 마지막 달(8월) 시작 3달도 저장된다. 기간 밖 부분은 Engine 이 계산하지 않는다.
        var saved=addCard(SCOPE,"scn_test",1,input());
        var cardId=saved.cards().getFirst().cardId();
        var move=new TimelineMove(cardId,"USER_SELECTED",List.of(YearMonth.of(2027,8)),List.of(),3);
        var after=service.applyTimeline(SCOPE,"scn_test",2,List.of(move),null);
        assertThat(after.cards().getFirst().executionMonths()).extracting(m->m.month().toString()).containsExactly("2027-08");
        assertThat(after.cards().getFirst().runDurationMonths()).isEqualTo(3);
    }

    @Test void timelineMoveRejectsInvalidScheduleMode() {
        fails(ErrorCode.VALIDATION_ERROR, () ->
                new TimelineMove("card_x","INVALID",List.of(YearMonth.of(2026,11)),List.of(),1));
    }

    @Test void timelineMoveRejectsNullRunDurationMonths() {
        fails(ErrorCode.VALIDATION_ERROR, () ->
                new TimelineMove("card_x","USER_SELECTED",List.of(YearMonth.of(2026,11)),List.of(),null));
    }

    @Test void applyTimelinePreservesAiSummaryOfCardsNotInMoves() {
        addCard(SCOPE,"scn_test",1,input());
        var withThird=addCard(SCOPE,"scn_test",2,input().toBuilder().title("Second").build());
        var untouchedId=withThird.cards().getFirst().cardId();
        jdbc.update("UPDATE simulation.scenario_card SET ai_impact_summary='kept',ai_summary_status='READY' WHERE public_id=?",untouchedId);
        var touchedId=withThird.cards().get(1).cardId();
        var move=new TimelineMove(touchedId,"USER_SELECTED",List.of(YearMonth.of(2026,11)),List.of(),1);
        service.applyTimeline(SCOPE,"scn_test",3,List.of(move),null);
        var kept=jdbc.queryForObject(
                "SELECT ai_impact_summary FROM simulation.scenario_card WHERE public_id=? ORDER BY scenario_card_id DESC LIMIT 1",
                String.class,untouchedId);
        assertThat(kept).isEqualTo("kept");
    }

    @Test void applyTimelineClearsAiSummaryOnlyForCardsInMoves() {
        var saved=addCard(SCOPE,"scn_test",1,input());
        var cardId=saved.cards().getFirst().cardId();
        jdbc.update("UPDATE simulation.scenario_card SET ai_impact_summary='stale',ai_summary_status='READY' WHERE public_id=?",cardId);
        var move=new TimelineMove(cardId,"USER_SELECTED",List.of(YearMonth.of(2026,11)),List.of(),1);
        var after=service.applyTimeline(SCOPE,"scn_test",2,List.of(move),null);
        assertThat(after.cards().getFirst().aiImpactSummary()).isNull();
        assertThat(after.cards().getFirst().aiSummaryStatus()).isEqualTo("NONE");
    }
}
