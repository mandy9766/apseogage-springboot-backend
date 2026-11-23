package com.ssafy.apseogage.financial.datasource.presentation;

import com.ssafy.apseogage.financial.datasource.application.DataSourceReconnectService.ReconnectResult;
import java.time.OffsetDateTime;

/**
 * DS-04 응답.
 *
 * <p>{@code nextAction} 은 계약상 언제나 {@code START_INCREMENTAL_SYNC} 다.
 * 재연결 성공 후 증분 수집은 {@code SYNC-01} 로 따로 시작한다.
 */
public record ReconnectResponse(
		String dataSourceId,
		String type,
		String status,
		String adapterMode,
		String displayName,
		String accountNumberMasked,
		String nextAction,
		OffsetDateTime reconnectedAt) {

	private static final String NEXT_ACTION = "START_INCREMENTAL_SYNC";

	public static ReconnectResponse of(ReconnectResult result, String displayName) {
		return new ReconnectResponse(
				result.dataSourceId(),
				result.type().name(),
				"CONNECTED",
				result.adapterMode().name(),
				displayName,
				result.accountNumberMasked(),
				NEXT_ACTION,
				DataSourceResponse.offset(result.reconnectedAt()));
	}
}
