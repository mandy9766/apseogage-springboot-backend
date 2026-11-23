package com.ssafy.apseogage.gateway.common.web;

import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import com.ssafy.apseogage.gateway.common.error.ErrorResponse;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 내부 서비스 호출 클라이언트들이 공유하는 순수 함수 (공통규약 §13).
 *
 * <p>{@code RestRecurringCandidateClient}(S15P21A308-438)에 있던 것을 그대로 옮겼다 — 소비자가
 * REC · CARD · CARD-09 로 셋이 되는 시점이라 세 번째 복제를 막는다
 * ({@code docs/specs/2026-09-15-card-public-api-and-editor-fe010.md} 결정 ③).
 *
 * <p><b>여기 두는 것은 동작이 도메인과 무관한 것만이다.</b> 4xx 화이트리스트는 <b>파라미터</b>로
 * 받는다 — 어떤 코드를 공개할지는 각 도메인 클라이언트의 판단이고, 이 클래스가 알 일이 아니다.
 * {@code Scope} 레코드와 헤더 조립은 클라이언트마다 모양이 달라(REC 는 매장 필수, 240 은 nullable)
 * 여기로 끌어오지 않는다. 억지로 합치면 일반화가 앞선다.
 *
 * <h2>4xx 를 다루는 규칙</h2>
 *
 * <ul>
 *   <li>화이트리스트 밖 코드, 또는 코드가 말하는 상태와 실제 HTTP 상태가 다르면 {@code 503} 이다.
 *       내부 서비스의 배선 오류({@code 401} 등)가 공개 오류로 새어 나가 프런트를 로그아웃시키는
 *       것을 여기서 막는다
 *   <li>{@code VALIDATION_ERROR}는 메시지와 정제된 {@code details}를 싣는다. 그 외 공개 코드는
 *       표준 문구이며, 호출자가 detailCodes로 지정한 오류만 정제된 details를 추가한다
 *   <li>본문이 JSON 이 아니거나 {@code code} 가 없으면 {@code 503}. 원문을 되돌려 주지 않는다
 * </ul>
 */
public final class InternalRestSupport {

	static final int MAX_PUBLIC_DETAILS = 20;
	static final int MAX_PUBLIC_FIELD_LENGTH = 80;
	static final int MAX_PUBLIC_REASON_LENGTH = 240;
	static final int MAX_PUBLIC_MESSAGE_LENGTH = 240;

	private InternalRestSupport() {
	}

	/**
	 * 타임아웃이 고정된 {@link RestClient}.
	 *
	 * <p>호출자가 타임아웃을 정한다 (공통규약 §13.5). 제공자가 정하면 소비자의 응답 예산을 지킬 수 없다.
	 */
	public static RestClient client(String baseUrl, Duration connectTimeout, Duration readTimeout) {
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(connectTimeout).build());
		factory.setReadTimeout(readTimeout);
		return RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
	}

	/**
	 * 내부 서비스의 4xx 를 공개 오류로 바꾼다.
	 *
	 * @param publicCodes 그대로 통과시킬 코드. 이 밖은 전부 {@code SERVICE_UNAVAILABLE}
	 */
	public static BusinessException mapped(HttpClientErrorException e, ObjectMapper mapper,
			Set<ErrorCode> publicCodes) {
		return mapped(e, mapper, publicCodes, Set.of());
	}

	/** Additional domain errors may expose sanitized field/reason, never their internal message. */
	public static BusinessException mapped(HttpClientErrorException e, ObjectMapper mapper,
			Set<ErrorCode> publicCodes, Set<ErrorCode> detailCodes) {
		try {
			JsonNode body = mapper.readTree(e.getResponseBodyAsString());
			ErrorCode code = ErrorCode.valueOf(body.path("code").asText());
			if (!publicCodes.contains(code) || code.status().value() != e.getStatusCode().value()) {
				return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
			}
			if (code == ErrorCode.VALIDATION_ERROR) {
				return new BusinessException(code, publicMessage(body), publicValidationDetails(body.path("details")));
			}
			if (detailCodes.contains(code)) {
				return new BusinessException(code, code.message(), publicValidationDetails(body.path("details")));
			}
			return new BusinessException(code);
		} catch (RuntimeException ignored) { }
		return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
	}

	static String publicMessage(JsonNode body) {
		String message = body.path("message").asText("");
		return !message.isBlank() && message.length() <= MAX_PUBLIC_MESSAGE_LENGTH
				? message : ErrorCode.VALIDATION_ERROR.message();
	}

	static List<ErrorResponse.FieldError> publicValidationDetails(JsonNode details) {
		if (!details.isArray()) return List.of();
		var safe = new ArrayList<ErrorResponse.FieldError>();
		for (JsonNode detail : details) {
			if (safe.size() >= MAX_PUBLIC_DETAILS) break;
			String field = detail.path("field").asText("");
			String reason = detail.path("reason").asText("");
			if (detail.isObject() && !field.isBlank() && !reason.isBlank()
					&& field.length() <= MAX_PUBLIC_FIELD_LENGTH && reason.length() <= MAX_PUBLIC_REASON_LENGTH) {
				safe.add(ErrorResponse.FieldError.of(field, reason));
			}
		}
		return List.copyOf(safe);
	}
}
