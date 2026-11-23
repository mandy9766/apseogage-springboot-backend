package com.ssafy.apseogage.simulation.scenario;

import com.ssafy.apseogage.simulation.optimization.infrastructure.JdbcOptimizationRunRepository;
import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.simulation.card.application.CardStorageService;
import com.ssafy.apseogage.simulation.card.domain.*;
import com.ssafy.apseogage.simulation.common.error.*;
import com.ssafy.apseogage.simulation.ai.chat.infrastructure.ChatScenarioResolver;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.*;
import com.ssafy.apseogage.simulation.ai.toolgateway.infrastructure.ScenarioReadTool;
import com.ssafy.apseogage.simulation.ai.toolgateway.infrastructure.SimulationResultReadTool;
import com.ssafy.apseogage.simulation.ai.explanation.infrastructure.ResultExplanationReader;
import tools.jackson.databind.json.JsonMapper;
import com.ssafy.apseogage.simulation.scenario.domain.ScenarioSnapshot;
import com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardIdempotencyRepository;
import com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardSnapshotRepository;
import com.ssafy.apseogage.simulation.scenario.application.ScenarioStorageService;
import com.ssafy.apseogage.simulation.scenario.application.ScenarioStorageService.*;
import com.ssafy.apseogage.simulation.scenario.application.ScenarioStorageService.Scope;
import com.ssafy.apseogage.simulation.scenario.infrastructure.*;
import java.time.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;

/** Exercises real SQL and transactions. Does not claim Gateway/Auth/Twin HTTP integration. */
@Testcontainers
class ScenarioStorageServiceTest {
    @Container static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17.11")
            .withDatabaseName("scenario_crud").withInitScript("db/init-test-schema.sql");
    static AnnotationConfigApplicationContext context;
    static JdbcTemplate jdbc;
    static ScenarioStorageService service;
    static CardStorageService cardService;
    static final Scope SCOPE = new Scope(7,77,42);
    static final DraftBasis BASIS = new DraftBasis(77,42,14);
    static final OffsetDateTime NOW = OffsetDateTime.parse("2026-09-11T12:00:00+09:00");

    @TestConfiguration @EnableTransactionManagement
    static class Config {
        @Bean DataSource dataSource() { return new DriverManagerDataSource(POSTGRES.getJdbcUrl(),POSTGRES.getUsername(),POSTGRES.getPassword()); }
        @Bean DataSourceTransactionManager transactionManager(DataSource source) { return new DataSourceTransactionManager(source); }
        @Bean JdbcCardSnapshotRepository cards(DataSource source) { return new JdbcCardSnapshotRepository(source); }
        @Bean JdbcScenarioVersionRepository versions(DataSource source) { return new JdbcScenarioVersionRepository(source); }
        @Bean JdbcScenarioRepository scenarios(DataSource source) { return new JdbcScenarioRepository(source); }
        @Bean Clock clock() { return Clock.fixed(NOW.toInstant(),ZoneId.of("Asia/Seoul")); }
        @Bean ScenarioStorageService service(JdbcScenarioRepository scenarios,JdbcScenarioVersionRepository versions,JdbcCardSnapshotRepository cards,Clock clock) {
            return new ScenarioStorageService(scenarios,versions,cards,clock);
        }
        @Bean JdbcCardIdempotencyRepository cardIdempotency(DataSource source) { return new JdbcCardIdempotencyRepository(source); }
        @Bean CardStorageService cardService(JdbcCardSnapshotRepository cards,JdbcScenarioVersionRepository versions,
                JdbcCardIdempotencyRepository cardIdempotency,Clock clock) {
            return new CardStorageService(cards,versions,cardIdempotency,clock);
        }
    }
    @BeforeAll static void open() {
        Flyway.configure().dataSource(POSTGRES.getJdbcUrl(),POSTGRES.getUsername(),POSTGRES.getPassword())
                .schemas("simulation").defaultSchema("simulation").table("flyway_schema_history_simulation")
                .locations("classpath:db/migration").load().migrate();
        context = new AnnotationConfigApplicationContext(Config.class);
        jdbc = new JdbcTemplate(context.getBean(DataSource.class));
        service = context.getBean(ScenarioStorageService.class);
        cardService = context.getBean(CardStorageService.class);
    }
    @AfterAll static void close() { if(context != null) context.close(); }
    @BeforeEach void clean() { jdbc.execute("TRUNCATE simulation.scenario CASCADE"); }

