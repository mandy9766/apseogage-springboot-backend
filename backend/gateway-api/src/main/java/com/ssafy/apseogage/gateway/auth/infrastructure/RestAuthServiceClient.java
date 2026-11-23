package com.ssafy.apseogage.gateway.auth.infrastructure;

import com.ssafy.apseogage.gateway.auth.application.AuthServiceClient;
import com.ssafy.apseogage.gateway.auth.application.UserSessionState;
import tools.jackson.databind.JsonNode;
import com.ssafy.apseogage.gateway.auth.application.UserPermissions;
import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class RestAuthServiceClient implements AuthServiceClient {

	private static final Logger log = LoggerFactory.getLogger(RestAuthServiceClient.class);
	private static final Duration TIMEOUT = Duration.ofSeconds(5);
	/**
	 * 권한 조회는 더 짧다 (공통규약 §13.5).
	 *
	 * <p>모든 요청 경로에 있으므로 여기서 5초를 기다리면 그 사이 Gateway 스레드가 묶인다.
	 * 1초 안에 못 받으면 fail-closed 로 끝내는 편이 낫다.
	 */
	private static final Duration PERMISSION_TIMEOUT = Duration.ofSeconds(1);
	private static final String INTERNAL_CALLER = "gateway";

	private final RestClient restClient;
	private final RestClient permissionClient;

	public RestAuthServiceClient(@Value("${apseogage.auth.base-url}") String authBaseUrl) {
		this.restClient = client(authBaseUrl, TIMEOUT);
		this.permissionClient = client(authBaseUrl, PERMISSION_TIMEOUT);
	}

	/**
	 * <b>{@code SimpleClientHttpRequestFactory} 를 쓰지 않는다.</b> 그것은
	 * {@code HttpURLConnection} 기반인데, 그 클래스는 <b>401·407 에만</b> 내장 인증 처리가
	 * 끼어들어 <b>에러 본문을 버린다.</b> 그러면 Gateway 가 상태 코드만 있는 빈 401 을 내고,
	 * 화면은 본문이 없어 사유를 {@code UNKNOWN} 으로 읽어 "잠시 후 다시 시도해 주세요" 를
	 * 띄운다 — 비밀번호가 틀렸다는 말을 못 한다. 400·409·410 은 멀쩡해서 눈에 잘 띄지 않는다.
	 *
	 * <p>{@code JdkClientHttpRequestFactory} 는 {@code java.net.http.HttpClient} 기반이라
	 * 그 처리가 없다. 연결 타임아웃은 {@code HttpClient} 가, 읽기 타임아웃은 팩토리가 갖는다.
	 */
	private static RestClient client(String baseUrl, Duration timeout) {
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(timeout).build());
		factory.setReadTimeout(timeout);
		return RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
	}

	@Override
	public AuthResponse signup(UUID idempotencyKey, String requestId, String body) {
		return forward(HttpMethod.POST, "/internal/auth/signup", requestId, body, "회원가입",
				headers -> headers.set("Idempotency-Key", idempotencyKey.toString()));
	}

	@Override
	public AuthResponse socialLogin(String requestId, String body) {
		return forward(HttpMethod.POST, "/internal/auth/social/login", requestId, body,
				"소셜 로그인", headers -> { });
	}

	@Override
	public AuthResponse emailAvailability(String requestId, String email) {
		// 값을 템플릿 변수로 넘긴다. 미리 인코딩해 문자열에 이어붙이면 RestClient 가 템플릿을
		// 다시 인코딩해 `%2B` 가 `%252B` 로 깨진다. 변수는 한 번만 엄격히 인코딩된다 (`+` → `%2B`).
		return forward(HttpMethod.GET, "/internal/auth/email-availability?email={email}",
				new Object[] {email},
				requestId, null, "이메일 중복 확인", headers -> { });
	}

	@Override
	public AuthResponse login(String requestId, String body) {
		return forward(HttpMethod.POST, "/internal/auth/login", requestId, body,
				"로그인", headers -> { });
	}

	@Override
	public AuthResponse refreshToken(String requestId, String body) {
		return forward(HttpMethod.POST, "/internal/auth/token/refresh", requestId, body,
				"토큰 재발급", headers -> { });
	}

	@Override
	public AuthResponse logout(String requestId, String body) {
		return forward(HttpMethod.POST, "/internal/auth/logout", requestId, body,
				"로그아웃", headers -> { });
	}

	@Override
	public AuthResponse requestPasswordReset(String requestId, String body) {
		return forward(HttpMethod.POST, "/internal/auth/password-reset-requests", requestId, body,
				"재설정 메일 요청", headers -> { });
	}

	@Override
	public AuthResponse confirmPasswordReset(String requestId, String body) {
		return forward(HttpMethod.POST, "/internal/auth/password-resets", requestId, body,
				"재설정 확정", headers -> { });
	}

	@Override
	public UserPermissions permissions(String userPublicId, String requestId) {
		try {
			UserPermissions permissions = permissionClient.get()
					.uri("/internal/auth/users/{userId}/permissions", userPublicId)
					.accept(MediaType.APPLICATION_JSON)
					// X-Request-Id 도 필수다. 빠지면 Auth 의 InternalRequestHeaderFilter 가
					// 401 을 주고, 그것이 fail-closed 를 타 사업장 요청 전부가 503 이 된다.
					.header("X-Request-Id", requestId)
					.header("X-Internal-Caller", INTERNAL_CALLER)
					.retrieve()
					.body(UserPermissions.class);
			if (permissions == null) {
				throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
			}
			return permissions;
		} catch (RestClientException e) {
			// 확인하지 못한 권한으로 요청을 통과시키지 않는다 (fail-closed).
			log.warn("Auth 권한 조회 실패 userId={}", userPublicId, e);
			throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
		}
	}

	@Override
	public UserSessionState sessionState(String userPublicId, String requestId) {
		try {
			JsonNode body = permissionClient.get()
					.uri("/internal/auth/users/{userId}/session-state", userPublicId)
					.accept(MediaType.APPLICATION_JSON)
					.header("X-Request-Id", requestId)
					.header("X-Internal-Caller", INTERNAL_CALLER)
					.retrieve().body(JsonNode.class);
			// Inspect wire types before binding: Jackson Long/Boolean coercion would accept
			// malformed decimals, strings, or a missing primitive boolean.
			if (body == null || !body.isObject() || !body.path("userId").isString()
					|| !userPublicId.equals(body.path("userId").stringValue())
					|| !body.path("active").isBoolean() || !body.has("sessionVersion")) {
				throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
			}
			JsonNode version = body.get("sessionVersion");
			boolean active = body.get("active").booleanValue();
			if ((!version.isNull() && (!version.isIntegralNumber() || !version.canConvertToLong()
					|| version.longValue() < 0)) || (active && version.isNull())) {
				throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
			}
			return new UserSessionState(userPublicId, active, version.isNull() ? null : version.longValue());
		} catch (RestClientException e) {
			log.warn("Auth session state lookup failed userId={}", userPublicId, e);
			throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
		}
	}

	@Override
	public AuthResponse startIdentityVerification(
			long userId, UUID idempotencyKey, String requestId, String body) {
		return forward(HttpMethod.POST, "/internal/auth/identity-verifications", requestId, body,
				"본인인증 시작", headers -> {
					headers.set("X-User-Id", Long.toString(userId));
					headers.set("Idempotency-Key", idempotencyKey.toString());
				});
	}

	@Override
	public AuthResponse startSignupVerification(UUID idempotencyKey, String requestId) {
		return forward(HttpMethod.POST, "/internal/auth/signup-verifications", requestId, null,
				"가입 전 본인인증 시작",
				headers -> headers.set("Idempotency-Key", idempotencyKey.toString()));
	}

	@Override
	public AuthResponse verifySignupVerification(
			String requestId, String identityVerificationId) {
		return forward(HttpMethod.POST,
				"/internal/auth/signup-verifications/{id}/verify",
				new Object[] {identityVerificationId},
				requestId, null, "가입 전 본인인증 검증", headers -> { });
	}

	@Override
	public AuthResponse verifyIdentityVerification(
			long userId, String requestId, String identityVerificationId) {
		// 값을 템플릿 변수로 넘긴다. 미리 인코딩해 이어붙이면 RestClient 가 한 번 더 인코딩한다
		// (이메일 쿼리에서 겪은 `%2B` → `%252B`). 인코딩 주체는 한 곳이어야 한다.
		return forward(HttpMethod.POST,
				"/internal/auth/identity-verifications/{id}/verify",
				new Object[] {identityVerificationId},
				requestId, null, "본인인증 검증",
				headers -> headers.set("X-User-Id", Long.toString(userId)));
	}

	@Override
	public AuthResponse linkIdentity(
			long userId, UUID idempotencyKey, String requestId, String body) {
		return forward(HttpMethod.POST, "/internal/auth/identities/link", requestId, body,
				"계정 연결", headers -> {
					headers.set("X-User-Id", Long.toString(userId));
					headers.set("Idempotency-Key", idempotencyKey.toString());
				});
	}

	@Override
	public AuthResponse listIdentities(long userId, String requestId) {
		return forward(HttpMethod.GET, "/internal/auth/identities", requestId, null,
				"로그인 수단 조회", headers -> headers.set("X-User-Id", Long.toString(userId)));
	}

	@Override
	public AuthResponse unlinkIdentity(
			long userId, String requestId, String authIdentityId, String body) {
		// 위 검증 경로와 같은 이유로 템플릿 변수를 쓴다.
		return forward(HttpMethod.DELETE,
				"/internal/auth/identities/{id}",
				new Object[] {authIdentityId},
				requestId, body, "로그인 수단 해제",
				headers -> headers.set("X-User-Id", Long.toString(userId)));
	}

	@Override
	public AuthResponse createBusiness(
			long userId, UUID idempotencyKey, String requestId, String body) {
		return forward(HttpMethod.POST, "/internal/businesses", requestId, body, "사업장 생성",
				headers -> {
					headers.set("X-User-Id", Long.toString(userId));
					headers.set("Idempotency-Key", idempotencyKey.toString());
				});
	}

	@Override
	public AuthResponse listBusinesses(long userId, String requestId, String query) {
		String uri = query == null || query.isBlank()
				? "/internal/businesses"
				: "/internal/businesses?" + query;
		return forward(HttpMethod.GET, uri, requestId, null, "사업장 목록",
				headers -> headers.set("X-User-Id", Long.toString(userId)));
	}

	@Override
	public AuthResponse readBusiness(long userId, String requestId, String businessId) {
		// 위 경로들과 같은 이유로 템플릿 변수를 쓴다 — 인코딩 주체는 RestClient 한 곳이다.
		return forward(HttpMethod.GET, "/internal/businesses/{id}", new Object[] {businessId},
				requestId, null, "사업장 조회",
				headers -> headers.set("X-User-Id", Long.toString(userId)));
	}

	@Override
	public AuthResponse updateBusiness(
			long userId, String requestId, String businessId, String ifMatch, String body) {
		return forward(HttpMethod.PATCH, "/internal/businesses/{id}", new Object[] {businessId},
				requestId, body, "사업장 수정", headers -> {
					headers.set("X-User-Id", Long.toString(userId));
					headers.set(HttpHeaders.IF_MATCH, ifMatch);
				});
	}

	/**
	 * 본문을 그대로 Auth 로 넘기고 상태·Content-Type·본문·{@code ETag} 를 보존한다.
	 *
	 * <p>Gateway 는 본문을 역직렬화하지 않는다. 같은 검증 규칙을 한 번 더 들고 있으면
	 * 두 곳이 어긋날 때 오류 상세가 계약과 달라진다.
	 *
	 * @param what 실패 로그에 쓸 호출 이름. 본문은 남기지 않으므로 이것으로 구분한다
	 */
	private AuthResponse forward(
			HttpMethod method,
			String uri,
			String requestId,
			String body,
			String what,
			Consumer<HttpHeaders> extraHeaders) {
		return forward(method, uri, new Object[0], requestId, body, what, extraHeaders);
	}

	/** @param uriVariables {@code uri} 의 {@code {name}} 자리에 들어갈 값. 쿼리 값처럼 인코딩이 필요한 것은 여기로 */
	private AuthResponse forward(
			HttpMethod method,
			String uri,
			Object[] uriVariables,
			String requestId,
			String body,
			String what,
			Consumer<HttpHeaders> extraHeaders) {
		try {
			var spec = restClient.method(method)
					.uri(uri, uriVariables)
					.accept(MediaType.APPLICATION_JSON)
					.headers(headers -> {
						headers.set("X-Request-Id", requestId);
						headers.set("X-Internal-Caller", INTERNAL_CALLER);
						extraHeaders.accept(headers);
					});
			var ready = body == null
					? spec
					: spec.contentType(MediaType.APPLICATION_JSON).body(body);
			return ready.exchange((request, response) -> new AuthResponse(
					response.getStatusCode(),
					response.getHeaders().getContentType() == null
							? MediaType.APPLICATION_JSON
							: response.getHeaders().getContentType(),
					new String(response.getBody().readAllBytes(), StandardCharsets.UTF_8),
					response.getHeaders().getETag(),
					response.getHeaders().getFirst(HttpHeaders.LOCATION)));
		} catch (RestClientException e) {
			log.warn("Auth {} 호출 실패 requestId={}", what, requestId, e);
			throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
		}
	}
}
