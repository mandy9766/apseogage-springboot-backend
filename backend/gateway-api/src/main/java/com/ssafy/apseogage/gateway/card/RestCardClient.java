package com.ssafy.apseogage.gateway.card;

import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import com.ssafy.apseogage.gateway.common.web.InternalRestSupport;
import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.function.Consumer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Simulation 의 카드 내부 API(CARD-01~04 신설 · CARD-06~08 기존)를 호출한다.
 *
 * <p>{@code RestRecurringCandidateClient}(438)를 복제했다. 다른 점은 하나 — <b>응답을 본문만이 아니라
 * 상태·{@code ETag} 와 함께 돌려준다</b>({@link Reply}). CARD-02 는 201, CARD-04 는 204, CARD-06 은
 * 202/200 이라 본문만으로는 공개 계약을 만들 수 없다.
 *
 * <p><b>외부가 보낸 내부 문맥 헤더는 사용하지 않는다.</b> 나가는 헤더는 {@link Scope} 값으로만 조립한다 —
 * 요청에서 복사하는 코드가 없으니 위조 헤더가 닿을 자리가 없다 (OQ-013 · 418 과 같은 방식).
 */
@Component
public class RestCardClient {
	private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
	private static final Duration READ_TIMEOUT = Duration.ofSeconds(15);
	/** CARD-06 동기 전수탐색·CARD-08 미리보기는 계산이 실린다. 438 의 bulk 와 같은 상한이다. */
	private static final Duration COMPUTE_READ_TIMEOUT = Duration.ofSeconds(30);
	/**
	 * Simulation 이 카드 경로에서 실제로 던지는 4xx 만 공개한다. 이 밖은 전부 {@code 503} 이다.
	 * {@code OVERLAPPING_EFFECTS_REQUIRE_CONFIRMATION}·{@code CARD_LIMIT_EXCEEDED} 는 {@code card.md} 에 있지만
	 * 어느 서비스도 던지지 않아 넣지 않았다 (Spec §제외 범위).
	 */
	private static final EnumSet<ErrorCode> PUBLIC_CARD_ERRORS = EnumSet.of(
			ErrorCode.VALIDATION_ERROR,
			ErrorCode.RESOURCE_NOT_FOUND,
			ErrorCode.OPTIMIZATION_NOT_FOUND,
			ErrorCode.VERSION_CONFLICT,
			ErrorCode.IDEMPOTENCY_KEY_REUSED,
			ErrorCode.CARD_LOCKED,
			ErrorCode.INVALID_EXECUTION_MONTHS,
			ErrorCode.LEGACY_CARD_RECONFIRMATION_REQUIRED,
			ErrorCode.INCOMPLETE_CARD_EXISTS,
			ErrorCode.SEARCH_SPACE_TOO_LARGE,
			ErrorCode.NO_SEARCHABLE_VARIABLE,
			ErrorCode.NO_VALID_PLACEMENT,
			ErrorCode.TWIN_NOT_READY);
	/** CARD-06 공개 본문에서 내부로 넘기는 필드. 이 밖의 것 — 특히 클라이언트가 넣은 범위 값 — 은 버린다. */
	private static final List<String> OPERATING_PROFILE_FIELDS =
			List.of("operatingPolicy", "autoPlace", "expectedScenarioVersion", "expectedTwinVersion");
	private static final EnumSet<ErrorCode> CARD_DETAIL_ERRORS = EnumSet.of(
			ErrorCode.INCOMPLETE_CARD_EXISTS, ErrorCode.INVALID_EXECUTION_MONTHS,
			ErrorCode.LEGACY_CARD_RECONFIRMATION_REQUIRED);

	public record Scope(long userId, long businessId, long storeId, String requestId) {}

	/** 내부 응답. {@code etag}·{@code body} 는 없을 수 있다 (204). */
	public record Reply(int status, String etag, JsonNode body) {}

	private final RestClient client;
	private final RestClient computeClient;
	private final ObjectMapper mapper;

	@Autowired
	public RestCardClient(@Value("${apseogage.simulation.base-url}") String baseUrl, ObjectMapper mapper) {
		this(baseUrl, mapper, CONNECT_TIMEOUT, READ_TIMEOUT, COMPUTE_READ_TIMEOUT);
	}

	RestCardClient(String baseUrl, ObjectMapper mapper, Duration connectTimeout,
			Duration readTimeout, Duration computeReadTimeout) {
		this.client = InternalRestSupport.client(baseUrl, connectTimeout, readTimeout);
		this.computeClient = InternalRestSupport.client(baseUrl, connectTimeout, computeReadTimeout);
		this.mapper = mapper;
	}

	/** CARD-01. 사업장 범위가 없어 사용자·호출자·요청 ID 만 싣는다. */
	public Reply presets(long userId, String requestId, String category, int page, int size) {
		String path = "/internal/card-presets?page=" + page + "&size=" + size
				+ (category == null ? "" : "&category=" + category);
		return exchange(client, headers -> {
			headers.set("X-Internal-Caller", "gateway-api");
			headers.set("X-User-Id", Long.toString(userId));
			headers.set("X-Request-Id", requestId);
		}, HttpMethod.GET, path, null, null, null);
	}

