package com.ssafy.apseogage.gateway.ai;

import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import java.net.http.HttpClient;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.EnumSet;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * {@code AI-06}·{@code AI-11}·{@code AI-14}·{@code AI-15} 내부 호출
 * ({@code S15P21A308-443}).
 *
 * <p><b>대상 서비스가 둘이다.</b> {@code AI-15}(진단 요약)는 Financial 이 소유하고 나머지
 * 셋은 Simulation 이다. 한 클래스에 모으는 것은 <b>업무가 하나</b>이기 때문이다 — 화면의
 * "AI 에게 물어보기"는 네 경로를 함께 쓴다. 서비스별로 나누면 같은 규칙(예산·오류 허용
 * 목록·헤더)을 두 곳에 적게 된다.
 *
 * <h2>읽기 상한이 경로마다 다른 이유</h2>
 *
 * <p>이 넷은 <b>LLM 을 동기로 기다리는 경로</b>다. 계약이 예산을 정해 뒀고, Gateway 상한이
 * 그보다 짧으면 <b>하류는 예산 안에 성공했는데 Gateway 가 먼저 끊어</b> 사용자는 실패를
 * 본다. LLM 호출 비용은 이미 지불된 뒤다.
 *
 * <p>반대로 무한정 길게 두지도 않는다. 예산을 넘겨도 응답하지 않는 것은 하류의 결함이고,
 * 그때 Gateway 가 커넥션을 붙잡고 있을 이유가 없다.
 *
 * <h2>외부가 보낸 내부 문맥 헤더는 쓰지 않는다</h2>
 *
 * <p>{@code X-Business-Id} 같은 헤더는 <b>Gateway 가 판정한 값으로 새로 채운다.</b>
 * 외부가 보낸 것을 그대로 넘기면 헤더 하나로 남의 사업장을 조회할 수 있다.
 */
@Component
public class RestAiClient {

