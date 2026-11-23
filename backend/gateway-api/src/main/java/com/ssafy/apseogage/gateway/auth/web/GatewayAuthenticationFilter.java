package com.ssafy.apseogage.gateway.auth.web;

import tools.jackson.databind.ObjectMapper;
import com.ssafy.apseogage.gateway.auth.infrastructure.GatewayJwtVerifier;
import com.ssafy.apseogage.gateway.auth.application.AuthServiceClient;
import com.ssafy.apseogage.gateway.auth.application.SessionStateValidator;
import com.ssafy.apseogage.gateway.common.api.ApiPaths;
import com.ssafy.apseogage.gateway.common.api.PublicId;
import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import com.ssafy.apseogage.gateway.common.error.ErrorResponse;
import com.ssafy.apseogage.gateway.common.web.RequestIdFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.util.UrlPathHelper;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 공개 API 의 인증 경계 (NFR-011).
 *
 * <p>{@link GatewayJwtVerifier} 를 <b>실제 요청 경로에 붙이는 곳</b>이다.
 * 검증기만 있고 이 필터가 없으면 토큰은 아무도 확인하지 않는다.
 *
 * <p><b>fail-closed 다.</b> {@code /api/} 아래는 기본이 인증 필요이고,
 * 공통규약 §2 가 나열한 Public 엔드포인트만 예외로 지나간다. 새 API 가 생기면
 * 별도 조치 없이 인증이 걸린다 — 반대로 만들면 누락된 경로가 조용히 열린다.
 *
 * <p><b>버전이 아니라 {@code /api/} 전체를 본다.</b> {@code /api/v2} 가 생겼을 때
 * 이 필터를 고치는 것을 잊어도 열리지 않게 하기 위해서다.
 *
 * <p>Auth 로 넘길 사용자 문맥 헤더({@code X-User-Id}, 공통규약 §13.2)는 아직 붙이지 않는다.
 * 그 헤더는 <b>내부 숫자 ID</b> 인데 토큰의 {@code sub} 는 {@code usr_} 공개 ID 라
 * 변환에 Auth 조회가 필요하고, 지금 라우팅된 경로(회원가입)는 공개 경로라 문맥이 없다.
 * 검증 결과는 {@link #USER_ID_ATTRIBUTE} 로 남겨두고, 첫 인증 필요 라우트를 붙일 때
 * 그 매핑과 함께 헤더 전달을 넣는다.
 *
 * <p><b>CORS 를 설정하게 되면 preflight 를 여기서 먼저 빼야 한다.</b> 브라우저의
 * {@code OPTIONS} preflight 에는 {@code Authorization} 이 실리지 않으므로 지금 규칙으로는
 * 401 이 되고, 그러면 본 요청이 아예 나가지 않는다. 지금은 문제가 아니다 — 운영은 Nginx 가,
 * 로컬은 Vite dev server 가 프론트와 {@code /api} 를 같은 오리진에서 서빙해서 preflight 자체가
 * 없고 이 서비스에 CORS 설정도 없다. 오리진이 갈리는 순간 {@code CorsUtils.isPreFlightRequest}
 * 를 {@link #shouldNotFilter} 에 넣는다.
 */
public class GatewayAuthenticationFilter extends OncePerRequestFilter {

	/** 검증된 사용자 공개 ID. 값 타입은 {@link PublicId} 다. */
	public static final String USER_ID_ATTRIBUTE = "apseogage.userId";

	/** 본인인증(PortOne CI) 여부. 값 타입은 {@link Boolean} 이다. 토큰 claim 그대로다. */
	public static final String IDENTITY_VERIFIED_ATTRIBUTE = "apseogage.identityVerified";

	/** Verified JWT issuance time, retained for request diagnostics. Revocation uses sv. */
	public static final String ISSUED_AT_ATTRIBUTE = "apseogage.tokenIssuedAt";

	/**
	 * 본인인증 전에도 열어두는 경로 (FR-AUTH-001 인수조건 "미인증 사용자는 사업 데이터에 접근할 수 없다").
	 *
	 * <p>나열이 아니라 <b>반전</b>이다 — 기본은 막고 이 접두어만 연다. 본인인증 자체(AUTH-08~10),
	 * 수단 조회·해제(AUTH-11·12), 재발급·로그아웃이 전부 이 아래라 "인증하러 갈 길"이 막히지 않고,
	 * 새 사업 데이터 API 가 생겨도 별도 조치 없이 막힌다. 막을 경로를 고르면 언젠가 빠뜨린다.
	 */
	private static final String IDENTITY_EXEMPT_PREFIX = ApiPaths.V1 + "/auth/";

	/**
	 * 인증 경계의 시작 경로.
	 *
	 * <p>{@link ApiPaths#V1} 이 아니라 {@code /api/} 인 것이 의도다 — 위 클래스 주석 참조.
	 */
	private static final String API_PREFIX = "/api/";

	private static final String BEARER_PREFIX = "bearer ";

	/**
	 * 가입 전 본인인증 경로. <b>{@code /auth/identity-verifications}(AUTH-08·09)와 다른
	 * 경로인 것이 의도다</b> — 그쪽을 공개로 바꾸면 로그인 상태의 계정 연결까지 인증이 풀린다.
	 */
	static final String SIGNUP_VERIFICATIONS = "/auth/signup-verifications";

	/**
	 * 인증 없이 지나가는 경로 (공통규약 §2 의 Public 엔드포인트 8개 + 가입 전 본인인증).
	 *
	 * <p>{@code /auth/**} 로 뭉뚱그리지 않는다. 같은 접두어 아래에 로그아웃·계정 연결처럼
	 * <b>인증이 필요한</b> 경로가 있다 (AUTH-07·10·11·12).
	 */
	private static final Set<String> PUBLIC_ENDPOINTS = Set.of(
			"GET " + ApiPaths.V1 + "/health",
			"POST " + ApiPaths.V1 + "/auth/signup",
			"POST " + ApiPaths.V1 + "/auth/login",
			"POST " + ApiPaths.V1 + "/auth/social/login",
			"POST " + ApiPaths.V1 + "/auth/token/refresh",
			"GET " + ApiPaths.V1 + "/auth/email-availability",
			"POST " + ApiPaths.V1 + "/auth/password-reset-requests",
			"POST " + ApiPaths.V1 + "/auth/password-resets",
			// 가입 전 본인인증 (AUTH-15·16). 로그인 전에 부르므로 토큰이 없다.
			// 검증 경로는 경로 변수가 있어 아래 isPublic 이 접두어로 따로 판정한다.
			"POST " + ApiPaths.V1 + SIGNUP_VERIFICATIONS);

	private final GatewayJwtVerifier verifier;
	private final ObjectMapper objectMapper;
	private final Clock clock;
	private final AuthServiceClient authServiceClient;

	public GatewayAuthenticationFilter(
			GatewayJwtVerifier verifier, ObjectMapper objectMapper, Clock clock, AuthServiceClient authServiceClient) {
		this.verifier = Objects.requireNonNull(verifier, "verifier");
		this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
		this.clock = Objects.requireNonNull(clock, "clock");
		this.authServiceClient = Objects.requireNonNull(authServiceClient, "authServiceClient");
	}

	/** {@code /actuator/**}, {@code /v3/api-docs}, Swagger UI 는 공개 API 가 아니다. */
	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return !requestPath(request).startsWith(API_PREFIX);
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
			FilterChain chain) throws ServletException, IOException {

		if (isPublic(request)) {
			chain.doFilter(request, response);
			return;
		}

		GatewayJwtVerifier.VerifiedToken token;
		try {
			token = verifier.verify(bearerToken(request));
			SessionStateValidator.requireCurrent(authServiceClient.sessionState(token.userId().value(),
					GatewayUserContext.requestId(request)), token.userId().value(), token.sessionVersion());
		} catch (BusinessException e) {
			// 필터는 @RestControllerAdvice 보다 바깥이라 여기서 직접 규약 §8.1 형식으로 쓴다.
			writeError(request, response, e.errorCode());
			return;
		}
		request.setAttribute(USER_ID_ATTRIBUTE, token.userId());
		request.setAttribute(IDENTITY_VERIFIED_ATTRIBUTE, token.identityVerified());
		request.setAttribute(ISSUED_AT_ATTRIBUTE, token.issuedAt());

		// 로그인은 했지만 본인인증 전이다. 사업 데이터는 막고 /auth/** 는 연다 — 그 아래가 인증하러 가는 길이다.
		// 클라이언트는 이 403 에 재발급 1회를 시도한다 (방금 인증 마친 토큰·배포 전 토큰은 그것으로 풀린다).
		if (!token.identityVerified() && !requestPath(request).startsWith(IDENTITY_EXEMPT_PREFIX)) {
			writeError(request, response, ErrorCode.IDENTITY_VERIFICATION_REQUIRED);
			return;
		}

		chain.doFilter(request, response);
	}

	private static boolean isPublic(HttpServletRequest request) {
		String path = requestPath(request);
		if (PUBLIC_ENDPOINTS.contains(request.getMethod() + " " + path)) {
			return true;
		}
		// 가입 전 본인인증의 검증 경로는 `.../{id}/verify` 라 정확 일치로 담을 수 없다.
		// 접두어로 열되 POST 로 한정한다 — 이 아래에 다른 자원을 만들지 않는다.
		return "POST".equals(request.getMethod())
				&& path.startsWith(ApiPaths.V1 + SIGNUP_VERIFICATIONS + "/");
	}

	/** DispatcherServlet 과 같은 기준으로 context-path 제거·URL 디코딩한 경로를 쓴다. */
	private static String requestPath(HttpServletRequest request) {
		return UrlPathHelper.defaultInstance.getPathWithinApplication(request);
	}

	/**
	 * {@code Authorization: Bearer {token}} 에서 토큰만 꺼낸다.
	 *
	 * <p>스킴 이름은 대소문자를 구분하지 않는다 (RFC 7235 §2.1).
	 * 헤더가 없거나 다른 스킴이면 <b>토큰이 틀린 것과 같게</b> 401 로 답한다 —
	 * 구분해서 알려주면 인증 방식을 탐색하는 데 쓰인다.
	 */
	private static String bearerToken(HttpServletRequest request) {
		String header = request.getHeader(HttpHeaders.AUTHORIZATION);
		if (header == null
				|| !header.toLowerCase(Locale.ROOT).startsWith(BEARER_PREFIX)) {
			throw new BusinessException(ErrorCode.UNAUTHORIZED);
		}
		return header.substring(BEARER_PREFIX.length()).trim();
	}

	private void writeError(HttpServletRequest request, HttpServletResponse response,
			ErrorCode code) throws IOException {

		Object requestId = request.getAttribute(RequestIdFilter.ATTRIBUTE);
		ErrorResponse body = ErrorResponse.of(
				code,
				requestId == null ? "unknown" : requestId.toString(),
				clock.instant());

		response.setStatus(code.status().value());
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		response.setCharacterEncoding(StandardCharsets.UTF_8.name());
		response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
		response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
		response.setHeader(HttpHeaders.PRAGMA, "no-cache");
		objectMapper.writeValue(response.getOutputStream(), body);
	}
}
