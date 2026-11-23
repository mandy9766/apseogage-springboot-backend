package com.ssafy.apseogage.simulation.scenario;

import static org.assertj.core.api.Assertions.*;

import com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardSnapshotRepository;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.scenario.application.*;
import com.ssafy.apseogage.simulation.scenario.application.ScenarioStorageService.*;
import com.ssafy.apseogage.simulation.scenario.application.ScenarioStorageService.Scope;
import com.ssafy.apseogage.simulation.scenario.domain.ScenarioSnapshot;
import com.ssafy.apseogage.simulation.scenario.infrastructure.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;

/** Real PostgreSQL lifecycle/transaction tests; no Gateway/Auth/Twin integration claim. */
@Testcontainers
class ScenarioLifecycleServiceTest {
    @Container static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17.11")
            .withDatabaseName("scenario_lifecycle").withInitScript("db/init-test-schema.sql");
    static final Scope SCOPE = new Scope(7,77,42);
    static final OffsetDateTime NOW = OffsetDateTime.parse("2026-09-14T12:00:00+09:00");
    static AnnotationConfigApplicationContext context;
    static JdbcTemplate jdbc;
    static ScenarioStorageService storage;
    static ScenarioLifecycleService lifecycle;
    static ScenarioDraftWorkspace workspace;

    @TestConfiguration @EnableTransactionManagement
    static class Config {
        @Bean DataSource dataSource() { return new DriverManagerDataSource(POSTGRES.getJdbcUrl(),POSTGRES.getUsername(),POSTGRES.getPassword()); }
        @Bean DataSourceTransactionManager transactionManager(DataSource source) { return new DataSourceTransactionManager(source); }
        @Bean JdbcCardSnapshotRepository cards(DataSource source) { return new JdbcCardSnapshotRepository(source); }
        @Bean JdbcScenarioVersionRepository versions(DataSource source) { return new JdbcScenarioVersionRepository(source); }
        @Bean JdbcScenarioRepository scenarios(DataSource source) { return new JdbcScenarioRepository(source); }
        @Bean Clock clock() { return Clock.fixed(NOW.toInstant(),ZoneId.of("Asia/Seoul")); }
        @Bean ScenarioStorageService storage(JdbcScenarioRepository scenarios,JdbcScenarioVersionRepository versions,JdbcCardSnapshotRepository cards,Clock clock) {
            return new ScenarioStorageService(scenarios,versions,cards,clock);
        }
        @Bean JdbcScenarioLifecycleRepository lifecycleRepository(DataSource source) { return new JdbcScenarioLifecycleRepository(source); }
        @Bean JdbcDraftAdmissionRepository draftAdmissionRepository(DataSource source) { return new JdbcDraftAdmissionRepository(source); }
        @Bean DraftTwinPort draftTwins() { return new DraftTwinPort() {
            public Basis resolve(Scope scope,Long version) { return null; }
            public Basis reference(Scope scope,long versionId) { return null; }
        }; }
        @Bean ScenarioDraftWorkspace workspace(JdbcDraftAdmissionRepository repository,ScenarioStorageService storage,DraftTwinPort twins) {
            return new ScenarioDraftWorkspace(repository,storage,twins);
        }
        @Bean ScenarioLifecycleService lifecycle(JdbcScenarioLifecycleRepository lifecycle,JdbcScenarioVersionRepository versions,ScenarioStorageService storage,Clock clock) {
            return new ScenarioLifecycleService(lifecycle,versions,storage,clock);
        }
    }

