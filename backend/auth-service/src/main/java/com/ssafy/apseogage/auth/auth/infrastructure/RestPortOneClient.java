package com.ssafy.apseogage.auth.auth.infrastructure;

import com.ssafy.apseogage.auth.auth.application.PortOneClient;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;

/**
 * PortOne V2 본인인증 조회 (AUTH-09).
 *
 * <p>{@code GET {apiBaseUrl}/identity-verifications/{id}} 에
 * {@code Authorization: PortOne {apiSecret}} 을 붙인다 (PortOne 개발자 문서 "본인인증 V2").
 *
 * <p><b>실패를 나누지 않는다.</b> 소셜 로그인({@link RestSocialProviderClient})은 4xx 를
 * "사용자가 다시 시도하면 풀리는 거절"로 따로 봤지만, 여기서 4xx 는 <b>우리가 만든
 * 식별자를 PortOne 이 모른다</b>는 뜻이라 사용자가 할 수 있는 일이 없다. 전부
 * {@code 502 PORTONE_UNAVAILABLE} 이고 계정은 연결되지 않는다.
 *
 * <p>인증 상태의 판정은 {@code VERIFIED} 만 성공으로 본다. <b>모르는 상태는 성공이
 * 아니다</b> — allowlist 로 닫으면 PortOne 이 상태값을 추가해도 계정이 잘못 연결되지 않는다.
 *
 * <p>응답 본문을 로그에 남기지 않는다. 이름·전화번호·CI 가 들어 있다 (NFR-008, NFR-032).
 */
@Component
@EnableConfigurationProperties(PortOneProperties.class)
public class RestPortOneClient implements PortOneClient {

	private static final Logger log = LoggerFactory.getLogger(RestPortOneClient.class);
	private static final Duration TIMEOUT = Duration.ofSeconds(5);
	private static final String VERIFIED = "VERIFIED";
	private static final String READY = "READY";

	private final PortOneProperties properties;
	private final RestClient restClient;

	public RestPortOneClient(PortOneProperties properties) {
		this.properties = properties;
		SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(TIMEOUT);
		factory.setReadTimeout(TIMEOUT);
		this.restClient = RestClient.builder().requestFactory(factory).build();
	}

	@Override
	public StoreChannel storeChannel() {
		if (!properties.hasStoreChannel()) {
			// 계약·채널에 접근할 수 없다 (AUTH-08 §3 의 502).
			log.warn("PortOne 상점·채널 설정이 없다");
			throw new BusinessException(ErrorCode.PORTONE_UNAVAILABLE);
		}
		return new StoreChannel(properties.storeId(), properties.channelKey());
	}

	@Override
	public Verification fetch(String identityVerificationId) {
		if (!properties.canQuery()) {
			log.warn("PortOne API 설정이 없어 본인인증을 확인할 수 없다");
			throw new BusinessException(ErrorCode.PORTONE_UNAVAILABLE);
		}

		JsonNode body = call(identityVerificationId);
		String status = text(body, "/status");

		if (READY.equals(status)) {
			return Verification.pending();
		}
		if (!VERIFIED.equals(status)) {
			return Verification.failed();
		}
		return Verification.verified(
				text(body, "/verifiedCustomer/ci"), instant(text(body, "/verifiedAt")));
	}

	private JsonNode call(String identityVerificationId) {
		try {
			JsonNode body = restClient.get()
					.uri(properties.apiBaseUrl() + "/identity-verifications/{id}",
							identityVerificationId)
					.header("Authorization", "PortOne " + properties.apiSecret())
					.accept(MediaType.APPLICATION_JSON)
					.exchange((request, response) -> read(identityVerificationId, response));
			if (body == null) {
				log.warn("PortOne 응답이 비어 있다 identityVerificationId={}", identityVerificationId);
				throw new BusinessException(ErrorCode.PORTONE_UNAVAILABLE);
			}
			return body;
		} catch (RestClientException e) {
			// 연결 실패·타임아웃. 응답을 못 받은 것이라 인증 성립 여부를 알 수 없다.
			log.warn("PortOne 호출 실패 identityVerificationId={}", identityVerificationId, e);
			throw new BusinessException(ErrorCode.PORTONE_UNAVAILABLE);
		}
	}

	private static JsonNode read(
			String identityVerificationId,
			RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse response)
			throws IOException {
		HttpStatusCode status = response.getStatusCode();
		if (!status.is2xxSuccessful()) {
			// 404 도 여기다. 우리가 만든 식별자를 PortOne 이 모르면 확인할 방법이 없다.
			log.warn("PortOne 이 오류를 반환했다 identityVerificationId={} status={}",
					identityVerificationId, status.value());
			throw new BusinessException(ErrorCode.PORTONE_UNAVAILABLE);
		}
		try {
			return response.bodyTo(JsonNode.class);
		} catch (RestClientException malformed) {
			log.warn("PortOne 응답을 읽을 수 없다 identityVerificationId={}",
					identityVerificationId, malformed);
			throw new BusinessException(ErrorCode.PORTONE_UNAVAILABLE);
		}
	}

	private static String text(JsonNode node, String path) {
		JsonNode found = node.at(path);
		if (found.isMissingNode() || found.isNull()) {
			return null;
		}
		String value = found.asText();
		return value.isBlank() ? null : value;
	}

	/**
	 * 시각을 못 읽어도 인증 자체는 성립한다. 호출자가 현재 시각으로 채운다.
	 *
	 * <p>{@code Instant.parse} 가 아니라 {@link OffsetDateTime} 인 이유는 PortOne 이
	 * {@code +09:00} 오프셋으로 줄 수 있기 때문이다.
	 */
	private static Instant instant(String value) {
		if (value == null) {
			return null;
		}
		try {
			return OffsetDateTime.parse(value).toInstant();
		} catch (DateTimeParseException e) {
			log.warn("PortOne 이 준 verifiedAt 을 읽을 수 없다");
			return null;
		}
	}
}
