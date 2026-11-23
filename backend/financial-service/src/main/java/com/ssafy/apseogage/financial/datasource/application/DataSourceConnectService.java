package com.ssafy.apseogage.financial.datasource.application;

import com.ssafy.apseogage.financial.datasource.domain.AdapterExposure;
import com.ssafy.apseogage.financial.datasource.domain.SourceKind;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import java.time.Instant;
import org.springframework.stereotype.Service;

/** DS-02/04 writes and replay responses share a durable database transaction. */
@Service
public class DataSourceConnectService {

	/** 멱등 키 네임스페이스. DS-04 와 섞이지 않게 한다. */
	static final String OPERATION = "ds-connect";

	private final DataSourceCreator writer;
	private final DataSourceReceipts receipts;

	public DataSourceConnectService(DataSourceCreator writer, DataSourceReceipts receipts) {
		this.writer = writer;
		this.receipts = receipts;
	}

	public ConnectResult connect(ConnectCommand command) {
		return connect(command, null);
	}

	public ConnectResult connect(ConnectCommand command, String authorizationCode) {
		return receipts.execute(command.businessId(), OPERATION, command.idempotencyKey(),
				command, authorizationCode, ConnectResult.class, () -> writer.create(command),
				ConnectResult::dataSourceId);
	}

	public record ConnectCommand(
			long businessId,
			long userId,
			Long storeId,
			SourceKind kind,
			AdapterExposure adapterMode,
			ProviderCode provider,
			String ownershipVerificationId,
			boolean hasAuthorizationCode,
			String seedVersion,
			String idempotencyKey) {
	}

	/** DS-02 응답. {@code nextAction} 은 언제나 {@code START_INITIAL_SYNC} 라 담지 않는다. */
	public record ConnectResult(
			String dataSourceId,
			SourceKind type,
			AdapterExposure adapterMode,
			String accountNumberMasked,
			Instant createdAt) {
	}
}
