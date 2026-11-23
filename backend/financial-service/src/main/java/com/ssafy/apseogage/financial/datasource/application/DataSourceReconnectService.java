package com.ssafy.apseogage.financial.datasource.application;

import com.ssafy.apseogage.financial.datasource.domain.AdapterExposure;
import com.ssafy.apseogage.financial.datasource.domain.SourceKind;
import java.time.Instant;
import org.springframework.stereotype.Service;

/** DS-02/04 writes and replay responses share a durable database transaction. */
@Service
public class DataSourceReconnectService {

	/** 멱등 키 네임스페이스. DS-02 와 섞이지 않게 한다. */
	static final String OPERATION = "ds-reconnect";

	private final DataSourceReconnector writer;
	private final DataSourceReceipts receipts;

	public DataSourceReconnectService(DataSourceReconnector writer, DataSourceReceipts receipts) {
		this.writer = writer;
		this.receipts = receipts;
	}

	public ReconnectResult reconnect(ReconnectCommand command) {
		return reconnect(command, null);
	}

	public ReconnectResult reconnect(ReconnectCommand command, String authorizationCode) {
		return receipts.execute(command.businessId(), OPERATION, command.idempotencyKey(),
				command, authorizationCode, ReconnectResult.class, () -> writer.reconnect(command),
				ReconnectResult::dataSourceId);
	}

	public record ReconnectCommand(
			long businessId,
			long userId,
			String dataSourceId,
			String ownershipVerificationId,
			boolean hasAuthorizationCode,
			AdapterExposure adapterMode,
			String exchangedExternalLoanId,
			String idempotencyKey) {
	}

	/** DS-04 응답. {@code nextAction} 은 언제나 {@code START_INCREMENTAL_SYNC} 라 담지 않는다. */
	public record ReconnectResult(
			String dataSourceId,
			SourceKind type,
			AdapterExposure adapterMode,
			String accountNumberMasked,
			Instant reconnectedAt) {
	}
}
