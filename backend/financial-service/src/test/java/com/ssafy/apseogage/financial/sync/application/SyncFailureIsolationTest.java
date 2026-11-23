package com.ssafy.apseogage.financial.sync.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.datasource.application.DataSourceQueryService;
import com.ssafy.apseogage.financial.datasource.application.ProviderAccountLocator;
import com.ssafy.apseogage.financial.datasource.domain.ConnectionStatus;
import com.ssafy.apseogage.financial.integration.domain.AccountRef;
import com.ssafy.apseogage.financial.integration.domain.AccountType;
import com.ssafy.apseogage.financial.integration.domain.FinancialAccountPort;
import com.ssafy.apseogage.financial.integration.domain.IntegrationErrorType;
import com.ssafy.apseogage.financial.integration.domain.IntegrationException;
import com.ssafy.apseogage.financial.integration.domain.NormalizedAccount;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.integration.domain.ProviderCredential;
import com.ssafy.apseogage.financial.integration.domain.SecretText;
import com.ssafy.apseogage.financial.integration.domain.TransactionSlice;
import com.ssafy.apseogage.financial.sync.domain.CollectionRange;
import com.ssafy.apseogage.financial.sync.domain.OperationScope;
import com.ssafy.apseogage.financial.sync.domain.SyncJobStatus;
import com.ssafy.apseogage.financial.sync.domain.SyncRequestHash;
import com.ssafy.apseogage.financial.sync.domain.SyncTrigger;
import com.ssafy.apseogage.financial.sync.domain.SyncType;
import com.ssafy.apseogage.financial.sync.infrastructure.SyncJobWriteEntity;
import com.ssafy.apseogage.financial.sync.infrastructure.SyncJobWriteRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class SyncFailureIsolationTest {

	private static final long BUSINESS = 9353L;
	private static final Instant LAST_SUCCESS = Instant.parse("2026-09-01T00:00:00Z");
	@Autowired SyncJobWorker worker;
	@Autowired SyncJobWriteRepository jobs;
	@Autowired TransactionTemplate transaction;
	@Autowired JdbcTemplate jdbc;
	@Autowired DataSourceQueryService query;
	@MockitoBean ProviderAccountLocator locator;
	private FinancialAccountPort port;
	private long source;
	private String sourcePublicId;

	@BeforeEach
	void setUp() {
		jdbc.update("DELETE FROM financial.cash_flow_event WHERE business_id = ?", BUSINESS);
		jdbc.update("DELETE FROM financial.source_record WHERE business_id = ?", BUSINESS);
		jdbc.update("DELETE FROM financial.sync_job WHERE business_id = ?", BUSINESS);
		jdbc.update("DELETE FROM financial.financial_account WHERE business_id = ?", BUSINESS);
		jdbc.update("DELETE FROM financial.data_source WHERE business_id = ?", BUSINESS);
		sourcePublicId = PublicId.generate(PublicId.Prefix.DATA_SOURCE).value();
		source = jdbc.queryForObject("""
				INSERT INTO financial.data_source
				(business_id, source_type, connection_status, is_mock, public_id,
				 provides_item_level_sales, provider, seed_version, store_id, last_success_at,
				 collection_end_at, created_at, updated_at)
				VALUES (?, 'BANK_ACCOUNT', 'CONNECTED', true, ?, false, 'MOCK', '1.0.0', 9354,
				 ?, ?, now(), now()) RETURNING data_source_id
				""", Long.class, BUSINESS, sourcePublicId,
				java.sql.Timestamp.from(LAST_SUCCESS), java.sql.Timestamp.from(LAST_SUCCESS));
		port = mock(FinancialAccountPort.class);
		when(locator.portFor(org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.eq(ProviderCode.MOCK))).thenReturn(port);
		when(locator.credentialFor(BUSINESS, ProviderCode.MOCK)).thenReturn(ProviderCredential.none());
		when(port.fetchAccounts(anyLong(), any())).thenReturn(List.of(account("a"), account("b")));
	}

	@Test
	void permanentFailureAfterTransientFailureStopsRetryAndExplainsReconnection() {
		// Repository ordering does not affect the case: the first call is transient, the second permanent.
		AtomicInteger calls = new AtomicInteger();
		when(port.fetchTransactions(anyLong(), any(), any(), any(), any())).thenAnswer(call -> {
			throw failure(calls.getAndIncrement() == 0
					? IntegrationErrorType.TRANSPORT : IntegrationErrorType.CREDENTIAL_INVALID);
		});
		String job = enqueue();
		worker.tryRun(job, BUSINESS, "worker");
		assertThat(read(job).status()).isEqualTo(SyncJobStatus.FAILED);
		assertThat(read(job).errorCode()).isEqualTo("EXTERNAL_AUTH_FAILED");
		assertThat(read(job).stageProgress()).contains("EXTERNAL_AUTH_FAILED", "EXTERNAL_PROVIDER_UNAVAILABLE");
	}

	@Test
	void transientOutageIsBoundedPreservesStoredDataAndAllowsNewSyncAfterRecovery() {
		when(port.fetchTransactions(anyLong(), any(), any(), any(), any()))
				.thenThrow(failure(IntegrationErrorType.TRANSPORT));
		String job = enqueue();
		int attempts = read(job).maxRetries();
		for (int i = 1; i <= attempts; i++) {
			assertThat(worker.tryRun(job, BUSINESS, "worker")).isTrue();
			assertThat(read(job).status()).isEqualTo(i < attempts ? SyncJobStatus.QUEUED : SyncJobStatus.FAILED);
		}
		assertThat(worker.tryRun(job, BUSINESS, "worker")).isFalse();
		var stored = query.list(BUSINESS).sources();
		assertThat(stored).hasSize(1);
		assertThat(stored.getFirst().status()).isEqualTo(ConnectionStatus.FAILED);
		assertThat(stored.getFirst().lastSucceededAt()).isEqualTo(LAST_SUCCESS);
		assertThat(stored.getFirst().currentBalance()).isEqualTo(1000L);
		assertThat(jdbc.queryForObject("SELECT sum(current_balance) FROM financial.financial_account WHERE business_id = ?",
				Long.class, BUSINESS)).isEqualTo(2000L);
		assertThat(query.detail(BUSINESS, sourcePublicId).lastSucceededAt()).isEqualTo(LAST_SUCCESS);

		doReturn(TransactionSlice.complete(List.of(), null)).when(port)
				.fetchTransactions(anyLong(), any(), any(), any(), any());
		String recovered = enqueue();
		worker.tryRun(recovered, BUSINESS, "worker");
		assertThat(read(recovered).status()).isEqualTo(SyncJobStatus.SUCCEEDED);
		assertThat(query.list(BUSINESS).sources().getFirst().status()).isEqualTo(ConnectionStatus.CONNECTED);
	}

	@Test
	void partialCollectionKeepsSuccessAndDoesNotAdvanceWatermarkOrAutoRetry() {
		AtomicInteger calls = new AtomicInteger();
		when(port.fetchTransactions(anyLong(), any(), any(), any(), any())).thenAnswer(call -> {
			if (calls.getAndIncrement() == 0) throw failure(IntegrationErrorType.TRANSPORT);
			return TransactionSlice.complete(List.of(), null);
		});
		String job = enqueue();
		worker.tryRun(job, BUSINESS, "worker");
		assertThat(read(job).status()).isEqualTo(SyncJobStatus.SUCCEEDED);
		assertThat(query.list(BUSINESS).sources().getFirst().status()).isEqualTo(ConnectionStatus.PARTIAL);
		assertThat(jdbc.queryForObject("SELECT collection_end_at FROM financial.data_source WHERE data_source_id = ?",
				java.sql.Timestamp.class, source).toInstant()).isEqualTo(LAST_SUCCESS);
		assertThat(worker.tryRun(job, BUSINESS, "worker")).isFalse();
	}

	@Test
	void staleWorkerFailureCannotOverwriteSourceAfterLeaseRecovery() {
		String job = enqueue();
		when(port.fetchAccounts(anyLong(), any())).thenAnswer(call -> {
			revoke(job);
			throw failure(IntegrationErrorType.CREDENTIAL_INVALID);
		});
		worker.tryRun(job, BUSINESS, "old-worker");
		assertThat(read(job).status()).isEqualTo(SyncJobStatus.QUEUED);
		assertThat(query.list(BUSINESS).sources().getFirst().status()).isEqualTo(ConnectionStatus.CONNECTED);
	}

	@Test
	void staleWorkerSuccessCannotAdvanceCollectionWatermark() {
		when(port.fetchAccounts(anyLong(), any())).thenReturn(List.of(account("a")));
		String job = enqueue();
		when(port.fetchTransactions(anyLong(), any(), any(), any(), any())).thenAnswer(call -> {
			revoke(job);
			return TransactionSlice.complete(List.of(), null);
		});
		worker.tryRun(job, BUSINESS, "old-worker");
		assertThat(read(job).status()).isEqualTo(SyncJobStatus.QUEUED);
		assertThat(query.list(BUSINESS).sources().getFirst().lastSucceededAt()).isEqualTo(LAST_SUCCESS);
	}

	private void revoke(String job) {
		jdbc.update("UPDATE financial.sync_job SET status = 'QUEUED', worker_id = null, lease_expires_at = null WHERE public_id = ?", job);
	}

	private String enqueue() {
		return transaction.execute(status -> jobs.save(SyncJobWriteEntity.queued(
				PublicId.generate(PublicId.Prefix.JOB).value(), BUSINESS, source, 9354L,
				SyncType.INITIAL, SyncTrigger.USER, new OperationScope("INITIAL_SYNC:" + sourcePublicId),
				UUID.randomUUID().toString(), SyncRequestHash.of(SyncType.INITIAL,
						List.of(PublicId.generate(PublicId.Prefix.DATA_SOURCE))), "req-isolation",
				CollectionRange.initial(LocalDate.now()), Instant.now()))).publicId();
	}

	private SyncJobWriteEntity read(String job) {
		return jobs.findByPublicIdAndBusinessId(job, BUSINESS).orElseThrow();
	}

	private static IntegrationException failure(IntegrationErrorType type) {
		return new IntegrationException(type, ProviderCode.MOCK, null, "injected failure");
	}

	private static NormalizedAccount account(String id) {
		return new NormalizedAccount(BUSINESS, ProviderCode.MOCK,
				new AccountRef("tok-353-" + id, "353-***", SecretText.of("synthetic-" + id)),
				"001", "Test Bank", AccountType.CHECKING, 1000L, null, null, "KRW");
	}
}
