package com.ssafy.apseogage.financial.integration;

import static org.assertj.core.api.Assertions.assertThat;
import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedDatasets;
import com.ssafy.apseogage.financial.transaction.application.*;
import com.ssafy.apseogage.financial.transaction.domain.*;
import com.ssafy.apseogage.financial.transaction.infrastructure.ClassificationRuleStore;
import com.ssafy.apseogage.financial.transaction.infrastructure.TransactionClassificationWriter.Decision;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = "apseogage.integration.seed-version=1.1.0")
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
@Transactional
class SeedMerchantIntegrationTest {
    private static final long BUSINESS = 450110L;
    private static final long STORE = 450110L;
    @Autowired SeedDatasets datasets;
    @Autowired CashFlowEventWriter writer;
    @Autowired BankTransactionNormalizer normalizer;
    @Autowired ClassificationScopeQuery scope;
    @Autowired TransactionClassificationChange change;
    @Autowired ClassificationRuleRevert revert;
    @Autowired ClassificationRuleStore rules;
    @Autowired JdbcTemplate jdbc;
    private final Map<String, String> ids = new LinkedHashMap<>();
    private final Map<String, Long> records = new LinkedHashMap<>();

    @BeforeEach void ingestSeedThroughProductionNormalizerAndWriter() {
        assertThat(datasets.seedVersion()).isEqualTo("1.1.0");
        long source = jdbc.queryForObject("""
                INSERT INTO financial.data_source
                (business_id, source_type, connection_status, is_mock, public_id,
                 provides_item_level_sales, provider, created_at, updated_at)
                VALUES (?, 'BANK_ACCOUNT', 'CONNECTED', true, 'ds_seed110', false, 'MOCK', now(), now())
                RETURNING data_source_id
                """, Long.class, BUSINESS);
        var rows = com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedFixtureLoader
                .fromClasspath("1.1.0").cashAccounts().stream().flatMap(account -> datasets.forBusiness(BUSINESS)
                        .transactions(account.externalAccountId(), LocalDate.of(2025,9,1), LocalDate.of(2026,8,31)).stream()).toList();
        for (var tx : rows) {
            long record = jdbc.queryForObject("""
                    INSERT INTO financial.source_record
                    (data_source_id, business_id, external_record_id, record_type, occurred_at,
                     received_at, record_status, created_at, updated_at)
                    VALUES (?, ?, ?, 'BANK_TRANSACTION', ?, now(), 'RECEIVED', now(), now())
                    RETURNING source_record_id
                    """, Long.class, source, BUSINESS, tx.externalRecordId(), tx.occurredAt());
            assertThat(writer.write(normalizer, new SourceRecordRef(BUSINESS, STORE, record,
                    SourceRecordType.BANK_TRANSACTION), tx)).isEqualTo(CashFlowWriteResult.CREATED);
            ids.put(tx.externalRecordId(), jdbc.queryForObject(
                    "SELECT public_id FROM financial.cash_flow_event WHERE source_record_id=?", String.class, record));
            records.put(tx.externalRecordId(), record);
        }
        assertThat(ids).hasSize(226);
    }

    private String id(String suffix) {
        return ids.entrySet().stream().filter(e -> e.getKey().endsWith(suffix)).findFirst().orElseThrow().getValue();
    }

