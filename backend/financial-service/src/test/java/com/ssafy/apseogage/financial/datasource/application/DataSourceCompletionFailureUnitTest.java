package com.ssafy.apseogage.financial.datasource.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.datasource.domain.AdapterExposure;
import com.ssafy.apseogage.financial.datasource.domain.SourceKind;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

class DataSourceCompletionFailureUnitTest {

	@Test
	void completionFailureMustNotTurnCommittedSuccessIntoFailure() {
		var guard = mock(IdempotencyGuard.class);
		var creator = mock(DataSourceCreator.class);
		var jdbc = mock(JdbcTemplate.class);
		var transaction = mock(TransactionTemplate.class);
		when(transaction.execute(any())).thenAnswer(call ->
				((TransactionCallback<?>) call.getArgument(0))
						.doInTransaction(mock(TransactionStatus.class)));
		var receipts = new DataSourceReceipts(jdbc, transaction, new ObjectMapper(), guard);
		var service = new DataSourceConnectService(creator, receipts);
		var command = new DataSourceConnectService.ConnectCommand(1, 2, null, SourceKind.LOAN,
				AdapterExposure.MOCK, ProviderCode.SSAFY_FINANCE, null, false, "v1", "key");
		var created = new DataSourceConnectService.ConnectResult("ds_created", SourceKind.LOAN,
				AdapterExposure.MOCK, null, Instant.parse("2026-09-21T00:00:00Z"));
		when(guard.reserve(anyLong(), anyString(), anyString())).thenReturn(Optional.empty());
		when(creator.create(command)).thenReturn(created);
		doThrow(new BusinessException(ErrorCode.SERVICE_UNAVAILABLE)).when(guard)
				.complete(anyLong(), anyString(), anyString(), anyString());

		assertThat(service.connect(command)).isEqualTo(created);
		verify(guard, never()).release(anyLong(), anyString(), anyString());
	}
}