	private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);

	/** {@code AI-14} — DB 조회뿐이다. LLM 을 부르지 않는다. */
	private static final Duration CONTEXT_READ_TIMEOUT = Duration.ofSeconds(15);

	/** {@code AI-11} — 계약 예산 40초({@code ResponseBudget.TOTAL}) + 여유분. */
	private static final Duration QUESTION_READ_TIMEOUT = Duration.ofSeconds(45);

	/** {@code AI-06}(생성 15초 + 재생성 8초) · {@code AI-15}(예산 25초) + 여유분. */
	private static final Duration NARRATION_READ_TIMEOUT = Duration.ofSeconds(30);

	/**
	 * 계약이 각 업무에 정해 둔 오류만 통과시킨다.
	 *
	 * <p>여기 없는 코드는 {@code SERVICE_UNAVAILABLE} 로 덮는다. 하류 오류를 그대로 흘리면
	 * 내부 구조가 새어 나가고, 클라이언트가 계약에 없는 코드를 보고 분기하게 된다.
	 */
	private static final EnumSet<ErrorCode> CONTEXT_ERRORS = EnumSet.of(
			ErrorCode.RESOURCE_NOT_FOUND,
			ErrorCode.TWIN_NOT_READY,
			ErrorCode.AI_UNAVAILABLE);

	private static final EnumSet<ErrorCode> QUESTION_ERRORS = EnumSet.of(
			ErrorCode.VALIDATION_ERROR,
			ErrorCode.RESOURCE_NOT_FOUND,
			ErrorCode.VERSION_CONFLICT,
			ErrorCode.TWIN_NOT_READY,
			ErrorCode.QUESTION_OUT_OF_SCOPE,
			ErrorCode.AI_CAPABILITY_UNAVAILABLE,
			ErrorCode.AI_RATE_LIMITED,
			ErrorCode.AI_UNAVAILABLE);

	private static final EnumSet<ErrorCode> EXPLANATION_ERRORS = EnumSet.of(
			ErrorCode.RESULT_NOT_FOUND,
			ErrorCode.EXPLANATION_NOT_AVAILABLE_FOR_PREVIEW,
			ErrorCode.AI_UNAVAILABLE);

	private static final EnumSet<ErrorCode> DIAGNOSTICS_ERRORS = EnumSet.of(
			ErrorCode.VALIDATION_ERROR,
			ErrorCode.RESOURCE_NOT_FOUND,
			ErrorCode.TWIN_NOT_READY,
			ErrorCode.AI_RATE_LIMITED,
			ErrorCode.AI_UNAVAILABLE);

	/** 검증된 내부 문맥. 외부 입력이 아니다. */
	public record Scope(long userId, long businessId, long storeId, String requestId) {
	}

	private final RestClient context;
	private final RestClient question;
	private final RestClient narration;
	private final RestClient financial;
	private final ObjectMapper mapper;

	@Autowired
	public RestAiClient(
			@Value("${apseogage.simulation.base-url}") String simulationBaseUrl,
			@Value("${apseogage.financial.base-url}") String financialBaseUrl,
			ObjectMapper mapper) {
		this(simulationBaseUrl, financialBaseUrl, mapper,
				CONNECT_TIMEOUT, CONTEXT_READ_TIMEOUT, QUESTION_READ_TIMEOUT, NARRATION_READ_TIMEOUT);
	}

	RestAiClient(String simulationBaseUrl, String financialBaseUrl, ObjectMapper mapper,
			Duration connectTimeout, Duration contextTimeout, Duration questionTimeout,
			Duration narrationTimeout) {
		this.context = client(simulationBaseUrl, connectTimeout, contextTimeout);
		this.question = client(simulationBaseUrl, connectTimeout, questionTimeout);
		this.narration = client(simulationBaseUrl, connectTimeout, narrationTimeout);
		this.financial = client(financialBaseUrl, connectTimeout, narrationTimeout);
		this.mapper = mapper;
	}

	/** {@code AI-14} 질의 가능 범위. */
	public JsonNode context(Scope scope, String scenarioId) {
		String path = "/internal/stores/" + scope.storeId() + "/ai/context"
				+ (scenarioId == null ? "" : "?scenarioId=" + encode(scenarioId));
		return exchange(context, scope, HttpMethod.GET, path, null, CONTEXT_ERRORS);
	}

	/** {@code AI-11} 질문 전송. */
	public JsonNode ask(Scope scope, JsonNode body) {
		return exchange(question, scope, HttpMethod.POST,
				"/internal/stores/" + scope.storeId() + "/ai/questions", body, QUESTION_ERRORS);
	}

	/** {@code AI-06} 시뮬레이션 결과 설명. */
	public JsonNode explanation(Scope scope, String resultId) {
		return exchange(narration, scope, HttpMethod.GET,
				"/internal/stores/" + scope.storeId() + "/simulation-results/" + resultId + "/explanation",
				null, EXPLANATION_ERRORS);
	}

	/** {@code AI-15} 내 가게 진단 요약. <b>Financial 이 소유한다.</b> */
	public JsonNode diagnosticsSummary(Scope scope, String month, String period) {
		StringBuilder query = new StringBuilder();
		if (month != null) {
			query.append("month=").append(encode(month));
		}
		if (period != null) {
			query.append(query.isEmpty() ? "" : "&").append("period=").append(encode(period));
		}
		String path = "/internal/stores/" + scope.storeId() + "/diagnostics/summary"
				+ (query.isEmpty() ? "" : "?" + query);
		return exchange(financial, scope, HttpMethod.GET, path, null, DIAGNOSTICS_ERRORS);
	}

	private JsonNode exchange(
			RestClient transport, Scope scope, HttpMethod method, String path, JsonNode body,
			EnumSet<ErrorCode> allowedErrors) {
		try {
			var request = transport.method(method).uri(path)
					.header("X-Internal-Caller", "gateway-api")
					.header("X-User-Id", Long.toString(scope.userId()))
					.header("X-Business-Id", Long.toString(scope.businessId()))
					.header("X-Store-Id", Long.toString(scope.storeId()))
					.header("X-Request-Id", scope.requestId());
			if (body != null) {
				request.body(body);
			}
			String response = request.retrieve().body(String.class);
			if (response == null) {
				throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
			}
			return mapper.readTree(response);

		} catch (HttpClientErrorException e) {
			throw mapped(e.getResponseBodyAsString(), e.getStatusCode().value(), allowedErrors);
		} catch (HttpServerErrorException e) {
			// 503 AI_UNAVAILABLE 은 "응답 예산 초과" 라는 계약된 뜻이 있어 그대로 전달한다.
			// 나머지 5xx 는 하류 결함이고 그 구분을 외부에 알릴 이유가 없다.
			throw mapped(e.getResponseBodyAsString(), e.getStatusCode().value(), allowedErrors);
		} catch (RestClientException e) {
			throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
		} catch (BusinessException e) {
			throw e;
		} catch (RuntimeException e) {
			throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
		}
	}

	/**
	 * 하류 오류를 공개 가능한 것만 남긴다.
	 *
	 * <p><b>이름이 같아도 상태 코드가 다르면 덮는다.</b> 같은 이름이 서로 다른 상태로 쓰이면
	 * 어느 쪽이 맞는지 알 수 없고, 추측하면 클라이언트의 재시도 판단이 틀어진다.
	 *
	 * <p>메시지를 옮기지 않는다. 계약이 정한 문구가 {@link ErrorCode} 에 있고, 하류 문구를
	 * 그대로 실으면 내부 사정이 문장으로 새어 나간다.
	 */
	private BusinessException mapped(
			String responseBody, int status, EnumSet<ErrorCode> allowedErrors) {
		try {
			JsonNode body = mapper.readTree(responseBody);
			ErrorCode code = ErrorCode.valueOf(body.path("code").asText());
			if (allowedErrors.contains(code) && code.status().value() == status) {
				return new BusinessException(code);
			}
		} catch (RuntimeException ignored) {
			// 본문이 JSON 이 아니거나 모르는 코드다. 아래 기본값으로 덮는다.
		}
		return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
	}

	private static String encode(String value) {
		return URLEncoder.encode(value, StandardCharsets.UTF_8);
	}

	private static RestClient client(String baseUrl, Duration connectTimeout, Duration readTimeout) {
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(connectTimeout).build());
		factory.setReadTimeout(readTimeout);
		return RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
	}
}