    @Test void bulkClassificationAndRevertPreserveLaterIndividualEdit() {
        String first = id("tx-material-2025-09-1");
        var preview = scope.of(BUSINESS, STORE, first, ApplyScope.SAME_MERCHANT);
        assertThat(preview.affectedTransactionCount()).isEqualTo(23);
        var applied = change.apply(BUSINESS, STORE, 9001L, "seed110-bulk", first,
                ApplyScope.SAME_MERCHANT, new Decision("MATERIAL_COST", null, null, null), preview.scopeToken());
        assertThat(applied.affectedTransactionCount()).isEqualTo(23);
        assertThat(applied.createdRule().counterparty()).isEqualTo("합성 식자재 A");
        assertThat(jdbc.queryForObject("SELECT sum(amount) FROM financial.cash_flow_event WHERE business_id=? AND category='MATERIAL_COST'", Long.class, BUSINESS))
                .isEqualTo(74962800L);
        var single = scope.of(BUSINESS, STORE, first, ApplyScope.THIS_ONLY);
        change.apply(BUSINESS, STORE, 9001L, "seed110-single", first, ApplyScope.THIS_ONLY,
                new Decision("PAYROLL", null, null, null), single.scopeToken());
        var restored = revert.revert(BUSINESS, STORE, 9001L, "seed110-revert", applied.createdRule().publicId());
        assertThat(restored.revertedCount()).isEqualTo(22);
        assertThat(restored.skippedCount()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT category FROM financial.cash_flow_event WHERE public_id=?", String.class, first))
                .isEqualTo("PAYROLL");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.cash_flow_event WHERE business_id=?", Integer.class, BUSINESS))
                .isEqualTo(226);
    }

    @Test void exclusionRevertsAllAndMissingMerchantStaysSingle() {
        var unnamed = scope.of(BUSINESS, STORE, id("tx-cash-2025-09-01"), ApplyScope.SAME_MERCHANT);
        assertThat(unnamed.appliedScope()).isEqualTo(ApplyScope.THIS_ONLY);
        assertThat(unnamed.affectedTransactionCount()).isEqualTo(1);
        String first = id("tx-material-2025-09-1");
        var preview = scope.of(BUSINESS, STORE, first, ApplyScope.SAME_MERCHANT);
        var excluded = change.apply(BUSINESS, STORE, 9001L, "seed110-exclude", first,
                ApplyScope.SAME_MERCHANT, new Decision(null, true, "개인 지출", null), preview.scopeToken());
        assertThat(excluded.affectedTransactionCount()).isEqualTo(23);
        assertThat(jdbc.queryForObject("SELECT sum(amount) FROM financial.cash_flow_event WHERE business_id=? AND is_excluded", Long.class, BUSINESS))
                .isEqualTo(74962800L);
        var result = revert.revert(BUSINESS, STORE, 9001L, "seed110-restore", excluded.createdRule().publicId());
        assertThat(result.revertedCount()).isEqualTo(23);
        assertThat(result.skippedCount()).isZero();
    }

    @Test void ruleCreationUsesSameCanonicalKey() {
        var a = rules.acquire(BUSINESS, STORE, 9001L, "  합성  식자재 Ａ  ", "OUT", "MATERIAL_COST", false, null, OffsetDateTime.now()).orElseThrow();
        var b = rules.acquire(BUSINESS, STORE, 9001L, "합성 식자재 A", "OUT", "MATERIAL_COST", false, null, OffsetDateTime.now()).orElseThrow();
        assertThat(a.id()).isEqualTo(b.id());
        assertThat(a.counterparty()).isEqualTo("합성 식자재 A");
    }

    @Test void reingestionDoesNotBackfillExistingVersionOneRow() {
        var tx = datasets.forBusiness(BUSINESS).transactions(LocalDate.of(2025,9,1), LocalDate.of(2026,8,31))
                .stream().filter(r -> r.externalRecordId().endsWith("tx-material-2025-09-1")).findFirst().orElseThrow();
        long record = records.get(tx.externalRecordId());
        // Simulate a pre-change row; this is fixture setup, not an application backfill.
        jdbc.update("UPDATE financial.cash_flow_event SET counterparty_name_normalized=NULL, event_metadata=jsonb_set(event_metadata, '{mappingVersion}', '1') WHERE source_record_id=?", record);
        assertThat(writer.write(normalizer, new SourceRecordRef(BUSINESS, STORE, record, SourceRecordType.BANK_TRANSACTION), tx))
                .isEqualTo(CashFlowWriteResult.ALREADY_PRESENT);
        assertThat(jdbc.queryForObject("SELECT counterparty_name_normalized FROM financial.cash_flow_event WHERE source_record_id=?", String.class, record)).isNull();
        assertThat(jdbc.queryForObject("SELECT (event_metadata->>'mappingVersion')::int FROM financial.cash_flow_event WHERE source_record_id=?", Integer.class, record)).isEqualTo(1);
    }
}
