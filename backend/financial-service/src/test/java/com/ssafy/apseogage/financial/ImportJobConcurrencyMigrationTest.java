package com.ssafy.apseogage.financial;

import static org.assertj.core.api.Assertions.*;

import java.sql.DriverManager;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Upgrade an existing V9 database; never reset a developer/shared database. */
@Testcontainers
class ImportJobConcurrencyMigrationTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17.11")
        .withDatabaseName("import_job_concurrency_migration_test")
        .withInitScript("db/init-test-schema.sql");

    private JdbcTemplate jdbc;
    private long source;
    private long file;

    @BeforeEach void existingV9() throws Exception {
        try (var connection=DriverManager.getConnection(POSTGRES.getJdbcUrl(),POSTGRES.getUsername(),POSTGRES.getPassword());
             var statement=connection.createStatement()) {
            statement.execute("DROP SCHEMA financial CASCADE");
            statement.execute("CREATE SCHEMA financial");
        }
        flyway("9").migrate();
        jdbc=new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl(),POSTGRES.getUsername(),POSTGRES.getPassword()));
        source=source();
        file=file(source);
    }

    @Test void upgradePreservesRunningJobsAndEarlierChecksumsButAllowsAnotherFile() {
        long running=job(source,file,"IMPORT","RUNNING");
        long queued=job(source,file(source),"IMPORT","QUEUED");
        var jobs=jdbc.queryForList("select * from financial.sync_job order by sync_job_id");
        var checksums=jdbc.queryForList("select version,checksum from financial.flyway_schema_history_financial order by installed_rank");
        flyway("latest").migrate();
        assertThat(jdbc.queryForList("select * from financial.sync_job order by sync_job_id")).isEqualTo(jobs);
        assertThat(jdbc.queryForList("select version,checksum from financial.flyway_schema_history_financial where version::int<=9 order by installed_rank")).isEqualTo(checksums);
        assertThat(jdbc.update("update financial.sync_job set status='RUNNING' where sync_job_id=?",queued)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select status from financial.sync_job where sync_job_id=?",String.class,running)).isEqualTo("RUNNING");
        assertThat(flyway("latest").validateWithResult().validationSuccessful).isTrue();
        assertThat(flyway("latest").migrate().migrationsExecuted).isZero();
    }

    @Test void sameFileCannotHaveTwoRunningJobsEvenIfSourceDiffers() {
        job(source,file,"IMPORT","RUNNING");
        long second=job(source(),file,"IMPORT","QUEUED");
        flyway("latest").migrate();
        assertThatThrownBy(() -> jdbc.update("update financial.sync_job set status='RUNNING' where sync_job_id=?",second))
            .isInstanceOf(DuplicateKeyException.class)
            .hasMessageContaining("sync_job_one_running_per_import_uq");
        jdbc.update("update financial.sync_job set status='FAILED' where import_file_id=? and status='RUNNING'",file);
        assertThat(jdbc.update("update financial.sync_job set status='RUNNING' where sync_job_id=?",second)).isEqualTo(1);
    }

    @ParameterizedTest @ValueSource(strings={"INITIAL_SYNC","INCREMENTAL_SYNC","RECONCILIATION","IMPORT"})
    void sourceGuardStillRejectsConcurrentCollectionAndLegacyFilelessImports(String type) {
        job(source,null,type,"RUNNING");
        long queued=job(source,null,type,"QUEUED");
        flyway("latest").migrate();
        assertThatThrownBy(() -> jdbc.update("update financial.sync_job set status='RUNNING' where sync_job_id=?",queued))
            .isInstanceOf(DuplicateKeyException.class)
            .hasMessageContaining("sync_job_one_running_per_source_uq");
        jdbc.update("update financial.sync_job set status='SUCCEEDED' where data_source_id=? and status='RUNNING'",source);
        assertThat(jdbc.update("update financial.sync_job set status='RUNNING' where sync_job_id=?",queued)).isEqualTo(1);
    }

    private long source() {
        return jdbc.queryForObject("insert into financial.data_source(business_id,store_id,source_type,connection_status,provider,is_mock,provides_item_level_sales,public_id,created_at,updated_at) values (256,256,'POS','DISCONNECTED','POS_STANDARD_FILE',false,false,?,now(),now()) returning data_source_id",Long.class,"ds_"+UUID.randomUUID());
    }
    private long file(long dataSource) {
        String key=UUID.randomUUID().toString();
        return jdbc.queryForObject("insert into financial.import_file(file_type,original_file_name,storage_location,file_hash,total_row_count,valid_row_count,invalid_row_count,status,uploaded_at,created_at,updated_at,business_id,data_source_id,store_id,public_id) values ('POS_SALES','test.csv','synthetic',?,1,1,0,'IMPORTING',now(),now(),now(),256,?,256,?) returning import_file_id",Long.class,key,dataSource,"imp_"+key);
    }
    private long job(long dataSource,Long importFile,String type,String status) {
        return jdbc.queryForObject("insert into financial.sync_job(business_id,data_source_id,job_type,trigger_type,status,progress_percent,processed_count,created_count,duplicate_count,failed_count,retry_count,max_retries,requested_at,created_at,updated_at,store_id,public_id,operation_scope,import_file_id) values (256,?,?,'MANUAL',?,0,0,0,0,0,0,3,now(),now(),now(),256,?,'IMPORT_TEST',?) returning sync_job_id",Long.class,dataSource,type,status,"job_"+UUID.randomUUID(),importFile);
    }
    private Flyway flyway(String target) {
        return Flyway.configure().dataSource(POSTGRES.getJdbcUrl(),POSTGRES.getUsername(),POSTGRES.getPassword())
            .schemas("financial").defaultSchema("financial").table("flyway_schema_history_financial")
            .locations("classpath:db/migration").target(target).load();
    }
}