    @BeforeAll static void open() {
        Flyway.configure().dataSource(POSTGRES.getJdbcUrl(),POSTGRES.getUsername(),POSTGRES.getPassword())
                .schemas("simulation").defaultSchema("simulation").table("flyway_schema_history_simulation")
                .locations("classpath:db/migration").load().migrate();
        context = new AnnotationConfigApplicationContext(Config.class);
        jdbc = new JdbcTemplate(context.getBean(DataSource.class));
        storage = context.getBean(ScenarioStorageService.class);
        lifecycle = context.getBean(ScenarioLifecycleService.class);
        workspace = context.getBean(ScenarioDraftWorkspace.class);
    }
    @AfterAll static void close() { if(context != null) context.close(); }
    @BeforeEach void fixture() throws Exception {
        jdbc.execute("TRUNCATE simulation.scenario, simulation.simulation_job RESTART IDENTITY CASCADE");
        try (var connection = context.getBean(DataSource.class).getConnection()) {
            ScriptUtils.executeSqlScript(connection,new ClassPathResource("db/scenario-storage-result-fixture.sql"));
        }
        jdbc.update("UPDATE simulation.scenario SET status='DRAFT',current_version_id=1");
        jdbc.update("UPDATE simulation.simulation_run SET completed_at=?",NOW.minusMinutes(2));
        // The shared fixture uses explicit IDs. Subsequent real inserts must get different IDs.
        for (String table : List.of("scenario","scenario_version","simulation_job","simulation_run","simulation_result")) {
            jdbc.execute("SELECT setval(pg_get_serial_sequence('simulation."+table+"', '"+
                    (table.equals("scenario_version")?"scenario_version_id":table+"_id")+"'),1)");
        }
        jdbc.execute("SELECT setval(pg_get_serial_sequence('simulation.scenario_card','scenario_card_id'),1)");
        jdbc.execute("SELECT setval(pg_get_serial_sequence('simulation.scenario_card_effect','card_effect_id'),1)");
    }

    @Test void publicSavePersistsDistinctImmutableSnapshotAndKeepsCalculatedVersion() throws Exception {
        var type=Class.forName("com.ssafy.apseogage.simulation.scenario.application.PublicScenarioLifecycle");
        var repositoryType=Class.forName("com.ssafy.apseogage.simulation.scenario.infrastructure.JdbcPublicScenarioSnapshotRepository");
        var repository=repositoryType.getConstructor(DataSource.class).newInstance(context.getBean(DataSource.class));
        var service=type.getConstructor(ScenarioLifecycleService.class,JdbcScenarioVersionRepository.class,repositoryType).newInstance(lifecycle,context.getBean(JdbcScenarioVersionRepository.class),repository);
        var transaction=new TransactionTemplate(context.getBean(DataSourceTransactionManager.class));
        @SuppressWarnings("unchecked")
        Map<String,Object> receipt=transaction.execute(status->{try {
            return (Map<String,Object>)type.getMethod("save",Scope.class,String.class,long.class,String.class,String.class).invoke(service,SCOPE,"scn_storage",1L,"Saved","res_storage");
        }catch(Exception ex){throw new RuntimeException(ex);}});
        assertThat(receipt.get("scenarioVersion")).isEqualTo(1L);
        assertThat(receipt.get("snapshotId").toString()).startsWith("snp_");
        assertThat(receipt.get("snapshotId")).isNotEqualTo(storage.read(SCOPE,"scn_storage").evaluations().getFirst().evaluationId());
        String persisted=jdbc.queryForObject("SELECT public_id FROM simulation.scenario_saved_snapshot",String.class);
        assertThat(persisted).isEqualTo(receipt.get("snapshotId"));
        assertThat(jdbc.queryForObject("SELECT public_id FROM simulation.scenario_saved_snapshot",String.class)).isEqualTo(persisted);
        assertThat(count("scenario_version")).isEqualTo(1);
    }
    @Test void savePinsCalculatedVersionAndKeepsInputResultAndAssumptionsUnchanged() {
        var before=storage.read(SCOPE,"scn_storage");
        var result=resultJson();
        var run=runJson();
        var saved=lifecycle.save(SCOPE,"scn_storage",1,"  Saved title  ","res_storage");
        assertThat(saved.scenario().status()).isEqualTo("SAVED");
        assertThat(saved.scenario().name()).isEqualTo("Saved title");
        assertThat(saved.scenario().input()).isEqualTo(before.input());
        assertThat(saved.scenario().cards()).isEqualTo(before.cards());
        assertThat(saved.resultId()).isEqualTo("res_storage");
        assertThat(saved.evaluationId()).startsWith("eval_");
        assertThat(saved.savedAt()).isEqualTo(NOW);
        var evaluation=saved.scenario().evaluations().getFirst();
        assertThat(evaluation.versionNo()).isEqualTo(1);
        assertThat(evaluation.twinVersionId()).isEqualTo(14);
        assertThat(evaluation.evaluationType()).isEqualTo("SAVED_SNAPSHOT");
        assertThat(evaluation.triggerType()).isEqualTo("USER");
        assertThat(evaluation.current()).isTrue();
        assertThat(evaluation.latestTwinVersionId()).isNull();
        assertThat(evaluation.evaluatedAt()).isEqualTo(NOW.minusMinutes(2));
        assertThat(resultJson()).isEqualTo(result);
        assertThat(runJson()).isEqualTo(run);
        assertThat(count("scenario_version")).isEqualTo(1);
        assertThat(count("simulation_job")).isEqualTo(1);
        fails("VALIDATION_ERROR",()->lifecycle.save(SCOPE,"scn_storage",1,"Again","res_storage"));
        assertThat(count("scenario_evaluation")).isEqualTo(1);
        fails("VALIDATION_ERROR",()->storage.rename(SCOPE,"scn_storage",1,"Editing saved"));
        var copy=storage.copy(SCOPE,"scn_storage","Independent draft");
        assertThat(copy.status()).isEqualTo("DRAFT");
        assertThat(copy.evaluations()).isEmpty();
        assertThat(storage.read(SCOPE,"scn_storage").status()).isEqualTo("SAVED");
    }

