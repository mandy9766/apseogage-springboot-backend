package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.twin.application.TwinVersionWriter;
import com.ssafy.apseogage.financial.twin.domain.TwinScope;
import com.ssafy.apseogage.financial.twin.infrastructure.TwinRefreshScopeReader;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class TwinVersionManagementTest {
    @Autowired TwinVersionWriter writer;
    @Autowired JdbcTemplate jdbc;
    @Autowired TwinRefreshScopeReader scopes;

    @Test
    void replayReturnsOriginalVersionAfterFurtherChanges() {
        var scope = new TwinScope(26701, 26701L);
        var key = UUID.randomUUID();
        var first = writer.create(scope, "INITIAL_SYNC", key);
        writer.create(scope, "USER_CORRECTION", UUID.randomUUID());
        assertThat(writer.create(scope, "INITIAL_SYNC", key)).isEqualTo(first);
        assertThat(versionCount(scope)).isEqualTo(2);
        assertThat(eventCount(scope)).isEqualTo(2);
    }

    @Test
    void reusedKeyWithDifferentReasonIsRejectedWithoutAnotherVersion() {
        var scope = new TwinScope(26702, 26702L);
        var key = UUID.randomUUID();
        writer.create(scope, "INITIAL_SYNC", key);
        assertThatThrownBy(() -> writer.create(scope, "USER_CORRECTION", key))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED));
        assertThat(versionCount(scope)).isEqualTo(1);
    }

    @Test
    void repeatedInputDoesNotCreateVersionOrEventButAChangeAndRevertDo() {
        var scope = new TwinScope(26703, 26703L);
        insertFlow(scope, 1000);
        var first = writer.refresh(scope).orElseThrow();
        assertThat(writer.refresh(scope)).isEmpty();
        jdbc.update("UPDATE financial.cash_flow_event SET amount = 2000 WHERE business_id = ?", scope.businessId());
        assertThat(writer.refresh(scope).orElseThrow().versionNo()).isEqualTo(2);
        jdbc.update("UPDATE financial.cash_flow_event SET amount = 1000 WHERE business_id = ?", scope.businessId());
        assertThat(writer.refresh(scope).orElseThrow().versionNo()).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT amount FROM financial.financial_twin_cash_flow WHERE twin_version_id = ?",
                Long.class, first.twinVersionId())).isEqualTo(1000);
        assertThat(eventCount(scope)).isEqualTo(3);
    }

    @Test
    void sharedChangesReachBothStoreTwinsWithoutSharedStoreEvent() {
        long business = 26704;
        var shared = TwinScope.shared(business);
        var one = new TwinScope(business, 267041L);
        var two = new TwinScope(business, 267042L);
        insertFlow(shared, 1000);
        writer.refresh(shared);
        writer.refresh(one);
        writer.refresh(two);
        jdbc.update("UPDATE financial.cash_flow_event SET amount = 3000 WHERE business_id = ?", business);
        assertThat(writer.refresh(shared).orElseThrow().versionNo()).isEqualTo(2);
        assertThat(writer.refresh(one).orElseThrow().versionNo()).isEqualTo(2);
        assertThat(writer.refresh(two).orElseThrow().versionNo()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.outbox_event WHERE business_id = ?",
                Integer.class, business)).isEqualTo(4);
        assertThat(jdbc.queryForList("SELECT DISTINCT (payload->>'storeId')::bigint FROM financial.outbox_event WHERE business_id = ?",
                Long.class, business)).containsExactlyInAnyOrder(267041L, 267042L);
    }

    @Test
    void anotherStoreChangeDoesNotAdvanceThisStoreVersion() {
        var own = new TwinScope(26705, 267051L);
        var other = new TwinScope(26705, 267052L);
        insertFlow(own, 1000);
        writer.refresh(own);
        insertFlow(other, 9000);
        assertThat(writer.refresh(own)).isEmpty();
    }

    @Test
    void simultaneousReplayCreatesExactlyOneVersionAndOutbox() throws Exception {
        var scope = new TwinScope(26706, 26706L);
        var key = UUID.randomUUID();
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(4)) {
            var tasks = new ArrayList<java.util.concurrent.Future<TwinVersionWriter.CreatedVersion>>();
            for (int i = 0; i < 4; i++) {
                tasks.add(pool.submit(() -> {
                    start.await();
                    return writer.create(scope, "INITIAL_SYNC", key);
                }));
            }
            start.countDown();
            for (var task : tasks) {
                assertThat(task.get(30, TimeUnit.SECONDS).versionNo()).isEqualTo(1);
            }
        }
        assertThat(versionCount(scope)).isEqualTo(1);
        assertThat(eventCount(scope)).isEqualTo(1);
    }

    @Test
    void differentConcurrentRequestsGetDistinctMonotonicVersions() throws Exception {
        var scope = new TwinScope(26707, 26707L);
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(4)) {
            var tasks = new ArrayList<java.util.concurrent.Future<Long>>();
            for (int i = 0; i < 4; i++) {
                tasks.add(pool.submit(() -> {
                    start.await();
                    return writer.create(scope, "USER_CORRECTION", UUID.randomUUID()).versionNo();
                }));
            }
            start.countDown();
            var versions = new ArrayList<Long>();
            for (var task : tasks) versions.add(task.get(30, TimeUnit.SECONDS));
            assertThat(versions).containsExactlyInAnyOrder(1L, 2L, 3L, 4L);
        }
        assertThat(eventCount(scope)).isEqualTo(4);
    }

    @Test
    void failedOutboxRollsBackVersionCopiesAndIdempotencyRecord() {
        var scope = new TwinScope(26709, 26709L);
        var key = UUID.randomUUID();
        insertFlow(scope, 1000);
        jdbc.execute("ALTER TABLE financial.outbox_event ADD CONSTRAINT be267_test_reject CHECK (business_id <> 26709)");
        try {
            assertThatThrownBy(() -> writer.create(scope, "INITIAL_SYNC", key))
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            assertThat(versionCount(scope)).isZero();
            assertThat(eventCount(scope)).isZero();
        } finally {
            jdbc.execute("ALTER TABLE financial.outbox_event DROP CONSTRAINT be267_test_reject");
        }
        assertThat(writer.create(scope, "INITIAL_SYNC", key).versionNo()).isEqualTo(1);
        assertThat(eventCount(scope)).isEqualTo(1);
    }

    @Test
    void sameKeyInDifferentScopesDoesNotLeakAnotherVersion() {
        var key = UUID.randomUUID();
        var one = writer.create(new TwinScope(26708, 267081L), "INITIAL_SYNC", key);
        var two = writer.create(new TwinScope(26708, 267082L), "INITIAL_SYNC", key);
        assertThat(two.twinVersionId()).isNotEqualTo(one.twinVersionId());
        assertThat(two.versionNo()).isEqualTo(1);
    }

    @Test
    void legacyHashWithoutInputEvidenceDoesNotSuppressNewSnapshot() {
        var scope = new TwinScope(26712, 26712L);
        var legacy = writer.refresh(scope).orElseThrow();
        jdbc.update("UPDATE financial.financial_twin_version SET input_components = NULL WHERE twin_version_id = ?",
                legacy.twinVersionId());
        assertThat(writer.refresh(scope).orElseThrow().versionNo()).isEqualTo(2);
        assertThat(writer.refresh(scope)).isEmpty();
    }

    @Test
    void scopePaginationRetainsEmptyTwinsAndIncludesSharedScopeOnce() {
        var empty = new TwinScope(26713, 267131L);
        var sourceOnly = new TwinScope(26713, 267132L);
        writer.create(empty, "INITIAL_SYNC");
        insertFlow(sourceOnly, 1000);
        insertFlow(sourceOnly, 2000);
        var firstPage = scopes.after(26712, Long.MAX_VALUE, sourceOnly, 2);
        assertThat(firstPage).containsExactly(TwinScope.shared(26713), empty);
        assertThat(scopes.after(empty.businessId(), empty.storeId(), sourceOnly, 2))
                .containsExactly(sourceOnly);
        assertThat(scopes.last().orElseThrow().businessId()).isGreaterThanOrEqualTo(26713);
    }

    @Test
    void accountEvidenceIsFrozenAndRunningCollectionDefersRefresh() {
        var scope = new TwinScope(26714, 26714L);
        long source = jdbc.queryForObject("""
                INSERT INTO financial.data_source
                (business_id, source_type, connection_status, is_mock, public_id,
                 provides_item_level_sales, provider, store_id, created_at, updated_at)
                VALUES (?, 'BANK_ACCOUNT', 'CONNECTED', true, ?, false, 'SSAFY_FINANCE', ?, now(), now())
                RETURNING data_source_id
                """, Long.class, scope.businessId(), "ds_" + UUID.randomUUID(), scope.storeId());
        jdbc.update("""
                INSERT INTO financial.financial_account
                (business_id, data_source_id, current_balance, is_primary, created_at, updated_at, store_id, verification_status)
                VALUES (?, ?, 1000, false, now(), now(), ?, 'VERIFIED')
                """, scope.businessId(), source, scope.storeId());
        var first = writer.refresh(scope).orElseThrow();
        String original = jdbc.queryForObject("SELECT account_balance_snapshot::text FROM financial.financial_twin_version WHERE twin_version_id = ?",
                String.class, first.twinVersionId());
        jdbc.update("""
                INSERT INTO financial.sync_job
                (business_id, data_source_id, job_type, trigger_type, status, processed_count,
                 created_count, duplicate_count, failed_count, retry_count, max_retries,
                 requested_at, created_at, updated_at, public_id, operation_scope)
                VALUES (?, ?, 'INCREMENTAL_SYNC', 'MANUAL', 'RUNNING', 0, 0, 0, 0, 0, 3,
                        now(), now(), now(), ?, 'BE019_TEST')
                """, scope.businessId(), source, "job_" + UUID.randomUUID());
        jdbc.update("UPDATE financial.financial_account SET current_balance = 2000 WHERE business_id = ?", scope.businessId());
        assertThat(writer.refresh(scope)).isEmpty();
        assertThat(versionCount(scope)).isEqualTo(1);
        jdbc.update("UPDATE financial.sync_job SET status = 'SUCCEEDED' WHERE business_id = ?", scope.businessId());
        var second = writer.refresh(scope).orElseThrow();
        assertThat(second.versionNo()).isEqualTo(2);
        assertThat(second.currentCashBalance()).isEqualTo(2000);
        assertThat(jdbc.queryForObject("SELECT account_balance_snapshot::text FROM financial.financial_twin_version WHERE twin_version_id = ?",
                String.class, first.twinVersionId())).isEqualTo(original).contains("1000");
        assertThat(jdbc.queryForObject("SELECT (account_balance_snapshot->0->>'amount')::bigint FROM financial.financial_twin_version WHERE twin_version_id = ?",
                Long.class, second.twinVersionId())).isEqualTo(2000);
    }

    private int versionCount(TwinScope scope) {
        return jdbc.queryForObject("SELECT count(*) FROM financial.financial_twin_version v JOIN financial.financial_twin t USING (financial_twin_id) WHERE t.business_id = ? AND t.store_id IS NOT DISTINCT FROM ?",
                Integer.class, scope.businessId(), scope.storeId());
    }

    private int eventCount(TwinScope scope) {
        return jdbc.queryForObject("SELECT count(*) FROM financial.outbox_event WHERE business_id = ? AND event_type = 'FINANCIAL_TWIN_UPDATED' AND (payload->>'storeId')::bigint = ?",
                Integer.class, scope.businessId(), scope.storeId());
    }

    private void insertFlow(TwinScope scope, long amount) {
        jdbc.update("""
                INSERT INTO financial.cash_flow_event
                (business_id, store_id, event_type, direction, amount, flow_status, occurred_at,
                 source_type, affects_cash_balance, is_excluded, is_one_time, created_at, updated_at,
                 classification_source, user_confirmed, review_status, public_id)
                VALUES (?, ?, 'BANK_TRANSACTION', 'IN', ?, 'OBSERVED', '2026-09-01T00:00:00Z',
                        'BANK', true, false, false, now(), now(), 'UNCLASSIFIED', false, 'NEEDS_REVIEW', ?)
                """, scope.businessId(), scope.storeId(), amount, "cfe_" + UUID.randomUUID());
    }
}
