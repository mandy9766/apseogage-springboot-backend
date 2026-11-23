package com.ssafy.apseogage.gateway.cardimpact;

import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import com.ssafy.apseogage.gateway.common.error.ErrorResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.ObjectMapper;

/**
 * Simulation 내부 카드 영향 요약 호출 ({@code POST /internal/stores/{storeId}/card-impact-summary}).
 *
 * <p>compose private-network 안의 호출이다. {@code /internal/**} 은 Nginx 가 외부에서
 * 차단한다.
 *
 * <p><b>왜 읽기 상한이 25초인가.</b> Simulation 은 AI Service 를 20초까지 기다리고 그
 * 초과를 스스로 {@code 200 UNAVAILABLE} 로 바꾼다. Gateway 가 20초에 끊으면 그 변환이
 * 일어나기 전에 연결이 끊겨 <b>사용자에게는 오류로</b> 보인다. 여유를 두어 Simulation 의
 * 판정이 도착하게 한다. Nginx {@code proxy_read_timeout 60s} 보다는 짧다.
 *
 * <p><b>오류 변환.</b> 상태 코드로만 가른다 — 상류 응답 본문의 {@code code} 를 믿고
 * 옮기면 계약에 없는 코드가 외부로 새어 나갈 수 있다. {@code CARD-09} 의 오류 계약은
 * {@code 400}·{@code 401}·{@code 404}·{@code 429} 뿐이다.
 *
 * <ul>
 *   <li>{@code 400} → {@code VALIDATION_ERROR}. 어느 필드가 틀렸는지만 함께 전달한다
 *   <li>{@code 404} → {@code RESOURCE_NOT_FOUND}
 *   <li>{@code 429} → {@code RATE_LIMITED}
 *   <li>연결 불가·타임아웃·5xx·그 외 → {@code 503 SERVICE_UNAVAILABLE}
 * </ul>
 *
 * <p>Simulation 이 내려가면 {@code 503} 이다. {@code 200 UNAVAILABLE} 로 바꾸지 않는다 —
 * 그 축약은 <b>AI 계층</b>의 장애를 가리는 것이고, 도메인 서비스가 죽은 것은 카드 저장도
 * 안 되는 상황이라 정상인 척하면 안 된다.
 */
@Component
public class RestCardImpactClient {

	/** 검증 오류 상세를 그대로 흘려보내지 않기 위한 상한. */
	private static final int MAX_DETAILS = 20;
	private static final int MAX_FIELD_LENGTH = 80;
	private static final int MAX_REASON_LENGTH = 240;

	private final RestClient client;
	private final ObjectMapper mapper;

	/** Gateway 가 판정해 넘기는 범위. 외부에서 온 헤더를 그대로 넘기지 않는다. */
	public record Scope(long userId, long businessId, long storeId, String requestId) {
	}

	public RestCardImpactClient(
		@Value("${apseogage.simulation.base-url}") String baseUrl, ObjectMapper mapper) {

		SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(Duration.ofSeconds(2));
		factory.setReadTimeout(Duration.ofSeconds(25));
		this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
		this.mapper = mapper;
	}

	public CardImpactResponses.Summary summarize(Scope scope, CardImpactResponses.Request body) {
		try {
			CardImpactResponses.Summary summary = client.post()
				.uri("/internal/stores/{storeId}/card-impact-summary", scope.storeId())
				.header("X-Internal-Caller", "gateway-api")
				.header("X-User-Id", Long.toString(scope.userId()))
				.header("X-Business-Id", Long.toString(scope.businessId()))
				.header("X-Store-Id", Long.toString(scope.storeId()))
				.header("X-Request-Id", scope.requestId())
				.body(body)
				.retrieve()
				.body(CardImpactResponses.Summary.class);

			if (summary == null || summary.status() == null) {
				throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
			}
			return summary;
		} catch (HttpClientErrorException e) {
			throw new BusinessException(mapStatus(e.getStatusCode().value()), details(e));
		} catch (BusinessException e) {
			throw e;
		} catch (RestClientException e) {
			throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
		}
	}

	private static ErrorCode mapStatus(int status) {
		if (status == HttpStatus.BAD_REQUEST.value()) {
			return ErrorCode.VALIDATION_ERROR;
		}
		if (status == HttpStatus.NOT_FOUND.value()) {
			return ErrorCode.RESOURCE_NOT_FOUND;
		}
		if (status == HttpStatus.TOO_MANY_REQUESTS.value()) {
			return ErrorCode.RATE_LIMITED;
		}
		// 401 은 Gateway 가 이미 통과시킨 요청이므로 여기 오면 배선 오류다.
		// 그대로 올리면 사용자에게 "다시 로그인하라"는 잘못된 안내가 된다.
		return ErrorCode.SERVICE_UNAVAILABLE;
	}

	/**
	 * 검증 오류의 필드·사유만 옮긴다.
	 *
	 * <p>상류가 보낸 {@code value} 는 <b>버린다.</b> Simulation 은 애초에 채우지 않지만,
	 * 여기서 옮기면 언젠가 채워졌을 때 입력값이 외부 응답으로 되돌아온다 ({@code NFR-034}).
	 * 형식이 깨졌거나 알 수 없으면 조용히 비운다 — 원문을 그대로 내보내지 않는다.
	 */
	private List<ErrorResponse.FieldError> details(HttpClientErrorException e) {
		if (e.getStatusCode().value() != HttpStatus.BAD_REQUEST.value()) {
			return List.of();
		}
		try {
			Upstream error = mapper.readValue(e.getResponseBodyAsString(), Upstream.class);
			if (error == null || error.details() == null) {
				return List.of();
			}
			List<ErrorResponse.FieldError> safe = new ArrayList<>();
			for (Upstream.Detail detail : error.details()) {
				if (safe.size() >= MAX_DETAILS) {
					break;
				}
				if (detail == null || detail.field() == null || detail.reason() == null) {
					continue;
				}
				if (detail.field().isBlank() || detail.reason().isBlank()
					|| detail.field().length() > MAX_FIELD_LENGTH
					|| detail.reason().length() > MAX_REASON_LENGTH) {
					continue;
				}
				safe.add(ErrorResponse.FieldError.of(detail.field(), detail.reason()));
			}
			return List.copyOf(safe);
		} catch (RuntimeException ignored) {
			// 형식이 깨진 상류 오류는 fail-closed 다. 원문을 절대 되비추지 않는다.
			return List.of();
		}
	}

	/** 상류 오류 본문 중 옮길 수 있는 부분. {@code value} 는 선언하지 않는다. */
	private record Upstream(String code, List<Detail> details) {
		private record Detail(String field, String reason) {
		}
	}
}