    @ParameterizedTest @ValueSource(strings={"PREVIEW","FAILED_RUN","FAILED_JOB","RUNNING_JOB","OTHER_SCOPE","OTHER_STORE","OTHER_SCENARIO","NO_SCENARIO_VERSION","OLD_VERSION","OTHER_TWIN","NO_COMPLETION"})
    void rejectsResultsThatCannotRepresentTheCurrentFinalInput(String mismatch) {
        String code="RESULT_NOT_FOUND";
        switch(mismatch) {
            case "PREVIEW" -> { jdbc.update("UPDATE simulation.simulation_run SET result_type='PREVIEW'"); code="PREVIEW_RESULT_NOT_SAVABLE"; }
            case "FAILED_RUN" -> jdbc.update("UPDATE simulation.simulation_run SET status='FAILED'");
            case "FAILED_JOB" -> jdbc.update("UPDATE simulation.simulation_job SET status='FAILED'");
            case "RUNNING_JOB" -> jdbc.update("UPDATE simulation.simulation_job SET status='RUNNING'");
            case "OTHER_SCOPE" -> jdbc.update("UPDATE simulation.simulation_job SET business_id=78");
            case "OTHER_STORE" -> jdbc.update("UPDATE simulation.simulation_job SET store_id=43");
            case "OTHER_TWIN" -> jdbc.update("UPDATE simulation.simulation_run SET twin_version_id=15");
            case "NO_COMPLETION" -> jdbc.update("UPDATE simulation.simulation_run SET completed_at=NULL");
            case "NO_SCENARIO_VERSION" -> jdbc.update("UPDATE simulation.simulation_run SET scenario_version_id=NULL");
            case "OLD_VERSION" -> storage.rename(SCOPE,"scn_storage",1,"New input");
            case "OTHER_SCENARIO" -> {
                var other=storage.create(SCOPE,"Other",new DraftBasis(77,42,14));
                jdbc.update("UPDATE simulation.simulation_run SET scenario_version_id=(SELECT current_version_id FROM simulation.scenario WHERE public_id=?)",other.scenarioId());
            }
        }
        long version=storage.read(SCOPE,"scn_storage").input().versionNo();
        fails(code,()->lifecycle.save(SCOPE,"scn_storage",version,"Saved","res_storage"));
        assertThat(storage.read(SCOPE,"scn_storage").status()).isEqualTo("DRAFT");
        assertThat(count("scenario_evaluation")).isZero();
    }

    /**
     * BE-039 §핵심설계 7 (OQ-047 ⑤, 리뷰 M-1) — finalResult() 완화 회귀. REEVALUATED 는 정의상
     * 저장 당시보다 더 최신(다른) Twin 으로 돌기 때문에 Twin 동일성 검사를 받지 않아야 하고,
     * PREVIEW 거부·Ownership 검증은 FINAL 과 똑같이 유지돼야 한다.
     */
    @Test void reevaluatedResultIsAcceptedWithDifferentTwinButPreviewAndOwnershipStillRejected() {
        jdbc.update("UPDATE simulation.simulation_run SET result_type='REEVALUATED', twin_version_id=15");
        var saved=lifecycle.save(SCOPE,"scn_storage",1,"Saved","res_storage");
        assertThat(saved.scenario().status()).isEqualTo("SAVED");
    }

