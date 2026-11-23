package com.ssafy.apseogage.financial.integration.infrastructure.ssafy;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.ssafy.apseogage.financial.integration.domain.IntegrationErrorType;
import com.ssafy.apseogage.financial.integration.domain.IntegrationException;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;

/**
 * SSAFY 응답 판정을 한 곳에 둔다.
 *
 * <p>업무 API({@link SsafyFinanceClient})와 계정 API({@link SsafyMemberClient})는 요청 형태가
 * 다르다 — 업무 API 는 본문에 공통 {@code Header} 를 넣고 계정 API 는 넣지 않는다 (§2.2).
 * 그러나 <b>성공·실패 판정 규칙은 같다</b>. 둘로 나뉘면 한쪽만 고쳐진다.
 */
final class SsafyResponses {

	private SsafyResponses() {
	}

	static JsonNode parse(ObjectMapper objectMapper, String body, String path) {
		if (body == null || body.isBlank()) {
			throw new IntegrationException(IntegrationErrorType.UNKNOWN, ProviderCode.SSAFY_FINANCE, null,
					"빈 응답: path=" + path);
		}
		try {
			return objectMapper.readTree(body);
		}
		catch (JacksonException e) {
			throw new IntegrationException(IntegrationErrorType.UNKNOWN, ProviderCode.SSAFY_FINANCE, null,
					"응답 JSON 파싱 실패: path=" + path);
		}
	}

	/**
	 * 응답코드가 정상이 아니면 던진다.
	 *
	 * <p>HTTP 상태로 판정하지 않는다 — 제공자가 오류를 200 으로 돌려줄 수 있고, 반대로
	 * 4xx 본문에 판정에 필요한 코드가 들어 있다.
	 */
	static void verify(JsonNode root, String path, int httpStatus) {
		String responseCode = readResponseCode(root);
		if (responseCode == null) {
			throw new IntegrationException(IntegrationErrorType.UNKNOWN, ProviderCode.SSAFY_FINANCE, null,
					"응답에 responseCode 가 없다: path=" + path + ", httpStatus=" + httpStatus);
		}
		if (!SsafyErrorCodes.success(responseCode)) {
			throw new IntegrationException(SsafyErrorCodes.typeOf(responseCode), ProviderCode.SSAFY_FINANCE,
					responseCode, "SSAFY 금융망 오류: path=" + path + ", code=" + responseCode);
		}
	}

	/**
	 * 업무 API 는 {@code Header.responseCode} 를, 오류는 최상위에도 둘 수 있다 (§3.1).
	 * 계정 API(§2.2) 성공 응답에는 코드가 아예 없으므로 {@code userId} 존재로 판정한다.
	 */
	static String readResponseCode(JsonNode root) {
		JsonNode header = root.get("Header");
		if (header != null && header.hasNonNull("responseCode")) {
			return header.get("responseCode").asText();
		}
		if (root.hasNonNull("responseCode")) {
			return root.get("responseCode").asText();
		}
		return root.hasNonNull("userId") ? "H0000" : null;
	}
}
