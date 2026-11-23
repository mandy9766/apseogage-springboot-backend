package com.ssafy.apseogage.financial.datasource.application;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.datasource.domain.AdapterExposure;
import com.ssafy.apseogage.financial.datasource.domain.SourceKind;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class DataSourceReceiptRecoveryTest {
	@Autowired
	DataSourceConnectService service;
	@Autowired
	JdbcTemplate jdbc;
	@MockitoBean
	IdempotencyGuard guard;
	@BeforeEach
	void clean() {
		new ApplicationFixtures(jdbc).clean();
	}

	@Test
	void redisCompletionFailureDoesNotLoseCommittedLoanResult() {
		var command = new DataSourceConnectService.ConnectCommand(7781, 42, null,
			SourceKind.LOAN, AdapterExposure.MOCK, ProviderCode.SSAFY_FINANCE, null, false, "v1", UUID.randomUUID().toString());
		when(guard.reserve(anyLong(), anyString(), anyString())).thenReturn(Optional.empty());
		doThrow(new BusinessException(ErrorCode.SERVICE_UNAVAILABLE)).when(guard).complete(anyLong(), anyString(), anyString(), anyString());
		var first = service.connect(command);
		var second = service.connect(command);
		assertThat(second).isEqualTo(first);
		assertThat(jdbc.queryForObject("select count(*) from financial.data_source where business_id = 7781", Long.class)).isEqualTo(1);
		verify(guard, never()).release(anyLong(), anyString(), anyString());
		verify(guard, times(1)).reserve(anyLong(), anyString(), anyString());
	}

	@Test
	void bankReplaySurvivesRedisOutageAfterProofConsumption() {
		var command = bankCommand();
		when(guard.reserve(anyLong(), anyString(), anyString())).thenReturn(Optional.empty());
		var first = service.connect(command);
		when(guard.reserve(anyLong(), anyString(), anyString())).thenThrow(new BusinessException(ErrorCode.SERVICE_UNAVAILABLE));
		assertThat(service.connect(command)).isEqualTo(first);
		assertThat(new ApplicationFixtures(jdbc).usedAtOf("av_receipt")).isNotNull();
	}

	@Test
	void changedCredentialWithSamePresenceIsRejected() {
		var command = new DataSourceConnectService.ConnectCommand(7781, 42, null, SourceKind.LOAN,
				AdapterExposure.MOCK, ProviderCode.SSAFY_FINANCE, null, true, "v1", UUID.randomUUID().toString());
		when(guard.reserve(anyLong(), anyString(), anyString())).thenReturn(Optional.empty());
		service.connect(command, "credential-one");
		assertThatThrownBy(() -> service.connect(command, "credential-two"))
			.isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED));
	}

	@Test
	void concurrentIdenticalRequestsCreateOneSource() throws Exception {
		var command = new DataSourceConnectService.ConnectCommand(7781, 42, null, SourceKind.LOAN,
				AdapterExposure.MOCK, ProviderCode.SSAFY_FINANCE, null, false, "v1", UUID.randomUUID().toString());
		when(guard.reserve(anyLong(), anyString(), anyString())).thenReturn(Optional.empty());
		try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
			var start = new java.util.concurrent.CountDownLatch(1);
			java.util.concurrent.Callable<DataSourceConnectService.ConnectResult> call = () -> {
				start.await();
				return service.connect(command);
			};
			var a = executor.submit(call);
			var b = executor.submit(call);
			start.countDown();
			assertThat(a.get(10, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(b.get(10, java.util.concurrent.TimeUnit.SECONDS));
		}
		assertThat(jdbc.queryForObject("select count(*) from financial.data_source where business_id = 7781", Long.class)).isEqualTo(1);
	}

	@Test
	void receiptWriteFailureRollsBackSourceAndAllowsSameKeyRetry() {
		var command = bankCommand();
		when(guard.reserve(anyLong(), anyString(), anyString())).thenReturn(Optional.empty());
		jdbc.execute("CREATE FUNCTION financial.test_reject_receipt() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'receipt injection'; END $$");
		jdbc.execute("CREATE TRIGGER reject_receipt BEFORE INSERT ON financial.data_source_request_receipt FOR EACH ROW EXECUTE FUNCTION financial.test_reject_receipt()");
		try {
			assertThatThrownBy(() -> service.connect(command)).isInstanceOf(org.springframework.dao.DataAccessException.class);
			assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.data_source WHERE business_id = 7781", Long.class)).isZero();
			assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.data_source_request_receipt WHERE business_id = 7781", Long.class)).isZero();
			assertThat(new ApplicationFixtures(jdbc).usedAtOf("av_receipt")).isNull();
		} finally {
			jdbc.execute("DROP TRIGGER reject_receipt ON financial.data_source_request_receipt");
			jdbc.execute("DROP FUNCTION financial.test_reject_receipt()");
		}
		assertThat(service.connect(command).dataSourceId()).startsWith("ds_");
	}

	@Test
	void concurrentDifferentBodiesHaveOneSuccessAndOneConflict() throws Exception {
		String key = UUID.randomUUID().toString();
		var first = new DataSourceConnectService.ConnectCommand(7781, 42, null, SourceKind.LOAN,
				AdapterExposure.MOCK, ProviderCode.SSAFY_FINANCE, null, false, "v1", key);
		var changed = new DataSourceConnectService.ConnectCommand(7781, 42, null, SourceKind.LOAN,
				AdapterExposure.MOCK, ProviderCode.SSAFY_FINANCE, null, false, "v2", key);
		when(guard.reserve(anyLong(), anyString(), anyString())).thenReturn(Optional.empty());
		try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
			var start = new java.util.concurrent.CountDownLatch(1);
			var a = executor.submit(() -> connectOrConflict(first, start));
			var b = executor.submit(() -> connectOrConflict(changed, start));
			start.countDown();
			assertThat(List.of(a.get(10, java.util.concurrent.TimeUnit.SECONDS),
					b.get(10, java.util.concurrent.TimeUnit.SECONDS)))
					.containsExactlyInAnyOrder("SUCCESS", "IDEMPOTENCY_KEY_REUSED");
		}
		assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.data_source WHERE business_id = 7781", Long.class)).isEqualTo(1);
	}

	@Test
	void newRequestStillFailsClosedWhenRedisIsUnavailable() {
		var command = new DataSourceConnectService.ConnectCommand(7781, 42, null, SourceKind.LOAN,
				AdapterExposure.MOCK, ProviderCode.SSAFY_FINANCE, null, false, "v1", UUID.randomUUID().toString());
		when(guard.reserve(anyLong(), anyString(), anyString()))
				.thenThrow(new BusinessException(ErrorCode.SERVICE_UNAVAILABLE));
		assertThatThrownBy(() -> service.connect(command))
				.isInstanceOfSatisfying(BusinessException.class,
						e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.data_source WHERE business_id=7781", Long.class)).isZero();
	}

	@Test
	void legacyRedisOnlyResultCannotSilentlyAcceptAnotherBody() {
		var command = new DataSourceConnectService.ConnectCommand(7781, 42, null, SourceKind.LOAN,
				AdapterExposure.MOCK, ProviderCode.SSAFY_FINANCE, null, false, "v1", UUID.randomUUID().toString());
		when(guard.reserve(anyLong(), anyString(), anyString())).thenReturn(Optional.of("ds_legacy"));
		assertThatThrownBy(() -> service.connect(command))
				.isInstanceOfSatisfying(BusinessException.class,
						e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM financial.data_source WHERE business_id=7781", Long.class)).isZero();
		verify(guard, never()).release(anyLong(), anyString(), anyString());
	}
	private String connectOrConflict(DataSourceConnectService.ConnectCommand command,
			java.util.concurrent.CountDownLatch start) throws InterruptedException {
		start.await();
		try {
			service.connect(command);
			return "SUCCESS";
		} catch (BusinessException failure) {
			return failure.errorCode().name();
		}
	}

	private DataSourceConnectService.ConnectCommand bankCommand() {
		jdbc.update("INSERT INTO financial.provider_business_identity(business_id, business_public_id, created_at) VALUES (7781, 'biz_00000000000000000000007781', '2000-01-01T00:00:00Z') ON CONFLICT (business_id) DO NOTHING");
		new ApplicationFixtures(jdbc).verification(7781, 42, "av_receipt", "SSAFY_FINANCE", "hash-receipt",
				java.time.Instant.parse("2026-12-31T00:00:00Z"));
		return new DataSourceConnectService.ConnectCommand(7781, 42, null, SourceKind.BANK_ACCOUNT,
				AdapterExposure.REAL, ProviderCode.SSAFY_FINANCE, "av_receipt", false, null, UUID.randomUUID().toString());
	}
}
