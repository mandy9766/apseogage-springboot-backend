package com.ssafy.apseogage.simulation.scenario;

import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.simulation.scenario.application.*;
import com.ssafy.apseogage.simulation.scenario.application.ScenarioStorageService.Scope;
import com.ssafy.apseogage.simulation.scenario.infrastructure.*;
import com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardSnapshotRepository;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;

@Testcontainers
class ScenarioDraftPersistenceTest {
    @Container static final PostgreSQLContainer<?> DB=new PostgreSQLContainer<>("postgres:17.11")
        .withDatabaseName("draft_admission").withInitScript("db/init-test-schema.sql");
    static AnnotationConfigApplicationContext context;
    static ScenarioDraftAdmission admission;
    static ScenarioDraftWorkspace workspace;
    static ScenarioStorageService storage;
    static JdbcTemplate jdbc;
    static final Scope OWN=new Scope(7,77,42),OTHER=new Scope(8,77,42);
    @Configuration @EnableTransactionManagement static class Config {
        @Bean DataSource dataSource(){return new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword());}
        @Bean DataSourceTransactionManager transactionManager(DataSource source){return new DataSourceTransactionManager(source);}
        @Bean Clock clock(){return Clock.fixed(Instant.parse("2026-09-17T03:00:00Z"),ZoneOffset.UTC);}
        @Bean JdbcScenarioRepository scenarios(DataSource s){return new JdbcScenarioRepository(s);}
        @Bean JdbcScenarioVersionRepository versions(DataSource s){return new JdbcScenarioVersionRepository(s);}
        @Bean JdbcCardSnapshotRepository cards(DataSource s){return new JdbcCardSnapshotRepository(s);}
        @Bean JdbcDraftAdmissionRepository receipts(DataSource s){return new JdbcDraftAdmissionRepository(s);}
        @Bean ScenarioStorageService storage(JdbcScenarioRepository s,JdbcScenarioVersionRepository v,JdbcCardSnapshotRepository c,Clock clock){return new ScenarioStorageService(s,v,c,clock);}
        @Bean DraftTwinPort twins(){return new DraftTwinPort(){
            public Basis resolve(Scope s,Long v){return new Basis(s.businessId(),s.storeId(),88,v==null?14:v);}
            public Basis reference(Scope s,long id){return new Basis(s.businessId(),s.storeId(),id,14);}
        };}
        @Bean ScenarioDraftAdmission admission(JdbcDraftAdmissionRepository r,ScenarioStorageService s,DraftTwinPort t,Clock c){return new ScenarioDraftAdmission(r,s,t,c);}
        @Bean ScenarioDraftWorkspace workspace(JdbcDraftAdmissionRepository r,ScenarioStorageService s,DraftTwinPort t){return new ScenarioDraftWorkspace(r,s,t);}
    }
    @BeforeAll static void open(){
        Flyway.configure().dataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword()).schemas("simulation").defaultSchema("simulation")
            .table("flyway_schema_history_simulation").locations("classpath:db/migration").load().migrate();
        context=new AnnotationConfigApplicationContext(Config.class); jdbc=new JdbcTemplate(context.getBean(DataSource.class));
        admission=context.getBean(ScenarioDraftAdmission.class); workspace=context.getBean(ScenarioDraftWorkspace.class);storage=context.getBean(ScenarioStorageService.class);
    }
    @AfterAll static void close(){if(context!=null)context.close();}
    @BeforeEach void reset(){jdbc.execute("TRUNCATE simulation.scenario CASCADE");jdbc.execute("TRUNCATE simulation.scenario_draft_receipt");}
    ScenarioDraftAdmission.Result create(Scope scope,String key){return admission.create(scope,key,new ScenarioDraftAdmission.Request("plan",12,null));}
    @Test void twoSimultaneousKeysCreateOnlyOneDraftAndReceipt() throws Exception {
        var gate=new CountDownLatch(1);var executor=Executors.newFixedThreadPool(2);
        try {
            List<Future<Boolean>> futures=new ArrayList<>();
            for(int i=0;i<2;i++)futures.add(executor.submit(()->{gate.await();try{create(OWN,UUID.randomUUID().toString());return true;}catch(com.ssafy.apseogage.simulation.common.error.BusinessException e){return false;}}));
            gate.countDown();int successes=0;for(var future:futures)if(future.get(20,TimeUnit.SECONDS))successes++;
            assertThat(successes).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM simulation.scenario",Long.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM simulation.scenario_draft_receipt",Long.class)).isEqualTo(1);
        } finally {executor.shutdownNow();}
    }
    @Test void replaySurvivesLimitAndDoesNotResurrectDeletedDraft(){
        String key=UUID.randomUUID().toString();var first=create(OWN,key);
        assertThat(create(OWN,key).created()).isEqualTo(first.created());
        workspace.discard(OWN,first.created().scenarioId());
        assertThat(create(OWN,key).created()).isEqualTo(first.created());
        assertThat(workspace.list(OWN,0,20).content()).isEmpty();
        assertThat(create(OWN,UUID.randomUUID().toString()).created().scenarioId()).isNotEqualTo(first.created().scenarioId());
    }
    @Test void listReadAndDiscardCannotTouchAnotherUsersDraft(){
        var mine=create(OWN,UUID.randomUUID().toString()).created();var theirs=create(OTHER,UUID.randomUUID().toString()).created();
        assertThat(workspace.list(OWN,0,20).content()).extracting(ScenarioStorageService.Summary::scenarioId).containsExactly(mine.scenarioId());
        assertThatThrownBy(()->workspace.read(OWN,theirs.scenarioId())).isInstanceOf(com.ssafy.apseogage.simulation.common.error.BusinessException.class);
        assertThatThrownBy(()->workspace.discard(OWN,theirs.scenarioId())).isInstanceOf(com.ssafy.apseogage.simulation.common.error.BusinessException.class);
        assertThat(workspace.list(OTHER,0,20).content()).hasSize(1);
    }
    @Test void draftCardReadAndMutationRejectAnotherUser(){
        var mine=create(OWN,UUID.randomUUID().toString()).created();
        var source=context.getBean(DataSource.class);
        var service=new com.ssafy.apseogage.simulation.card.application.CardStorageService(
            new JdbcCardSnapshotRepository(source),new JdbcScenarioVersionRepository(source),
            new com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardIdempotencyRepository(source),context.getBean(Clock.class));
        var stranger=new com.ssafy.apseogage.simulation.card.application.CardStorageService.Scope(8,77,42);
        assertThatThrownBy(()->service.read(stranger,mine.scenarioId())).isInstanceOf(com.ssafy.apseogage.simulation.common.error.BusinessException.class);
        assertThatThrownBy(()->service.readVersion(stranger,mine.scenarioId(),1)).isInstanceOf(com.ssafy.apseogage.simulation.common.error.BusinessException.class);
        assertThatThrownBy(()->service.applyTimeline(stranger,mine.scenarioId(),1,List.of(),null)).isInstanceOf(com.ssafy.apseogage.simulation.common.error.BusinessException.class);
    }
    @Test void legacyOwnDraftCanBeReadWithoutCreationReceipt(){
        var legacy=storage.create(OWN,"legacy",new ScenarioStorageService.DraftBasis(77,42,88));
        assertThat(workspace.read(OWN,legacy.scenarioId()).twinVersion()).isEqualTo(14);
    }
    @Test void simultaneousCreateAndCopyLeaveExactlyOneDraft() throws Exception {
        var source=storage.create(OWN,"saved",new ScenarioStorageService.DraftBasis(77,42,88));
        jdbc.update("UPDATE simulation.scenario SET status='SAVED' WHERE public_id=?",source.scenarioId());
        var gate=new CountDownLatch(1);var executor=Executors.newFixedThreadPool(2);
        try {
            var create=executor.submit(()->{gate.await();try{create(OWN,UUID.randomUUID().toString());return true;}catch(com.ssafy.apseogage.simulation.common.error.BusinessException e){return false;}});
            var copy=executor.submit(()->{gate.await();try{workspace.copy(OWN,source.scenarioId(),"copy",false);return true;}catch(com.ssafy.apseogage.simulation.common.error.BusinessException e){return false;}});
            gate.countDown();
            assertThat(List.of(create.get(20,TimeUnit.SECONDS),copy.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder(true,false);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM simulation.scenario WHERE status='DRAFT' AND deleted_at IS NULL",Long.class)).isEqualTo(1);
        } finally {executor.shutdownNow();}
    }
    @Test void savedDeleteIsSoftActiveDeleteFailsAndForeignDeleteIsHidden() {
        var saved=storage.create(OWN,"saved",new ScenarioStorageService.DraftBasis(77,42,88));
        jdbc.update("UPDATE simulation.scenario SET status='SAVED' WHERE public_id=?",saved.scenarioId());
        workspace.discard(OWN,saved.scenarioId());
        assertThat(jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM simulation.scenario WHERE public_id=?",Boolean.class,saved.scenarioId())).isTrue();

        var active=storage.create(OWN,"active",new ScenarioStorageService.DraftBasis(77,42,88));
        jdbc.update("UPDATE simulation.scenario SET status='ACTIVE' WHERE public_id=?",active.scenarioId());
        assertThatThrownBy(()->workspace.discard(OWN,active.scenarioId())).isInstanceOfSatisfying(
            com.ssafy.apseogage.simulation.common.error.BusinessException.class,
            e->assertThat(e.errorCode().name()).isEqualTo("ACTIVE_SCENARIO_NOT_DELETABLE"));
        assertThatThrownBy(()->workspace.discard(OTHER,active.scenarioId())).isInstanceOfSatisfying(
            com.ssafy.apseogage.simulation.common.error.BusinessException.class,
            e->assertThat(e.errorCode().name()).isEqualTo("RESOURCE_NOT_FOUND"));
        assertThat(jdbc.queryForObject("SELECT deleted_at IS NULL FROM simulation.scenario WHERE public_id=?",Boolean.class,active.scenarioId())).isTrue();
    }
    @Test void conditionalDeleteWaitingForCardMutationReportsVersionConflictNotFalse404() throws Exception {
        var draft=storage.create(OWN,"draft",new ScenarioStorageService.DraftBasis(77,42,88));
        var source=context.getBean(DataSource.class);
        var cards=new com.ssafy.apseogage.simulation.card.application.CardStorageService(
            new JdbcCardSnapshotRepository(source),new JdbcScenarioVersionRepository(source),
            new com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardIdempotencyRepository(source),context.getBean(Clock.class));
        var tx=new TransactionTemplate(context.getBean(org.springframework.transaction.PlatformTransactionManager.class));
        var mutated=new CountDownLatch(1);var release=new CountDownLatch(1);var deletePid=new CompletableFuture<Integer>();
        var executor=Executors.newFixedThreadPool(2);
        try {
            var writer=executor.submit(()->tx.executeWithoutResult(ignored->{
                cards.applyTimeline(new com.ssafy.apseogage.simulation.card.application.CardStorageService.Scope(7,77,42),
                    draft.scenarioId(),1,List.of(),null);
                mutated.countDown();
                try{if(!release.await(10,TimeUnit.SECONDS))throw new AssertionError("delete did not wait for lock");}
                catch(InterruptedException e){Thread.currentThread().interrupt();throw new RuntimeException(e);}
            }));
            assertThat(mutated.await(10,TimeUnit.SECONDS)).isTrue();
            var deletion=executor.submit(()->tx.execute(ignored->{
                deletePid.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                workspace.discard(OWN,draft.scenarioId(),1L);return "deleted";
            }));
            int pid=deletePid.get(10,TimeUnit.SECONDS);boolean waiting=false;
            for(int i=0;i<100 && !waiting;i++){
                waiting="Lock".equals(jdbc.queryForObject("SELECT wait_event_type FROM pg_stat_activity WHERE pid=?",String.class,pid));
                if(!waiting)Thread.sleep(25);
            }
            assertThat(waiting).as("conditional delete must overlap the held scenario lock").isTrue();
            release.countDown();writer.get(10,TimeUnit.SECONDS);
            assertThatThrownBy(()->deletion.get(10,TimeUnit.SECONDS)).hasRootCauseInstanceOf(com.ssafy.apseogage.simulation.common.error.BusinessException.class)
                .rootCause().extracting(e->((com.ssafy.apseogage.simulation.common.error.BusinessException)e).errorCode().name()).isEqualTo("VERSION_CONFLICT");
            assertThat(jdbc.queryForObject("SELECT deleted_at IS NULL FROM simulation.scenario WHERE public_id=?",Boolean.class,draft.scenarioId())).isTrue();
        } finally {release.countDown();executor.shutdownNow();}
    }
}