    @Test void reevaluatedResultStillRejectsPreviewAndOtherOwnership() {
        jdbc.update("UPDATE simulation.simulation_run SET result_type='PREVIEW', twin_version_id=15");
        fails("PREVIEW_RESULT_NOT_SAVABLE",()->lifecycle.save(SCOPE,"scn_storage",1,"Saved","res_storage"));

        jdbc.update("UPDATE simulation.simulation_run SET result_type='REEVALUATED', twin_version_id=15");
        jdbc.update("UPDATE simulation.simulation_job SET business_id=78");
        fails("RESULT_NOT_FOUND",()->lifecycle.save(SCOPE,"scn_storage",1,"Saved","res_storage"));
        assertThat(storage.read(SCOPE,"scn_storage").status()).isEqualTo("DRAFT");
        assertThat(count("scenario_evaluation")).isZero();
    }

    @Test void validatesScopeVersionAndNameBeforeAnyWrite() {
        fails("VERSION_CONFLICT",()->lifecycle.save(SCOPE,"scn_storage",2,"Saved","res_storage"));
        fails("VALIDATION_ERROR",()->lifecycle.save(SCOPE,"scn_storage",1,"😀".repeat(41),"res_storage"));
        fails("VALIDATION_ERROR",()->lifecycle.save(SCOPE,"scn_storage",1," ","res_storage"));
        fails("RESULT_NOT_FOUND",()->lifecycle.save(SCOPE,"scn_storage",1,"Saved","missing"));
        for (var scope : List.of(new Scope(7,78,42),new Scope(7,77,43))) {
            fails("RESOURCE_NOT_FOUND",()->lifecycle.save(scope,"scn_storage",1,"Saved","res_storage"));
            fails("RESOURCE_NOT_FOUND",()->lifecycle.activate(scope,"scn_storage"));
            fails("RESOURCE_NOT_FOUND",()->lifecycle.archive(scope,"scn_storage"));
        }
        storage.delete(SCOPE,"scn_storage");
        fails("RESOURCE_NOT_FOUND",()->lifecycle.save(SCOPE,"scn_storage",1,"Saved","res_storage"));
        fails("RESOURCE_NOT_FOUND",()->lifecycle.activate(SCOPE,"scn_storage"));
        fails("RESOURCE_NOT_FOUND",()->lifecycle.archive(SCOPE,"scn_storage"));
        assertThat(count("scenario_evaluation")).isZero();
    }

    @Test void activationReplacesBusinessActiveAcrossStoresAndArchivePreservesHistory() {
        lifecycle.save(SCOPE,"scn_storage",1,"Saved","res_storage");
        var first=lifecycle.activate(SCOPE,"scn_storage");
        assertThat(first.deactivatedScenarioId()).isNull();
        assertThat(first.activatedAt()).isEqualTo(NOW);
        assertThat(first.scenario().status()).isEqualTo("ACTIVE");
        var history=first.scenario().evaluations();
        var anotherScope=new Scope(7,77,43);
        var another=savedFixture(anotherScope);
        var otherBusiness=savedFixture(new Scope(8,78,44));
        lifecycle.activate(new Scope(8,78,44),otherBusiness);
        var replacement=lifecycle.activate(anotherScope,another);
        assertThat(replacement.deactivatedScenarioId()).isEqualTo("scn_storage");
        assertThat(storage.read(SCOPE,"scn_storage").status()).isEqualTo("SAVED");
        assertThat(storage.read(new Scope(8,78,44),otherBusiness).status()).isEqualTo("ACTIVE");
        fails("VALIDATION_ERROR",()->lifecycle.activate(anotherScope,another));
        fails("VALIDATION_ERROR",()->lifecycle.archive(anotherScope,another));
        fails("ACTIVE_SCENARIO_NOT_DELETABLE",()->storage.delete(anotherScope,another));
        var archived=lifecycle.archive(SCOPE,"scn_storage");
        assertThat(archived.status()).isEqualTo("ARCHIVED");
        assertThat(archived.evaluations()).isEqualTo(history);
        assertThat(storage.list(SCOPE,null,0,10).total()).isZero();
        assertThat(storage.list(SCOPE,"ARCHIVED",0,10).total()).isEqualTo(1);
        fails("VALIDATION_ERROR",()->lifecycle.activate(SCOPE,"scn_storage"));
        fails("VALIDATION_ERROR",()->lifecycle.archive(SCOPE,"scn_storage"));
        fails("ARCHIVED_COPY_NOT_ALLOWED",()->storage.copy(SCOPE,"scn_storage",null));
    }

