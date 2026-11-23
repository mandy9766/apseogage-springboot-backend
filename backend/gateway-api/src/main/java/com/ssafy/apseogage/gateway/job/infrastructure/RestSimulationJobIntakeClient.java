package com.ssafy.apseogage.gateway.job.infrastructure;

import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import com.ssafy.apseogage.gateway.job.application.SimulationJobAcceptor;
import java.time.Duration;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Simulation 내부 접수 호출 ({@code POST /internal/simulation-jobs}, OQ-012,
 * 계약: simulation-job-contract.md §내부 접수).
 *
 * <p>Kafka 로 던지지 않는다 — 접수는 <b>동기로 commit 을 확인해야 하는</b> 흐름이다.
 * 응답이 왔다는 것이 Job·Outbox commit 의 증거이고, 그 뒤의 실행만 Kafka 가 나른다.
 *
 * <p>compose private-network 안의 호출이다. {@code /internal/**} 은 Nginx 가
 * 외부에서 차단한다 ({@code RestHealthProbe} 와 같은 경계).
 *
 * <p>오류 변환 (계약 §장애 응답):
 * <ul>
 *   <li>연결 불가·타임아웃·5xx → {@code 503 SIMULATION_INTAKE_UNAVAILABLE}.
 *       "DB commit 이 없었다" 고 단정하지 않는다 — 같은 키·본문 재요청으로 수렴한다
 *   <li>{@code 409} → {@code IDEMPOTENCY_KEY_REUSED} 그대로 전달
 *   <li>그 외 4xx 는 Gateway 검증을 통과한 요청에서 나올 수 없는 프로그램 오류 —
 *       일괄 503 으로 바꾸지 않고 그대로 올린다
 * </ul>
 */
@Component
public class RestSimulationJobIntakeClient implements SimulationJobAcceptor.SimulationJobIntakeClient {

	private static final Logger log = LoggerFactory.getLogger(RestSimulationJobIntakeClient.class);

	/**
	 * 접수는 짧은 트랜잭션 하나다(INSERT 2건). 계산을 기다리는 것이 아니므로
	 * 오래 기다릴 이유가 없다 — 이 시간 안에 답이 없으면 접수 계층이 아픈 것이다.
	 */
	private static final Duration TIMEOUT = Duration.ofSeconds(5);

	private final RestClient restClient;

	public RestSimulationJobIntakeClient(
			@Value("${apseogage.simulation.base-url}") String simulationBaseUrl) {
		SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(TIMEOUT);
		factory.setReadTimeout(TIMEOUT);
		this.restClient = RestClient.builder()
				.baseUrl(simulationBaseUrl)
				.requestFactory(factory)
				.build();
	}

	@Override
	public SimulationJobAcceptor.IntakeResult submit(SimulationJobAcceptor.IntakeRequest request) {
		try {
			return restClient.post()
					.uri("/internal/simulation-jobs")
					.header("Idempotency-Key", request.idempotencyKey())
					.header("X-Request-Id", request.requestId())
					.header("X-User-Id", Long.toString(request.userId()))
					.header("X-Business-Id", Long.toString(request.businessId()))
					.header("X-Store-Id", Long.toString(request.storeId()))
					.header("X-Internal-Caller", "gateway-api")
					.body(intakeBody(request))
					.retrieve()
					.body(SimulationJobAcceptor.IntakeResult.class);
		} catch (HttpClientErrorException e) {
			// Simulation 이 판정한 코드를 그대로 전달한다.
			// 모든 409 를 IDEMPOTENCY_KEY_REUSED 로 뭉치면 JOB_NOT_RETRYABLE 같은
			// 다른 판정이 오분류되고, 화면은 엉뚱한 안내를 띄운다.
			ErrorCode mapped = mapUpstream(e);
			if (mapped != null) {
				throw new BusinessException(mapped);
			}
			// Gateway 검증을 통과한 요청의 나머지 4xx 는 프로그램 오류다. 503 으로 뭉개지 않는다.
			throw e;
		} catch (RestClientException e) {
			// 연결 불가·타임아웃·5xx — commit 여부를 모른다. 성공도 jobId 도 만들지 않는다.
			log.warn("Simulation 접수 확인 불가 requestId={}", request.requestId(), e);
			throw new BusinessException(ErrorCode.SIMULATION_INTAKE_UNAVAILABLE);
		}
	}

	/**
	 * 업스트림 오류 코드를 Gateway 코드로 옮긴다.
	 *
	 * <p>응답 본문의 {@code code} 를 읽는다 — 상태 코드만 보면 같은 409 안에서 구분이 안 된다.
	 * 모르는 코드는 {@code null} 을 돌려 원래 예외가 올라가게 둔다.
	 */
	private static ErrorCode mapUpstream(HttpClientErrorException e) {
		String body = e.getResponseBodyAsString();
		for (ErrorCode candidate : new ErrorCode[] {
				ErrorCode.IDEMPOTENCY_KEY_REUSED,
				ErrorCode.JOB_NOT_RETRYABLE,
				ErrorCode.JOB_ALREADY_FINISHED,
				ErrorCode.JOB_NOT_FOUND}) {
			if (body != null && body.contains(candidate.name())) {
				return candidate;
			}
		}
		// 코드를 못 읽었는데 409 라면 접수 경로에서 가능한 것은 키 재사용뿐이다.
		return e.getStatusCode() == HttpStatus.CONFLICT
				? ErrorCode.IDEMPOTENCY_KEY_REUSED
				: null;
	}

	/**
	 * 계약 §내부 접수 Body.
	 *
	 * <p>{@code scenarioVersion}·{@code twinVersion} 은 필수다 (2026-09-09 결정) —
	 * 서버가 "최신 확정" 을 해석하지 않으므로 빠지면 접수 자체가 성립하지 않는다.
	 */
	private static Map<String, Object> intakeBody(SimulationJobAcceptor.IntakeRequest request) {
		Map<String, Object> body = new java.util.LinkedHashMap<>();
		body.put("businessId", request.businessId());
		body.put("storeId", request.storeId());
		body.put("scenarioId", request.scenarioId());
		body.put("jobType", request.jobType());
		body.put("scenarioVersion", request.scenarioVersion());
		body.put("twinVersion", request.twinVersion());
		body.put("input", request.input() == null ? Map.of() : request.input());
		return body;
	}
}
