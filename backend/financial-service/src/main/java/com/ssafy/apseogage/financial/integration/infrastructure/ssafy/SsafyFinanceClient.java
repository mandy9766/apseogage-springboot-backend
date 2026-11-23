package com.ssafy.apseogage.financial.integration.infrastructure.ssafy;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.ssafy.apseogage.financial.integration.domain.IntegrationErrorType;
import com.ssafy.apseogage.financial.integration.domain.IntegrationException;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.integration.domain.ProviderCredential;
import com.ssafy.apseogage.financial.integration.infrastructure.config.IntegrationProperties;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * SSAFY 금융망 API 저수준 호출.
 *
 * <p>전 API 가 {@code POST} 이고 인증이 <b>본문 안 {@code Header} 키</b>에 들어간다
 * (§2.3.1). 그래서 이 클래스가 하는 일은 세 가지다 — 본문 조립, 응답코드 판정,
 * 그리고 예외 메시지에 자격증명이 섞이지 않게 하는 것.
 *
 * <p>HTTP 상태로 성공을 판정하지 않는다. 제공자가 오류를 200 으로 돌려줄 수 있고
 * 반대로 4xx 본문에 판정에 필요한 코드가 들어 있으므로 {@code Header.responseCode} 를 본다.
 */
public class SsafyFinanceClient {

	private final RestClient restClient;
	private final ObjectMapper objectMapper;
	private final SsafyHeaderFactory headerFactory;
	private final IntegrationProperties.Ssafy config;

	public SsafyFinanceClient(IntegrationProperties.Ssafy config, SsafyHeaderFactory headerFactory,
			ObjectMapper objectMapper) {
		this.config = config;
		this.headerFactory = headerFactory;
		this.objectMapper = objectMapper;

		SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(config.connectTimeout());
		factory.setReadTimeout(config.readTimeout());

		this.restClient = RestClient.builder()
				.baseUrl(config.baseUrl())
				.requestFactory(factory)
				.defaultHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
				.build();
	}

	/**
	 * 공통 Header 를 포함한 업무 API 호출.
	 *
	 * @param path {@code baseUrl} 뒤에 붙는 경로. {@code /edu} 는 호출자가 붙인다
	 * @param apiName 공통 Header 의 {@code apiName}. path 의 마지막 조각과 같다
	 * @param body Header 를 뺀 업무 파라미터. 없으면 null
	 */
	public JsonNode call(String path, String apiName, Map<String, Object> body, ProviderCredential credential) {
		return call(path, apiName, body, headerFactory.create(apiName, credential));
	}

	/** H1007 재현처럼 Header 를 직접 만들어야 할 때. */
	public JsonNode call(String path, String apiName, Map<String, Object> body, Map<String, String> header) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("Header", header);
		if (body != null) {
			payload.putAll(body);
		}
		return execute(path, payload);
	}

	private JsonNode execute(String path, Map<String, Object> payload) {
		ResponseEntity<String> response;
		try {
			response = restClient.post()
					.uri(path)
					.body(payload)
					.retrieve()
					// 4xx/5xx 본문에도 responseCode 가 있다. 기본 예외 변환을 끄고 직접 판정한다.
					.onStatus(status -> true, (request, res) -> {
					})
					.toEntity(String.class);
		}
		catch (RestClientException e) {
			// 원인 예외를 그대로 감싸지 않는다 — 구현에 따라 요청 본문(= apiKey, userKey)이
			// 메시지에 붙을 수 있다. 클래스 이름만 남긴다.
			throw new IntegrationException(IntegrationErrorType.TRANSPORT, ProviderCode.SSAFY_FINANCE, null,
					"SSAFY 금융망 호출 실패: path=" + path + ", cause=" + e.getClass().getSimpleName());
		}

		JsonNode root = SsafyResponses.parse(objectMapper, response.getBody(), path);
		SsafyResponses.verify(root, path, response.getStatusCode().value());
		return root;
	}

	public IntegrationProperties.Ssafy config() {
		return config;
	}

	public SsafyHeaderFactory headerFactory() {
		return headerFactory;
	}
}
