package com.ssafy.apseogage.financial.integration.infrastructure.ssafy;

import com.ssafy.apseogage.financial.integration.domain.IntegrationErrorType;
import java.util.Map;

/**
 * 제공자 응답코드 → 우리 처리 분기 (SSAFY 금융망 API 개발 가이드 §3).
 *
 * <p>여기 없는 코드는 {@link IntegrationErrorType#UNKNOWN} 이다. 모르는 코드를
 * "재시도하면 되는 것" 으로 취급하지 않는다.
 *
 * <p>에러코드 전문을 옮겨 적지 않는다 — 분기에 실제로 쓰는 것만 둔다.
 */
final class SsafyErrorCodes {

	private static final Map<String, IntegrationErrorType> MAPPING = Map.ofEntries(
			// 헤더 검증 (§2.3.1 에러코드 목록)
			Map.entry("H1000", IntegrationErrorType.REQUEST_INVALID),
			Map.entry("H1001", IntegrationErrorType.REQUEST_INVALID),
			Map.entry("H1002", IntegrationErrorType.REQUEST_INVALID),
			Map.entry("H1003", IntegrationErrorType.REQUEST_INVALID),
			Map.entry("H1004", IntegrationErrorType.REQUEST_INVALID),
			Map.entry("H1005", IntegrationErrorType.REQUEST_INVALID),
			Map.entry("H1006", IntegrationErrorType.REQUEST_INVALID),
			Map.entry("H1010", IntegrationErrorType.REQUEST_INVALID),
			// 채번 중복 — 새 번호로 재시도한다
			Map.entry("H1007", IntegrationErrorType.DUPLICATE_TRANSACTION_NO),
			// 자격증명 — 재시도해도 소용없다. 재연결이 필요하다
			Map.entry("H1008", IntegrationErrorType.CREDENTIAL_INVALID),
			Map.entry("H1009", IntegrationErrorType.CREDENTIAL_INVALID),
			Map.entry("E4004", IntegrationErrorType.CREDENTIAL_INVALID),
			// 계정 API (§2.2) — userKey 부트스트랩의 분기 조건이다
			Map.entry("E4001", IntegrationErrorType.REQUEST_INVALID),
			Map.entry("E4002", IntegrationErrorType.MEMBER_ALREADY_EXISTS),
			Map.entry("E4003", IntegrationErrorType.MEMBER_NOT_FOUND),
			// 계좌·조회 파라미터 (§2.4.12 에러코드 목록)
			Map.entry("A1003", IntegrationErrorType.REQUEST_INVALID),
			Map.entry("A1004", IntegrationErrorType.REQUEST_INVALID),
			Map.entry("A1005", IntegrationErrorType.REQUEST_INVALID),
			Map.entry("A1006", IntegrationErrorType.REQUEST_INVALID),
			Map.entry("A1007", IntegrationErrorType.REQUEST_INVALID),
			// 1원 인증 (§2.9.2 에러코드 목록) — 화면 안내 문구가 갈리므로 구분한다
			Map.entry("A1086", IntegrationErrorType.VERIFICATION_NOT_FOUND),
			Map.entry("A1087", IntegrationErrorType.VERIFICATION_EXPIRED),
			Map.entry("A1088", IntegrationErrorType.VERIFICATION_MISMATCH),
			Map.entry("A1090", IntegrationErrorType.VERIFICATION_MISMATCH));

	private SsafyErrorCodes() {
	}

	static IntegrationErrorType typeOf(String responseCode) {
		return MAPPING.getOrDefault(responseCode, IntegrationErrorType.UNKNOWN);
	}

	/** 정상 응답 코드. */
	static boolean success(String responseCode) {
		return "H0000".equals(responseCode);
	}
}
