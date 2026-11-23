package com.ssafy.apseogage.gateway.cardrecommendation;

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
 * Simulation 내부 정성 추천 호출
 * ({@code SIM-I05} — {@code POST /internal/stores/{storeId}/card-effect-recommendations}).
 *
 * <p>compose private-network 안의 호출이다. {@code /internal/**} 은 Nginx 가 외부에서
 * 차단한다. {@code RestCardImpactClient} 와 같은 구조이며 다른 점만 아래에 적는다.
 *
 * <p>읽기 상한은 30초다. Simulation의 FIN-I01 조회(연결 1초·읽기 3초)와
 * AI 호출(연결 2초·읽기 20초) 뒤 비가용 응답을 조립할 여유를 둔다.
 *
 * <p><b>오류 변환 — 상태 코드로만 가른다.</b> 상류 응답 본문의 {@code code} 를 믿고 옮기면
 * 계약에 없는 코드가 외부로 샌다. {@code CARD-10} 의 오류 계약은
 * {@code 400}·{@code 401}·{@code 404}·{@code 422}·{@code 429} 다.
 *
 * <ul>
 *   <li>{@code 400} → {@code VALIDATION_ERROR}. 어느 필드가 틀렸는지만 함께 전달한다
 *   <li>{@code 404} → {@code RESOURCE_NOT_FOUND}
 *   <li><b>{@code 422} → {@code EXTERNAL_CONTEXT_CONSENT_REQUIRED}</b> — {@code CARD-09}
 *       에 없던 갈래다. Simulation 은 이 코드를 {@code useExternalContext} 에만 쓰고,
 *       AI 계층의 {@code 422}(빈 추천·미지원 유형)는 스스로 {@code 200 UNAVAILABLE} 로
 *       바꿔 여기까지 오지 않는다
 *   <li>{@code 429} → {@code RATE_LIMITED}
 *   <li>연결 불가·타임아웃·5xx·그 외 → {@code 503 SERVICE_UNAVAILABLE}
 * </ul>
 *
 * <p>Simulation 이 내려가면 {@code 503} 이다. {@code 200 UNAVAILABLE} 로 바꾸지 않는다 —
 * 그 축약은 <b>AI 계층</b>의 장애를 가리는 것이고, 도메인 서비스가 죽은 것은 카드 저장도
 * 안 되는 상황이라 정상인 척하면 안 된다.
 */
@Component
public class RestCardRecommendationClient {

	/** 검증 오류 상세를 그대로 흘려보내지 않기 위한 상한. */
	private static final int MAX_DETAILS = 20;
	private static final int MAX_FIELD_LENGTH = 80;
	private static final int MAX_REASON_LENGTH = 240;

	private final RestClient client;
	private final ObjectMapper mapper;

	/** Gateway 가 판정해 넘기는 범위. 외부에서 온 헤더를 그대로 넘기지 않는다. */
	public record Scope(long userId, long businessId, long storeId, String requestId) {
	}

	public RestCardRecommendationClient(
		@Value("${apseogage.simulation.base-url}") String baseUrl, ObjectMapper mapper) {

		SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(Duration.ofSeconds(2));
		// Financial 조회(연결 1초 + 읽기 3초) 뒤 AI(연결 2초 + 읽기 20초)를 기다린다.
		factory.setReadTimeout(Duration.ofSeconds(30));
		this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
		this.mapper = mapper;
	}

	public CardRecommendationResponses.Recommendation recommend(
		Scope scope, CardRecommendationResponses.Request body) {

		try {
			CardRecommendationResponses.Recommendation result = client.post()
				.uri("/internal/stores/{storeId}/card-effect-recommendations", scope.storeId())
				.header("X-Internal-Caller", "gateway-api")
				.header("X-User-Id", Long.toString(scope.userId()))
				.header("X-Business-Id", Long.toString(scope.businessId()))
				.header("X-Store-Id", Long.toString(scope.storeId()))
				.header("X-Request-Id", scope.requestId())
				.body(body)
				.retrieve()
				.body(CardRecommendationResponses.Recommendation.class);

			if (result == null || result.status() == null) {
				throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
			}
			return result;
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
		if (status == HttpStatus.UNPROCESSABLE_ENTITY.value()) {
			return ErrorCode.EXTERNAL_CONTEXT_CONSENT_REQUIRED;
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