    @Test void draftCannotActivateOrArchive() {
        fails("VALIDATION_ERROR",()->lifecycle.activate(SCOPE,"scn_storage"));
        fails("VALIDATION_ERROR",()->lifecycle.archive(SCOPE,"scn_storage"));
        assertThat(storage.read(SCOPE,"scn_storage").status()).isEqualTo("DRAFT");
    }

    @Test void savedStatusWithoutPersistedFinalEvaluationCannotReplaceActive() {
        var active=savedFixture(SCOPE);
        lifecycle.activate(SCOPE,active);
        jdbc.update("UPDATE simulation.scenario SET status='SAVED' WHERE public_id='scn_storage'");
        fails("RESULT_NOT_FOUND",()->lifecycle.activate(SCOPE,"scn_storage"));
        assertThat(storage.read(SCOPE,active).status()).isEqualTo("ACTIVE");
    }

    @ParameterizedTest @ValueSource(strings={"SAVED","ACTIVE","ARCHIVED"})
    void savingCannotOverwriteAnExistingLifecycleSnapshot(String status) {
        jdbc.update("UPDATE simulation.scenario SET status=? WHERE public_id='scn_storage'",status);
        var before=storage.read(SCOPE,"scn_storage");
        fails("VALIDATION_ERROR",()->lifecycle.save(SCOPE,"scn_storage",1,"Overwrite","res_storage"));
        assertThat(storage.read(SCOPE,"scn_storage")).isEqualTo(before);
        assertThat(count("scenario_evaluation")).isZero();
    }

    @Test void failedSaveRollsBackEvaluationAndDraftName() {
        jdbc.execute("""
                CREATE FUNCTION simulation.reject_save() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN IF NEW.status='SAVED' THEN RAISE EXCEPTION 'save write rejected'; END IF; RETURN NEW; END; $$
                """);
        jdbc.execute("CREATE TRIGGER reject_save BEFORE UPDATE ON simulation.scenario FOR EACH ROW EXECUTE FUNCTION simulation.reject_save()");
        var before=storage.read(SCOPE,"scn_storage");
        try {
            assertThatThrownBy(()->lifecycle.save(SCOPE,"scn_storage",1,"Saved","res_storage"))
                    .isInstanceOf(org.springframework.dao.DataAccessException.class);
            assertThat(storage.read(SCOPE,"scn_storage")).isEqualTo(before);
            assertThat(count("scenario_evaluation")).isZero();
        } finally {
            jdbc.execute("DROP TRIGGER reject_save ON simulation.scenario");
            jdbc.execute("DROP FUNCTION simulation.reject_save()");
        }
    }

