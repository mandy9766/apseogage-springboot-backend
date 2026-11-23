package com.ssafy.apseogage.financial.datasource.presentation;

import com.ssafy.apseogage.financial.datasource.application.DataSourceConnectService.ConnectResult;
import java.time.OffsetDateTime;

/**
 * DS-02 응답.
 *
 * <p>{@code nextAction} 은 계약상 <b>언제나</b> {@code START_INITIAL_SYNC} 다. 상수로 둔다 —
 * 이 API 는 Initial Sync 를 시작하지 않고, 사용자가 결과를 확인한 뒤 {@code SYNC-01} 로
 * 따로 시작한다.
 */
public record ConnectResponse(
		String dataSourceId,
		String type,
		String status,
		String adapterMode,
		String seedVersion,
		String displayName,
		String accountNumberMasked,
		String nextAction,
		OffsetDateTime createdAt) {

	private static final String NEXT_ACTION = "START_INITIAL_SYNC";

	public static ConnectResponse of(ConnectResult result, String displayName, String seedVersion) {
		return new ConnectResponse(
				result.dataSourceId(),
				result.type().name(),
				// 소유 확인이 끝난 신규 소스는 언제나 CONNECTED 다 (ds.md DS-02).
				"CONNECTED",
				result.adapterMode().name(),
				seedVersion,
				displayName,
				result.accountNumberMasked(),
				NEXT_ACTION,
				DataSourceResponse.offset(result.createdAt()));
	}
}
