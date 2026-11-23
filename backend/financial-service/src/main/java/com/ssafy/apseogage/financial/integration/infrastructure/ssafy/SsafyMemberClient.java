package com.ssafy.apseogage.financial.integration.infrastructure.ssafy;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.ssafy.apseogage.financial.integration.domain.IntegrationErrorType;
import com.ssafy.apseogage.financial.integration.domain.IntegrationException;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.integration.domain.SecretText;
import com.ssafy.apseogage.financial.integration.infrastructure.config.IntegrationProperties;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * 계정 API — {@code userKey} 발급·조회 (SSAFY 금융망 API 개발 가이드 §2.2).
 *
 * <p><b>{@code userKey} 는 따로 발급받아 보관하는 값이 아니다.</b> {@code apiKey} 와
 * {@code userId}(이메일)만 있으면 여기서 얻는다.
 * <ul>
 *   <li>{@code POST /member/search} — 요청 {@code userId}, {@code apiKey} → 응답에 {@code userKey}</li>
 *   <li>{@code POST /member} — 계정이 없을 때 생성. 응답에 {@code userKey}</li>
 * </ul>
 *
 * <p>업무 API 와 달리 <b>본문에 공통 {@code Header} 를 넣지 않는다.</b> 그래서
 * {@link SsafyFinanceClient} 를 재사용하지 않고 자기 RestClient 를 갖는다 —
 * 재사용하면 "userKey 를 얻으려면 userKey 가 필요한" 순환이 생긴다.
 *
 * <p>응답 판정 규칙은 {@link SsafyResponses} 로 업무 API 와 공유한다.
 */
public class SsafyMemberClient {

	private static final String PATH_SEARCH = "/member/search";
	private static final String PATH_CREATE = "/member";

	private final RestClient restClient;
	private final ObjectMapper objectMapper;
	private final IntegrationProperties.Ssafy config;

	public SsafyMemberClient(IntegrationProperties.Ssafy config, ObjectMapper objectMapper) {
		this.config = config;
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
	 * {@code userId} 의 {@code userKey} 를 가져온다. 계정이 없으면 만들어서 가져온다.
	 *
	 * <p>순서가 <b>조회 먼저</b>다. 생성 먼저 하면 이미 있는 계정에 E4002 가 나고,
	 * 그 응답에는 {@code userKey} 가 없어서 결국 조회를 한 번 더 해야 한다.
	 *
	 * <p>E4002(이미 존재)로 되돌아오는 경로도 남겨 둔다 — 조회와 생성 사이에 다른
	 * 실행이 같은 계정을 만들 수 있다.
	 */
	public SecretText issueOrFetchUserKey(String userId) {
		requireUserId(userId);
		try {
			return userKeyOf(search(userId), PATH_SEARCH);
		}
		catch (IntegrationException e) {
			if (e.type() != IntegrationErrorType.MEMBER_NOT_FOUND) {
				throw e;
			}
		}

		try {
			return userKeyOf(create(userId), PATH_CREATE);
		}
		catch (IntegrationException e) {
			if (e.type() != IntegrationErrorType.MEMBER_ALREADY_EXISTS) {
				throw e;
			}
			// 조회~생성 사이에 누군가 먼저 만들었다. 한 번 더 조회하면 끝난다.
			return userKeyOf(search(userId), PATH_SEARCH);
		}
	}

	/** 계정 조회 (§2.2.2). 없으면 {@link IntegrationErrorType#MEMBER_NOT_FOUND} 로 던진다. */
	public JsonNode search(String userId) {
		requireUserId(userId);
		return execute(PATH_SEARCH, Map.of("userId", userId, "apiKey", config.apiKey()));
	}

	/** 계정 생성 (§2.2.1). */
	public JsonNode create(String userId) {
		requireUserId(userId);
		return execute(PATH_CREATE, Map.of("apiKey", config.apiKey(), "userId", userId));
	}

	private SecretText userKeyOf(JsonNode response, String path) {
		JsonNode userKey = response.get("userKey");
		if (userKey == null || userKey.asText().isBlank()) {
			throw new IntegrationException(IntegrationErrorType.UNKNOWN, ProviderCode.SSAFY_FINANCE, null,
					"계정 응답에 userKey 가 없다: path=" + path);
		}
		return SecretText.of(userKey.asText());
	}

	private JsonNode execute(String path, Map<String, Object> body) {
		Map<String, Object> payload = new LinkedHashMap<>(body);
		ResponseEntity<String> response;
		try {
			response = restClient.post()
					.uri(path)
					.body(payload)
					.retrieve()
					.onStatus(status -> true, (request, res) -> {
					})
					.toEntity(String.class);
		}
		catch (RestClientException e) {
			// 원인 예외를 감싸지 않는다 — 구현에 따라 요청 본문(= apiKey)이 메시지에 붙는다.
			throw new IntegrationException(IntegrationErrorType.TRANSPORT, ProviderCode.SSAFY_FINANCE, null,
					"SSAFY 계정 API 호출 실패: path=" + path + ", cause=" + e.getClass().getSimpleName());
		}

		JsonNode root = SsafyResponses.parse(objectMapper, response.getBody(), path);
		SsafyResponses.verify(root, path, response.getStatusCode().value());
		return root;
	}

	private static void requireUserId(String userId) {
		if (userId == null || userId.isBlank()) {
			throw new IntegrationException(IntegrationErrorType.REQUEST_INVALID, ProviderCode.SSAFY_FINANCE, null,
					"SSAFY_FINANCE_USER_ID 가 비어 있다 — userKey 를 발급받을 수 없다 (§2.2)");
		}
	}
}