	public Reply addCard(Scope scope, String scenarioId, String ifMatch, String key, JsonNode body) {
		return exchange(client, scoped(scope), HttpMethod.POST,
				"/internal/scenarios/" + scenario(scenarioId) + "/cards", ifMatch, key, body);
	}

	public Reply patchCard(Scope scope, String scenarioId, String cardId, String ifMatch, JsonNode body) {
		return exchange(client, scoped(scope), HttpMethod.PATCH,
				"/internal/scenarios/" + scenario(scenarioId) + "/cards/" + card(cardId), ifMatch, null, body);
	}

	public Reply deleteCard(Scope scope, String scenarioId, String cardId, String ifMatch) {
		return exchange(client, scoped(scope), HttpMethod.DELETE,
				"/internal/scenarios/" + scenario(scenarioId) + "/cards/" + card(cardId), ifMatch, null, null);
	}

	/**
	 * CARD-06. 내부 Controller({@code OperatingProfileController})는 범위를 <b>본문 필드</b>로 받는다.
	 * 공개 본문에서 허용 필드만 골라 새 객체를 만들고 검증된 범위와 경로의 {@code scenarioId} 를 주입한다 —
	 * 클라이언트가 본문에 넣은 {@code businessId} 는 병합이 아니라 폐기된다. 헤더와 같은 화이트리스트 원칙이다.
	 */
	public Reply operatingProfile(Scope scope, String scenarioId, String key, JsonNode publicBody) {
		ObjectNode internal = mapper.createObjectNode();
		internal.put("businessId", scope.businessId());
		internal.put("storeId", scope.storeId());
		internal.put("scenarioId", scenario(scenarioId));
		if (publicBody != null && publicBody.isObject()) {
			for (String field : OPERATING_PROFILE_FIELDS) {
				if (publicBody.has(field)) internal.set(field, publicBody.get(field));
			}
		}
		return exchange(computeClient, scoped(scope), HttpMethod.POST, "/internal/operating-profiles", null, key, internal);
	}

	public Reply optimization(Scope scope, String optimizationId) {
		if (optimizationId == null || !optimizationId.matches("opt_[A-Za-z0-9]+")) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		}
		return exchange(client, scoped(scope), HttpMethod.GET,
				"/internal/optimizations/" + optimizationId + "?businessId=" + scope.businessId()
						+ "&storeId=" + scope.storeId(), null, null, null);
	}

	public Reply timeline(Scope scope, String scenarioId, JsonNode body) {
		return exchange(client, scoped(scope), HttpMethod.PATCH,
				"/internal/scenarios/" + scenario(scenarioId) + "/timeline", null, null, body);
	}

	public Reply preview(Scope scope, String scenarioId, JsonNode body) {
		return exchange(computeClient, scoped(scope), HttpMethod.POST,
				"/internal/scenarios/" + scenario(scenarioId) + "/preview", null, null, body);
	}

	private static Consumer<HttpHeaders> scoped(Scope scope) {
		return headers -> {
			headers.set("X-Internal-Caller", "gateway-api");
			headers.set("X-User-Id", Long.toString(scope.userId()));
			headers.set("X-Business-Id", Long.toString(scope.businessId()));
			headers.set("X-Store-Id", Long.toString(scope.storeId()));
			headers.set("X-Request-Id", scope.requestId());
		};
	}

	private Reply exchange(RestClient transport, Consumer<HttpHeaders> context, HttpMethod method, String path,
			String ifMatch, String key, JsonNode body) {
		try {
			var request = transport.method(method).uri(path).headers(context);
			if (ifMatch != null) request.header(HttpHeaders.IF_MATCH, ifMatch);
			if (key != null) request.header("Idempotency-Key", key);
			if (body != null) request.body(body);
			ResponseEntity<String> response = request.retrieve().toEntity(String.class);
			String raw = response.getBody();
			JsonNode node = raw == null || raw.isBlank() ? null : mapper.readTree(raw);
			return new Reply(response.getStatusCode().value(), response.getHeaders().getETag(), node);
		} catch (HttpClientErrorException e) {
			throw InternalRestSupport.mapped(e, mapper, PUBLIC_CARD_ERRORS, CARD_DETAIL_ERRORS);
		} catch (RestClientException e) {
			throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
		} catch (BusinessException e) {
			throw e;
		} catch (RuntimeException e) {
			throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
		}
	}

	private static String scenario(String value) {
		if (value == null || !value.matches("scn_[A-Za-z0-9]+")) throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		return value;
	}

	private static String card(String value) {
		if (value == null || !value.matches("card_[A-Za-z0-9]+")) throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		return value;
	}
}
