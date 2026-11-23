package com.ssafy.apseogage.financial.datasource.presentation;

import com.ssafy.apseogage.financial.datasource.application.DataSourceDisconnectService.DisconnectResult;
import java.util.List;

/**
 * DS-05 응답.
 *
 * @param credentialRevoked 저장된 연결정보 폐기 여부. 계좌 경로는 저장하는 자격증명이
 *        없어(OI-005 Q1 = D) 폐기할 것이 없으므로 {@code true} 다
 */
public record DisconnectResponse(
		String dataSourceId,
		String status,
		DataRetentionResponse dataRetention,
		boolean credentialRevoked) {

	public static DisconnectResponse of(DisconnectResult result) {
		return new DisconnectResponse(
				result.dataSourceId(),
				result.status().name(),
				new DataRetentionResponse(result.keptTransactions(),
						result.affectedFeatures(), result.dataRetentionPolicy()),
				result.credentialRevoked());
	}

	/**
	 * @param keptTransactions 보존되는 거래 건수. {@code keepData} 와 무관한 <b>실제 값</b>이다 (D-10)
	 * @param policy 보존 정책 안내. 기간을 담지 않는다 (OI-027)
	 */
	public record DataRetentionResponse(
			long keptTransactions,
			List<String> affectedFeatures,
			String policy) {
	}
}
