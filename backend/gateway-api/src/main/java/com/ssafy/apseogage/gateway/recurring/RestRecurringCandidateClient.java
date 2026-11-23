package com.ssafy.apseogage.gateway.recurring;

import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import com.ssafy.apseogage.gateway.common.web.InternalRestSupport;
import java.time.Duration;
import java.util.EnumSet;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Financial FIN-I05~07을 호출한다. 외부가 보낸 내부 문맥 헤더는 사용하지 않는다. */
@Component
public class RestRecurringCandidateClient {
	private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
	private static final Duration READ_TIMEOUT = Duration.ofSeconds(15);
	private static final Duration BULK_READ_TIMEOUT = Duration.ofSeconds(30);
	private static final EnumSet<ErrorCode> PUBLIC_REC_ERRORS = EnumSet.of(
			ErrorCode.VALIDATION_ERROR,
			ErrorCode.CANDIDATE_NOT_FOUND,
			ErrorCode.CANDIDATE_ALREADY_PROCESSED,
			ErrorCode.IDEMPOTENCY_KEY_REUSED);

	public record Scope(long userId, long businessId, long storeId, String requestId) {}

	private final RestClient client;
	private final RestClient bulkClient;
	private final ObjectMapper mapper;

	@Autowired
	public RestRecurringCandidateClient(@Value("${apseogage.financial.base-url}") String baseUrl,
			ObjectMapper mapper) {
		this(baseUrl, mapper, CONNECT_TIMEOUT, READ_TIMEOUT, BULK_READ_TIMEOUT);
	}

	RestRecurringCandidateClient(String baseUrl, ObjectMapper mapper, Duration connectTimeout,
			Duration readTimeout, Duration bulkReadTimeout) {
		this.client = InternalRestSupport.client(baseUrl, connectTimeout, readTimeout);
		this.bulkClient = InternalRestSupport.client(baseUrl, connectTimeout, bulkReadTimeout);
		this.mapper = mapper;
	}

	public JsonNode list(Scope scope, String status, int page, int size) {
		String path = "/internal/stores/" + scope.storeId() + "/recurring-candidates?page=" + page + "&size=" + size
				+ (status == null ? "" : "&status=" + status);
		return exchange(scope, HttpMethod.GET, path, null, null);
	}

	public JsonNode decide(Scope scope, String candidateId, JsonNode body) {
		return exchange(scope, HttpMethod.PATCH, "/internal/stores/" + scope.storeId()
				+ "/recurring-candidates/" + segment(candidateId), null, body);
	}

	public JsonNode bulkConfirm(Scope scope, String key, JsonNode body) {
		return exchange(bulkClient, scope, HttpMethod.POST, "/internal/stores/" + scope.storeId()
				+ "/recurring-candidates/bulk-confirm", key, body);
	}

	private JsonNode exchange(Scope scope, HttpMethod method, String path, String key, JsonNode body) {
		return exchange(client, scope, method, path, key, body);
	}

	private JsonNode exchange(RestClient transport, Scope scope, HttpMethod method, String path,
			String key, JsonNode body) {
		try {
			var request = transport.method(method).uri(path)
					.header("X-Internal-Caller", "gateway-api")
					.header("X-User-Id", Long.toString(scope.userId()))
					.header("X-Business-Id", Long.toString(scope.businessId()))
					.header("X-Store-Id", Long.toString(scope.storeId()))
					.header("X-Request-Id", scope.requestId());
			if (key != null) request.header("Idempotency-Key", key);
			if (body != null) request.body(body);
			String response = request.retrieve().body(String.class);
			if (response == null) throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
			return mapper.readTree(response);
		} catch (HttpClientErrorException e) {
			throw InternalRestSupport.mapped(e, mapper, PUBLIC_REC_ERRORS);
		} catch (RestClientException e) {
			throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
		} catch (BusinessException e) {
			throw e;
		} catch (RuntimeException e) {
			throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
		}
	}

	private static String segment(String value) {
		if (value == null || !value.matches("rp_[A-Za-z0-9]+")) throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		return value;
	}
}