    @Test void concurrentSaveCreatesExactlyOneFrozenEvaluation() throws Exception {
        var start=new CountDownLatch(1);
        Callable<Boolean> save=()->{
            start.await();
            try { lifecycle.save(SCOPE,"scn_storage",1,"Saved","res_storage"); return true; }
            catch(BusinessException ex) { assertThat(ex.errorCode().name()).isEqualTo("VALIDATION_ERROR"); return false; }
        };
        try(var pool=Executors.newFixedThreadPool(2)) {
            var first=pool.submit(save);
            var second=pool.submit(save);
            start.countDown();
            assertThat(List.of(first.get(15,TimeUnit.SECONDS),second.get(15,TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true,false);
        }
        assertThat(count("scenario_evaluation")).isEqualTo(1);
        assertThat(storage.read(SCOPE,"scn_storage").status()).isEqualTo("SAVED");
    }

    @Test void saveWaitingForAnEditorRechecksTheVersionAfterTheEditorCommits() throws Exception {
        try(var pool=Executors.newSingleThreadExecutor()) {
            var tx=new TransactionTemplate(context.getBean(DataSourceTransactionManager.class));
            Future<?> waiting=tx.execute(status->{
                jdbc.queryForObject("SELECT scenario_id FROM simulation.scenario WHERE public_id='scn_storage' FOR UPDATE",Long.class);
                var future=pool.submit(()->lifecycle.save(SCOPE,"scn_storage",1,"Saved","res_storage"));
                try {
                    long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
                    boolean blocked=false;
                    while(System.nanoTime()<deadline && !blocked) {
                        // PostgreSQL caches statistics within this editor transaction; observe fresh wait state.
                        jdbc.execute("SELECT pg_stat_clear_snapshot()");
                        blocked=jdbc.queryForObject("""
                                SELECT EXISTS (SELECT 1 FROM pg_stat_activity
                                WHERE pid<>pg_backend_pid() AND datname=current_database() AND wait_event_type='Lock'
                                AND query LIKE '%current_version_id%' AND query LIKE '%FOR UPDATE%')
                                """,Boolean.class);
                        if(!blocked) Thread.sleep(20);
                    }
                    assertThat(blocked).as("save must wait for the editor's scenario row lock").isTrue();
                    storage.rename(SCOPE,"scn_storage",1,"Changed while saving");
                    return future;
                } catch(InterruptedException ex) { Thread.currentThread().interrupt(); throw new RuntimeException(ex); }
            });
            assertThatThrownBy(()->waiting.get(10,TimeUnit.SECONDS))
                    .isInstanceOfSatisfying(ExecutionException.class,ex->
                        assertThat(ex.getCause()).isInstanceOfSatisfying(BusinessException.class,
                            cause->assertThat(cause.errorCode().name()).isEqualTo("VERSION_CONFLICT")));
        }
        assertThat(storage.read(SCOPE,"scn_storage").status()).isEqualTo("DRAFT");
        assertThat(storage.read(SCOPE,"scn_storage").input().versionNo()).isEqualTo(2);
        assertThat(count("scenario_evaluation")).isZero();
    }

    @Test void conditionalDraftReplacementWaitingForSavePreservesNewSavedPlanAndEvaluation() throws Exception {
        var tx=new TransactionTemplate(context.getBean(DataSourceTransactionManager.class));
        var saved=new CountDownLatch(1);var release=new CountDownLatch(1);var deletePid=new CompletableFuture<Integer>();
        try(var pool=Executors.newFixedThreadPool(2)) {
            var saving=pool.submit(()->tx.executeWithoutResult(ignored->{
                lifecycle.save(SCOPE,"scn_storage",1,"Saved while replacing","res_storage");
                saved.countDown();
                try { if(!release.await(10,TimeUnit.SECONDS))throw new AssertionError("conditional delete did not wait"); }
                catch(InterruptedException ex){Thread.currentThread().interrupt();throw new RuntimeException(ex);}
            }));
            assertThat(saved.await(10,TimeUnit.SECONDS)).isTrue();
            var deleting=pool.submit(()->tx.execute(ignored->{
                deletePid.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                workspace.discard(SCOPE,"scn_storage",1L);return "deleted";
            }));
            int pid=deletePid.get(10,TimeUnit.SECONDS);boolean waiting=false;
            for(int i=0;i<100 && !waiting;i++){
                jdbc.execute("SELECT pg_stat_clear_snapshot()");
                waiting="Lock".equals(jdbc.queryForObject("SELECT wait_event_type FROM pg_stat_activity WHERE pid=?",String.class,pid));
                if(!waiting)Thread.sleep(25);
            }
            assertThat(waiting).as("conditional replacement must wait for save's scenario row lock").isTrue();
            release.countDown();saving.get(10,TimeUnit.SECONDS);
            assertThatThrownBy(()->deleting.get(10,TimeUnit.SECONDS))
                .hasRootCauseInstanceOf(BusinessException.class).rootCause()
                .extracting(ex->((BusinessException)ex).errorCode().name()).isEqualTo("VERSION_CONFLICT");
        } finally {release.countDown();}
        var preserved=storage.read(SCOPE,"scn_storage");
        assertThat(preserved.status()).isEqualTo("SAVED");
        assertThat(preserved.name()).isEqualTo("Saved while replacing");
        assertThat(preserved.evaluations()).singleElement().satisfies(evaluation->{
            assertThat(evaluation.resultId()).isEqualTo("res_storage");
            assertThat(evaluation.evaluationType()).isEqualTo("SAVED_SNAPSHOT");
        });
    }

    @Test void concurrentActivationOfDifferentStoresSerializesWithoutUniqueViolation() throws Exception {
        var one=savedFixture(SCOPE);
        var otherScope=new Scope(7,77,43);
        var two=savedFixture(otherScope);
        var start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var first=pool.submit(()->{ start.await(); return lifecycle.activate(SCOPE,one); });
            var second=pool.submit(()->{ start.await(); return lifecycle.activate(otherScope,two); });
            start.countDown();
            var results=List.of(first.get(15,TimeUnit.SECONDS),second.get(15,TimeUnit.SECONDS));
            assertThat(results.stream().filter(r->r.deactivatedScenarioId()!=null)).hasSize(1);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM simulation.scenario WHERE business_id=77 AND status='ACTIVE'",Long.class)).isEqualTo(1);
        assertThat(List.of(storage.read(SCOPE,one).status(),storage.read(otherScope,two).status())).containsExactlyInAnyOrder("ACTIVE","SAVED");
    }

    @Test void failedActivationRollsBackPreviousActiveRelease() {
        var one=savedFixture(SCOPE);
        var two=savedFixture(SCOPE);
        lifecycle.activate(SCOPE,one);
        jdbc.execute("""
                CREATE FUNCTION simulation.reject_activation() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN IF NEW.status='ACTIVE' THEN RAISE EXCEPTION 'activation write rejected'; END IF; RETURN NEW; END; $$
                """);
        jdbc.execute("CREATE TRIGGER reject_activation BEFORE UPDATE ON simulation.scenario FOR EACH ROW EXECUTE FUNCTION simulation.reject_activation()");
        try {
            assertThatThrownBy(()->lifecycle.activate(SCOPE,two)).isInstanceOf(org.springframework.dao.DataAccessException.class);
            assertThat(storage.read(SCOPE,one).status()).isEqualTo("ACTIVE");
            assertThat(storage.read(SCOPE,two).status()).isEqualTo("SAVED");
        } finally {
            jdbc.execute("DROP TRIGGER reject_activation ON simulation.scenario");
            jdbc.execute("DROP FUNCTION simulation.reject_activation()");
        }
    }

    private String savedFixture(Scope scope) {
        var draft=storage.create(scope,"Saved fixture",new DraftBasis(scope.businessId(),scope.storeId(),14));
        String suffix=UUID.randomUUID().toString().replace("-","");
        long version=jdbc.queryForObject("SELECT current_version_id FROM simulation.scenario WHERE public_id=?",Long.class,draft.scenarioId());
        long job=jdbc.queryForObject("""
                INSERT INTO simulation.simulation_job
                  (business_id,scenario_version_id,job_type,trigger_type,status,progress_percent,retry_count,max_retries,
                   requested_at,created_at,updated_at,generated_candidate_count,evaluated_candidate_count,valid_candidate_count,
                   store_id,public_id,operation_scope,scenario_public_id,scenario_version_no,twin_version_no)
                SELECT ?,?,'SIMULATION','USER','SUCCEEDED',100,0,3,now(),now(),now(),1,1,1,?,?,'SIMULATION',?,1,140
                RETURNING simulation_job_id
                """,Long.class,scope.businessId(),version,scope.storeId(),"job_"+suffix,draft.scenarioId());
        long run=jdbc.queryForObject("""
                INSERT INTO simulation.simulation_run
                  (twin_version_id,simulation_job_id,scenario_version_id,run_type,result_type,engine_version,status,input_snapshot,
                   created_at,completed_at,is_representative,public_id)
                VALUES (14,?,?,'SCENARIO','FINAL','test-v1','SUCCEEDED','{}',now(),?,true,?) RETURNING simulation_run_id
                """,Long.class,job,version,NOW.minusMinutes(2),"run_"+suffix);
        jdbc.update("""
                INSERT INTO simulation.simulation_result
                  (simulation_run_id,minimum_balance,maximum_shortfall,safety_margin,ending_balance,assumption_snapshot,
                   risk_verdict,created_at,public_id,profile_evaluation,base_month,effective_reserve_amount,reserve_source)
                VALUES (?,1000000,0,700000,2000000,'{}','SAFE',now(),?,'{}','2026-09-01',300000,'PROFILE')
                """,run,"res_"+suffix);
        lifecycle.save(scope,draft.scenarioId(),1,"Saved fixture","res_"+suffix);
        return draft.scenarioId();
    }
    private long count(String table) { return jdbc.queryForObject("SELECT count(*) FROM simulation."+table,Long.class); }
    private String resultJson() { return jdbc.queryForObject("SELECT to_jsonb(r)::text FROM simulation.simulation_result r WHERE simulation_result_id=1",String.class); }
    private String runJson() { return jdbc.queryForObject("SELECT to_jsonb(r)::text FROM simulation.simulation_run r WHERE simulation_run_id=1",String.class); }
    private void fails(String code,org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action).isInstanceOfSatisfying(BusinessException.class,ex->assertThat(ex.errorCode().name()).isEqualTo(code));
    }
}