    /**
     * CARD-02 멱등 기록(S15P21A308-300 Spec 결정 ⑧)이 붙으면서 {@code add} 가 키·해시를 받는다.
     * 이 클래스는 시나리오 저장을 검증하므로 호출마다 새 키를 줘 재사용 경로를 타지 않게 한다.
     */
    static CardStorageService.Snapshot addCard(CardStorageService.Scope scope,String scenarioId,long expectedVersion,CardSnapshot input) {
        String key=UUID.randomUUID().toString();
        return cardService.add(scope,scenarioId,expectedVersion,input,key,"hash-"+key).snapshot();
    }

    @Test void createsPersistedEmptyDraftWithFixedTwinAndVersionOne() {
        var created = service.create(SCOPE,"  Winter plan  ",BASIS);
        assertThat(created).isNotNull();
        assertThat(created.scenarioId()).startsWith("scn_");
        assertThat(created.name()).isEqualTo("Winter plan");
        assertThat(created.status()).isEqualTo("DRAFT");
        assertThat(created.input().versionNo()).isEqualTo(1);
        assertThat(created.input().baseTwinVersionId()).isEqualTo(14);
        assertThat(created.input().snapshotName()).isEqualTo("Winter plan");
        assertThat(created.input().horizonMonths()).isEqualTo(12);
        assertThat(created.cards()).isEmpty();
        assertThat(created.evaluations()).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM simulation.scenario",Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM simulation.simulation_job",Long.class)).isZero();
        assertThat(service.read(SCOPE,created.scenarioId())).isEqualTo(created);
    }

    @Test void renameCopiesInputsAndKeepsHistoricalNameAndCardIdentity() {
        var original=withCard();
        var renamed=service.rename(SCOPE,original.scenarioId(),2,"New name");
        assertThat(renamed).isNotNull();
        assertThat(renamed.name()).isEqualTo("New name");
        assertThat(renamed.input().versionNo()).isEqualTo(3);
        assertThat(renamed.input().snapshotName()).isEqualTo("New name");
        assertThat(renamed.cards()).isEqualTo(original.cards());
        assertThat(renamed.searchPolicies()).isEqualTo(original.searchPolicies());
        assertThat(renamed.input().operatingPolicy()).isEqualTo(original.input().operatingPolicy());
        assertThat(service.readVersion(SCOPE,original.scenarioId(),2).input()).isEqualTo(original.input());
        var edited=cardService.update(cardScope(),original.scenarioId(),3,renamed.cards().getFirst().cardId(),
                CardPatch.builder().title(CardPatch.Change.of("Changed card")).build());
        assertThat(edited.scenarioVersion()).isEqualTo(4);
        assertThat(service.read(SCOPE,original.scenarioId()).input().snapshotName()).isEqualTo("New name");
        assertThat(service.readVersion(SCOPE,original.scenarioId(),2).cards()).isEqualTo(original.cards());
    }

    @Test void copiesAllInputsWithNewIdsAndIndependentCardEditing() {
        var source=withCard();
        status(source.scenarioId(),"SAVED");
        var original=service.read(SCOPE,source.scenarioId());
        var copy=service.copy(SCOPE,source.scenarioId(),"Copy");
        assertThat(copy).isNotNull();
        assertThat(copy.scenarioId()).isNotEqualTo(source.scenarioId());
        assertThat(copy.sourceScenarioId()).isEqualTo(source.scenarioId());
        assertThat(copy.status()).isEqualTo("DRAFT");
        assertThat(copy.input().versionNo()).isEqualTo(1);
        assertThat(copy.input().baseTwinVersionId()).isEqualTo(14);
        assertThat(copy.input().snapshotName()).isEqualTo("Copy");
        assertThat(copy.input().operatingPolicy()).isEqualTo(original.input().operatingPolicy());
        assertThat(copy.searchPolicies()).isEqualTo(original.searchPolicies());
        assertThat(copy.evaluations()).isEmpty();
        var card=copy.cards().getFirst();
        var oldCard=original.cards().getFirst();
        assertThat(card.cardId()).isNotEqualTo(oldCard.cardId());
        assertThat(card.effects()).extracting(CardEffectSnapshot::effectId)
                .doesNotContainAnyElementsOf(oldCard.effects().stream().map(CardEffectSnapshot::effectId).toList());
        assertThat(card).usingRecursiveComparison().ignoringFields("cardId","effects.effectId").isEqualTo(oldCard);
        var changed=new ArrayList<>(card.effects());
        changed.set(0,changed.getFirst().toBuilder().amount(99000L).build());
        cardService.update(cardScope(),copy.scenarioId(),1,card.cardId(),CardPatch.builder().effects(CardPatch.Change.of(changed)).build());
        assertThat(service.read(SCOPE,source.scenarioId())).isEqualTo(original);
        assertThat(service.readVersion(SCOPE,copy.scenarioId(),1).cards().getFirst().effects().getFirst().amount()).isEqualTo(15000);
        assertThat(service.read(SCOPE,copy.scenarioId()).cards().getFirst().effects().getFirst().amount()).isEqualTo(99000);
    }

    @Test void copiedAutoPlacementKeepsAllowedMonthsAndUnknownLegacyFields() {
        var draft=service.create(SCOPE,"Auto",BASIS);
        var auto=input().toBuilder().scheduleMode("AUTO_PLACED").runDurationMonths(2).executionMonths(List.of())
                .allowedMonths(List.of(new CardSnapshot.AllowedMonth(YearMonth.of(2026,10),NOW),new CardSnapshot.AllowedMonth(YearMonth.of(2026,12),NOW))).build();
        addCard(cardScope(),draft.scenarioId(),1,auto);
        jdbc.update("UPDATE simulation.scenario_card_effect SET effect_role=NULL,enabled=NULL,rate_basis=NULL,period_anchor=NULL");
        jdbc.update("UPDATE simulation.scenario_version SET snapshot_name=NULL,horizon_months=NULL");
        status(draft.scenarioId(),"ACTIVE");
        var original=service.read(SCOPE,draft.scenarioId());
        var copy=service.copy(SCOPE,draft.scenarioId(),"Auto copy");
        assertThat(copy).isNotNull();
        assertThat(copy.input().horizonMonths()).isNull();
        assertThat(copy.cards().getFirst().allowedMonths()).isEqualTo(original.cards().getFirst().allowedMonths());
        assertThat(copy.cards().getFirst().executionMonths()).isEmpty();
        assertThat(copy.cards().getFirst().effects().getFirst().enabled()).isNull();
        assertThat(copy.cards().getFirst().effects().getFirst().effectRole()).isNull();
        assertThat(service.read(SCOPE,draft.scenarioId())).isEqualTo(original);
    }

    @Test void rejectsInvalidNamesMissingTwinAndForeignTwinBeforeInsert() {
        for(String name : List.of("", "   ", "가".repeat(41))) fails("VALIDATION_ERROR",()->service.create(SCOPE,name,BASIS));
        fails("VALIDATION_ERROR",()->service.create(SCOPE,null,BASIS));
        fails("TWIN_NOT_READY",()->service.create(SCOPE,"Plan",null));
        fails("TWIN_NOT_READY",()->service.create(SCOPE,"Plan",new DraftBasis(77,42,0)));
        fails("RESOURCE_NOT_FOUND",()->service.create(SCOPE,"Plan",new DraftBasis(78,42,14)));
        fails("RESOURCE_NOT_FOUND",()->service.create(SCOPE,"Plan",new DraftBasis(77,43,14)));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM simulation.scenario",Long.class)).isZero();
        assertThat(service.create(SCOPE,"😀".repeat(40),BASIS).name()).isEqualTo("😀".repeat(40));
    }

    @Test void wrongBusinessAndStoreHideEveryOperation() {
        var draft=service.create(SCOPE,"Scope",BASIS);
        for(var wrong : List.of(new Scope(7,78,42),new Scope(7,77,43))) {
            fails("RESOURCE_NOT_FOUND",()->service.read(wrong,draft.scenarioId()));
            fails("RESOURCE_NOT_FOUND",()->service.readVersion(wrong,draft.scenarioId(),1));
            fails("RESOURCE_NOT_FOUND",()->service.rename(wrong,draft.scenarioId(),1,"Other"));
            fails("RESOURCE_NOT_FOUND",()->service.copy(wrong,draft.scenarioId(),"Other"));
            fails("RESOURCE_NOT_FOUND",()->service.delete(wrong,draft.scenarioId()));
        }
        assertThat(service.read(SCOPE,draft.scenarioId())).isEqualTo(draft);
    }

    @Test void rejectsStaleRenameInvalidNamesAndUnsupportedSourceStates() {
        var draft=service.create(SCOPE,"State",BASIS);
        fails("VERSION_CONFLICT",()->service.rename(SCOPE,draft.scenarioId(),99,"Other"));
        fails("VALIDATION_ERROR",()->service.rename(SCOPE,draft.scenarioId(),1," "));
        fails("VALIDATION_ERROR",()->service.copy(SCOPE,draft.scenarioId(),"Other"));
        for(String state : List.of("SAVED","ACTIVE","ARCHIVED")) {
            status(draft.scenarioId(),state);
            fails("VALIDATION_ERROR",()->service.rename(SCOPE,draft.scenarioId(),1,"Other"));
        }
        fails("ARCHIVED_COPY_NOT_ALLOWED",()->service.copy(SCOPE,draft.scenarioId(),"Other"));
        assertThat(service.read(SCOPE,draft.scenarioId()).input().versionNo()).isEqualTo(1);
    }

    @Test void activeDeletionIsRejected() {
        var draft=service.create(SCOPE,"Active",BASIS);
        status(draft.scenarioId(),"ACTIVE");
        fails("ACTIVE_SCENARIO_NOT_DELETABLE",()->service.delete(SCOPE,draft.scenarioId()));
        assertThat(service.read(SCOPE,draft.scenarioId()).status()).isEqualTo("ACTIVE");
    }

    @Test void deletionHidesPlanAndCardsButPreservesSnapshots() {
        var draft=withCard();
        var resolver=new ChatScenarioResolver(JdbcClient.create(context.getBean(DataSource.class)));
        assertThat(resolver.resolve(77,42,draft.scenarioId())).isPresent();
        var before=jdbc.queryForList("SELECT to_jsonb(v)::text FROM simulation.scenario_version v ORDER BY scenario_version_id",String.class);
        service.delete(SCOPE,draft.scenarioId());
        fails("RESOURCE_NOT_FOUND",()->service.read(SCOPE,draft.scenarioId()));
        fails("RESOURCE_NOT_FOUND",()->service.readVersion(SCOPE,draft.scenarioId(),1));
        fails("RESOURCE_NOT_FOUND",()->cardService.read(cardScope(),draft.scenarioId()));
        fails("RESOURCE_NOT_FOUND",()->addCard(cardScope(),draft.scenarioId(),2,input()));
        fails("RESOURCE_NOT_FOUND",()->service.delete(SCOPE,draft.scenarioId()));
        assertThat(resolver.resolve(77,42,draft.scenarioId())).isEmpty();
        assertThat(jdbc.queryForList("SELECT to_jsonb(v)::text FROM simulation.scenario_version v ORDER BY scenario_version_id",String.class)).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM simulation.scenario_card",Long.class)).isEqualTo(1);
    }

    @Test void listPaginatesWithinScopeAndExcludesArchivedAndDeleted() {
        var first=service.create(SCOPE,"First",BASIS);
        var second=service.create(SCOPE,"Second",BASIS);
        var third=service.create(SCOPE,"Third",BASIS);
        var archived=service.create(SCOPE,"Archived",BASIS); status(archived.scenarioId(),"ARCHIVED");
        var deleted=service.create(SCOPE,"Deleted",BASIS); service.delete(SCOPE,deleted.scenarioId());
        service.create(new Scope(7,78,42),"Other business",new DraftBasis(78,42,14));
        service.create(new Scope(7,77,43),"Other store",new DraftBasis(77,43,14));
        var page=service.list(SCOPE,null,0,2);
        assertThat(page).isNotNull();
        assertThat(page.total()).isEqualTo(3);
        assertThat(page.content()).extracting(Summary::scenarioId).containsExactly(third.scenarioId(),second.scenarioId());
        assertThat(service.list(SCOPE,null,1,2).content()).extracting(Summary::scenarioId).containsExactly(first.scenarioId());
        assertThat(service.list(SCOPE,"ARCHIVED",0,2).content()).extracting(Summary::scenarioId).containsExactly(archived.scenarioId());
        assertThat(service.list(SCOPE,null,2,2).total()).isEqualTo(3);
        assertThat(service.list(SCOPE,null,2,2).content()).isEmpty();
        fails("VALIDATION_ERROR",()->service.list(SCOPE,"unknown",0,2));
        fails("VALIDATION_ERROR",()->service.list(SCOPE,null,-1,2));
        fails("VALIDATION_ERROR",()->service.list(SCOPE,null,0,0));
    }

    @Test void twoEditorsUsingSameVersionHaveExactlyOneWinner() throws Exception {
        var draft=service.create(SCOPE,"Concurrent",BASIS);
        var barrier=new CyclicBarrier(2);
        try(var executor=Executors.newFixedThreadPool(2)) {
            Callable<String> rename=()->{ barrier.await(10,TimeUnit.SECONDS);
                try { service.rename(SCOPE,draft.scenarioId(),1,"Changed"); return "OK"; }
                catch(BusinessException ex) { return ex.errorCode().name(); }
            };
            var a=executor.submit(rename); var b=executor.submit(rename);
            assertThat(List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder("OK","VERSION_CONFLICT");
        }
        assertThat(service.read(SCOPE,draft.scenarioId()).input().versionNo()).isEqualTo(2);
    }

    @Test void copyingAndDeletingDoNotRewriteSavedResultOrEvaluation() throws Exception {
        try(var connection=context.getBean(DataSource.class).getConnection()) {
            ScriptUtils.executeSqlScript(connection,new ClassPathResource("db/scenario-storage-result-fixture.sql"));
        }
        jdbc.update("UPDATE simulation.scenario SET current_version_id=1 WHERE scenario_id=1");
        jdbc.update("""
            INSERT INTO simulation.scenario_evaluation(scenario_id,scenario_version_id,simulation_run_id,simulation_result_id,twin_version_id,
                evaluation_type,trigger_type,is_current,evaluated_at,created_at,public_id,is_stale)
            VALUES(1,1,1,1,14,'SAVED','USER_REQUESTED',true,now(),now(),'eval_saved',false)
            """);
        // Fixture uses explicit IDs; advance sequences only inside this disposable test database.
        for(var table : List.of("scenario","scenario_version","scenario_card")) {
            jdbc.execute("SELECT setval(pg_get_serial_sequence('simulation."+table+"','"+table+"_id'),100)");
        }
        jdbc.execute("SELECT setval(pg_get_serial_sequence('simulation.scenario_card_effect','card_effect_id'),100)");
        String result=jdbc.queryForObject("SELECT to_jsonb(r)::text FROM simulation.simulation_result r WHERE simulation_result_id=1",String.class);
        String evaluation=jdbc.queryForObject("SELECT to_jsonb(e)::text FROM simulation.scenario_evaluation e",String.class);
        assertThat(service.read(SCOPE,"scn_storage").evaluations()).hasSize(1);
        var client=JdbcClient.create(context.getBean(DataSource.class));
        var scenarioTool=new ScenarioReadTool(client);
        var resultTool=new SimulationResultReadTool(client,org.mockito.Mockito.mock(com.ssafy.apseogage.simulation.card.application.CurrentTwinPlanRecompute.class));
        var ai=new AiRequestContext(7,77,42,1L,new ToolBasis(140,1L),false,null);
        var explanation=new ResultExplanationReader(client,JsonMapper.builder().build(),new JdbcOptimizationRunRepository(context.getBean(DataSource.class)));
        var originalFacts=explanation.find(77,42,"res_storage");
        assertThat(originalFacts).isPresent();
        assertThat(scenarioTool.read(ai,Map.of())).isNotEmpty();
        assertThat(resultTool.read(ai,Map.of())).isNotEmpty();
        var copy=service.copy(SCOPE,"scn_storage","Legacy copy");
        assertThat(copy).isNotNull();
        assertThat(copy.evaluations()).isEmpty();
        service.delete(SCOPE,"scn_storage");
        assertThat(scenarioTool.read(ai,Map.of())).isEmpty();
        assertThat(resultTool.read(ai,Map.of())).isEmpty();
        assertThat(explanation.find(77,42,"res_storage")).isEqualTo(originalFacts);
        assertThat(explanation.find(78,42,"res_storage")).isEmpty();
        assertThat(jdbc.queryForObject("SELECT to_jsonb(r)::text FROM simulation.simulation_result r WHERE simulation_result_id=1",String.class)).isEqualTo(result);
        assertThat(jdbc.queryForObject("SELECT to_jsonb(e)::text FROM simulation.scenario_evaluation e",String.class)).isEqualTo(evaluation);
        assertThat(service.read(SCOPE,copy.scenarioId()).cards()).hasSize(1);
    }

    @Test void omittedCopyNameTruncatesByUnicodeCodePointAndRejectsExplicitBlank() {
        var draft=service.create(SCOPE,"😀".repeat(40),BASIS); status(draft.scenarioId(),"SAVED");
        fails("VALIDATION_ERROR",()->service.copy(SCOPE,draft.scenarioId()," "));
        assertThat(service.copy(SCOPE,draft.scenarioId(),null).name()).isEqualTo("😀".repeat(36)+" 복사본");
    }

    @Test void copiesPolicyReferencesToNewCardsWithoutRewritingNotesOrNumbers() {
        var source=withCard();
        String oldId=source.cards().getFirst().cardId();
        jdbc.update("""
            UPDATE simulation.search_policy SET fixed_conditions=CAST(? AS jsonb),searchable_variables=CAST(? AS jsonb)
            """, "{\"fixedCardIds\":[\""+oldId+"\"],\"memo\":\""+oldId+"\",\"searchableSchedules\":[{\"cardId\":\""+oldId+"\",\"allowedMonths\":[\"2026-10\"]}]}",
            "[{\"cardId\":\""+oldId+"\",\"field\":\"effects.0.value\",\"min\":500000.1234567890123456789,\"max\":900000,\"step\":100000}]");
        status(source.scenarioId(),"SAVED");
        var oldPolicy=service.read(SCOPE,source.scenarioId()).searchPolicies();
        var copy=service.copy(SCOPE,source.scenarioId(),"Linked copy");
        String newId=copy.cards().getFirst().cardId();
        var policy=copy.searchPolicies().getFirst();
        var json=JsonMapper.builder().build();
        assertThat(json.readTree(policy.fixedConditions()).path("fixedCardIds").get(0).asText()).isEqualTo(newId);
        assertThat(json.readTree(policy.fixedConditions()).path("searchableSchedules").get(0).path("cardId").asText()).isEqualTo(newId);
        assertThat(json.readTree(policy.fixedConditions()).path("memo").asText()).isEqualTo(oldId);
        assertThat(json.readTree(policy.searchableVariables()).get(0).path("cardId").asText()).isEqualTo(newId);
        assertThat(policy.searchableVariables()).contains("500000.1234567890123456789");
        assertThat(service.read(SCOPE,source.scenarioId()).searchPolicies()).isEqualTo(oldPolicy);
    }

    @Test void editingLegacyDraftCapturesKnownCurrentNameOnlyInNewVersion() {
        var draft=service.create(SCOPE,"Legacy name",BASIS);
        jdbc.update("UPDATE simulation.scenario_version SET snapshot_name=NULL,horizon_months=NULL");
        addCard(cardScope(),draft.scenarioId(),1,input());
        assertThat(service.read(SCOPE,draft.scenarioId()).input().snapshotName()).isEqualTo("Legacy name");
        service.rename(SCOPE,draft.scenarioId(),2,"Renamed");
        assertThat(service.readVersion(SCOPE,draft.scenarioId(),1).input().snapshotName()).isNull();
        assertThat(service.readVersion(SCOPE,draft.scenarioId(),2).input().snapshotName()).isEqualTo("Legacy name");
        assertThat(service.readVersion(SCOPE,draft.scenarioId(),2).input().horizonMonths()).isNull();
    }

    @Test void failedCopyRollsBackNewScenarioVersionAndCards() {
        var source=withCard(); status(source.scenarioId(),"SAVED");
        jdbc.execute("""
            CREATE FUNCTION simulation.reject_copy() RETURNS trigger LANGUAGE plpgsql AS $$
            BEGIN IF EXISTS (SELECT 1 FROM simulation.scenario WHERE source_scenario_id IS NOT NULL AND current_version_id IS NULL)
                THEN RAISE EXCEPTION 'copy write rejected'; END IF; RETURN NEW; END; $$
            """);
        jdbc.execute("CREATE TRIGGER reject_copy BEFORE INSERT ON simulation.scenario_card FOR EACH ROW EXECUTE FUNCTION simulation.reject_copy()");
        try {
            assertThatThrownBy(()->service.copy(SCOPE,source.scenarioId(),"Copy")).isInstanceOf(org.springframework.dao.DataAccessException.class);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM simulation.scenario",Long.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM simulation.scenario_version",Long.class)).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM simulation.scenario_card",Long.class)).isEqualTo(1);
        } finally {
            jdbc.execute("DROP TRIGGER reject_copy ON simulation.scenario_card");
            jdbc.execute("DROP FUNCTION simulation.reject_copy()");
        }
    }

    private ScenarioSnapshot withCard() {
        var draft=service.create(SCOPE,"Original",BASIS);
        addCard(cardScope(),draft.scenarioId(),1,input());
        jdbc.update("""
            UPDATE simulation.scenario_version SET operating_policy='{"profileType":"MAX_REVENUE","reserveRatio":null,
              "basis":"BASELINE_REVENUE","targetMetric":"MONTH_END_CASH_BALANCE","policyVersion":"V6_20260908"}'
            WHERE scenario_version_id=(SELECT current_version_id FROM simulation.scenario WHERE public_id=?)
            """,draft.scenarioId());
        jdbc.update("""
            INSERT INTO simulation.search_policy(scenario_version_id,fixed_conditions,searchable_variables,preferences,excluded_options,
              financial_constraints,max_candidates,max_retries,created_at,reserve_policy_type,reserve_floor,reserve_basis)
            SELECT current_version_id,'{"keep":"original"}','{}','{}','[]','{"loan":false}',100,2,now(),'PROFILE',300000,'original'
            FROM simulation.scenario WHERE public_id=?
            """,draft.scenarioId());
        return service.read(SCOPE,draft.scenarioId());
    }
    private static CardStorageService.Scope cardScope() { return new CardStorageService.Scope(7,77,42); }
    private void status(String id,String value) { jdbc.update("UPDATE simulation.scenario SET status=? WHERE public_id=?",value,id); }
    private void fails(String code,org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action).isInstanceOfSatisfying(BusinessException.class,ex->assertThat(ex.errorCode().name()).isEqualTo(code));
    }
    private static CardSnapshot input() {
        var direct=CardEffectSnapshot.builder().name("Cost").direction("OUT").effectType("ONE_TIME").inputMode("DIRECT")
                .valueType("AMOUNT").unit("AMOUNT").amount(15000L).recurrence("NONE").startOffsetMonth(0).durationMonths(1)
                .displayOrder(0).effectSource("USER").userConfirmed(true).periodAnchor("EACH_EXECUTION").effectRole("DIRECT")
                .enabled(true).valueDirection("INCREASE").valueOperation("DELTA").scopeType("STORE").changeCause("COST_CHANGE").build();
        var butterfly=direct.toBuilder().name("Cost rate").effectType("COST_RATE").valueType("RATE").unit("RATE").amount(null)
                .rate(new BigDecimal("0.10")).effectRole("BUTTERFLY").enabled(false).displayOrder(1)
                .rateBasis("BASELINE_OPERATING_EXPENSE").periodAnchor("FIRST_EXECUTION").durationMonths(3).build();
        return CardSnapshot.builder().kind("DECISION").actionType("ADVERTISING").title("Campaign").source("USER_INPUT")
                .enabled(true).userConfirmed(true).scheduleMode("USER_SELECTED").creationMethod("DIRECT").runDurationMonths(1)
                .effects(List.of(direct,butterfly)).executionMonths(List.of(
                    new CardSnapshot.ExecutionMonth(YearMonth.of(2026,10),"USER_SELECTED",true,NOW,"chosen",0,NOW),
                    new CardSnapshot.ExecutionMonth(YearMonth.of(2026,12),"USER_SELECTED",true,NOW,"again",1,NOW))).build();
    }
}
