package com.ssafy.apseogage.gateway.auth.presentation;

import com.ssafy.apseogage.gateway.auth.application.AuthServiceClient;
import com.ssafy.apseogage.gateway.common.api.ApiPaths;
import com.ssafy.apseogage.gateway.common.error.ErrorResponse;
import com.ssafy.apseogage.gateway.common.web.RequestIdFilter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 외부 인증 요청을 private Auth Service 계약으로 전달하는 Gateway 경계.
 *
 * <p><b>본문을 파싱하지 않는다.</b> 문자열 그대로 넘기고 Auth 의 상태·본문을 보존한다.
 * Gateway 가 같은 검증 규칙을 한 번 더 들고 있으면 두 곳이 어긋날 때
 * 오류 상세가 계약과 달라지고, 규칙이 두 군데 생긴다.
 *
 * <p><b>그래서 명세는 손으로 붙인다.</b> 전달만 하는 핸들러의 시그니처는
 * {@code String → String} 이라 springdoc 이 그대로 적으면 프론트 타입에
 * "본문은 문자열"이 박힌다. 실제 계약은 {@link SignupRequest}·{@link SignupResponse} 이고,
 * 이 클래스의 {@code @ApiResponses} 가 그것을 명세에 적는다.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/auth")
@Tag(name = "Auth", description = "회원가입·로그인. 인증이 필요 없는 공개 엔드포인트다 (공통규약 §2).")
public class AuthGatewayController {

	private final AuthServiceClient authServiceClient;

	public AuthGatewayController(AuthServiceClient authServiceClient) {
		this.authServiceClient = authServiceClient;
	}

	@Operation(summary = "이메일 회원가입 (AUTH-02)", description = """
			서비스 자체 이메일·비밀번호로 가입한다. 인증이 필요 없다.

			Gateway 는 `Idempotency-Key` 가 UUID 인지만 확인하고 본문은 그대로 Auth 로 넘긴다.
			내부 호출에 `X-Request-Id` 와 `X-Internal-Caller: gateway` 를 붙인다 (공통규약 §13.2).

			같은 `Idempotency-Key` 로 다시 요청하면 새 계정을 만들지 않고 `200` 으로 기존 세션을
			돌려준다. 최초 성공은 `201` 이다.""")
	@ApiResponses({
			@ApiResponse(responseCode = "201", description = "회원가입 성공",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = SignupResponse.class))),
			@ApiResponse(responseCode = "200",
					description = "같은 Idempotency-Key 재요청. 새 계정을 만들지 않고 기존 세션을 반환한다",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = SignupResponse.class))),
			@ApiResponse(responseCode = "400",
					description = "VALIDATION_ERROR — Idempotency-Key 누락·형식 오류, "
							+ "이메일 형식 오류, 비밀번호 정책 위반 (details 에 위반 규칙)",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "409",
					description = "EMAIL_ALREADY_EXISTS — 기존 로그인·계정 연결 안내, "
							+ "IDEMPOTENCY_KEY_REUSED — 같은 키로 다른 본문을 보냈거나 "
							+ "이전 가입 상태가 변경됨",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "503",
					description = "SERVICE_UNAVAILABLE — Auth Service 호출 실패. 재시도할 수 있다",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class)))})
	@PostMapping(value = "/signup", consumes = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<String> signup(
			@Parameter(description = "중복 실행 방지 키 (UUID)", required = true,
					example = "4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f")
			@RequestHeader("Idempotency-Key") UUID idempotencyKey,
			@io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = SignupRequest.class)))
			@RequestBody String body,
			HttpServletRequest request) {
		String requestId = (String) request.getAttribute(RequestIdFilter.ATTRIBUTE);
		return preserve(authServiceClient.signup(idempotencyKey, requestId, body));
	}

	@Operation(summary = "소셜 로그인 (AUTH-04)", description = """
			토스·카카오 인가 코드로 서비스 토큰을 발급한다. 인증이 필요 없다.

			처음 로그인하는 제공자 계정이면 새 사용자를 만들고 `isNewUser` 가 `true` 다.
			이미 연결된 수단이면 같은 `user.userId` 를 돌려준다 (FR-AUTH-008).

			**이메일이 같아도 기존 계정에 자동 병합하지 않는다.** 합치려면 본인인증·CI 확인을
			거친다 (AUTH-08 ~ AUTH-10).""")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "토큰 발급 성공",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = SocialLoginResponse.class))),
			@ApiResponse(responseCode = "400",
					description = "VALIDATION_ERROR — 미지원 provider, 필수값 누락",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "401",
					description = "SOCIAL_AUTH_FAILED — 인가 코드 만료·위조",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "502",
					description = "SOCIAL_PROVIDER_UNAVAILABLE — 제공자 장애. "
							+ "내부 세션을 만들지 않는다. 다른 로그인 방식 또는 재시도 안내",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "503",
					description = "SERVICE_UNAVAILABLE — Auth Service 호출 실패. 재시도할 수 있다",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class)))})
	@PostMapping(value = "/social/login", consumes = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<String> socialLogin(
			@io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = SocialLoginRequest.class)))
			@RequestBody String body,
			HttpServletRequest request) {
		String requestId = (String) request.getAttribute(RequestIdFilter.ATTRIBUTE);
		return preserve(authServiceClient.socialLogin(requestId, body));
	}

	@Operation(summary = "이메일 중복 확인 (AUTH-01)", description = """
			가입 전에 이메일이 쓸 수 있는지 확인한다. 인증이 필요 없다.
			사용 불가여도 `200` 이고 `available`·`reason` 으로 구분한다.""")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "확인 완료 (사용 불가도 200)",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = EmailAvailabilityResponse.class))),
			@ApiResponse(responseCode = "400", description = "VALIDATION_ERROR — email 파라미터 누락",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "429", description = "RATE_LIMITED — 계정 열거 방지 제한",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "503", description = "SERVICE_UNAVAILABLE — Auth Service 호출 실패",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class)))})
	@GetMapping("/email-availability")
	public ResponseEntity<String> emailAvailability(
			@Parameter(description = "확인할 이메일", required = true, example = "owner@example.com")
			@RequestParam String email,
			HttpServletRequest request) {
		return preserve(authServiceClient.emailAvailability(requestId(request), email));
	}

	@Operation(summary = "이메일 로그인 (AUTH-03)", description = """
			이메일·비밀번호로 서비스 토큰을 발급한다. 인증이 필요 없다.
			이메일과 비밀번호 중 무엇이 틀렸는지 구분하지 않는다 — 구분하면 가입된 이메일을 찾는 수단이 된다.""")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "로그인 성공",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = LoginResponse.class))),
			@ApiResponse(responseCode = "400", description = "VALIDATION_ERROR",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "401", description = "INVALID_CREDENTIALS — 이메일·비밀번호 불일치",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "429", description = "RATE_LIMITED — 연속 실패 제한",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "503", description = "SERVICE_UNAVAILABLE — Auth Service 호출 실패",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class)))})
	@PostMapping(value = "/login", consumes = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<String> login(
			@io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = LoginRequest.class)))
			@RequestBody String body,
			HttpServletRequest request) {
		return preserve(authServiceClient.login(requestId(request), body));
	}

	@Operation(summary = "토큰 재발급 (AUTH-05)", description = """
			Refresh Token 으로 Access Token 을 다시 받는다. Rotation 이라 응답의 `refreshToken` 도 새 값이고
			이전 값은 즉시 폐기된다. 인증이 필요 없다 — Refresh Token 자체가 자격증명이다.""")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "재발급 성공",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = RefreshTokenResponse.class))),
			@ApiResponse(responseCode = "400", description = "VALIDATION_ERROR — refreshToken 누락",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "401",
					description = "REFRESH_TOKEN_EXPIRED — 만료, 재로그인 필요 / REFRESH_TOKEN_INVALID — 위조·폐기된 토큰",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "503", description = "SERVICE_UNAVAILABLE — Auth Service 호출 실패",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class)))})
	@PostMapping(value = "/token/refresh", consumes = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<String> refreshToken(
			@io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = RefreshTokenRequest.class)))
			@RequestBody String body,
			HttpServletRequest request) {
		return preserve(authServiceClient.refreshToken(requestId(request), body));
	}

	@Operation(summary = "로그아웃 (AUTH-07)", description = """
			이 세션의 Refresh Token 을 즉시 폐기한다. 로그인한 사용자만 호출한다 (Bearer 필요).
			Access Token 은 무상태라 만료(30분)까지 유효하다. 모르는 토큰이어도 `204` 다 — 로그아웃은 멱등하다.""")
	@ApiResponses({
			@ApiResponse(responseCode = "204", description = "로그아웃 성공"),
			@ApiResponse(responseCode = "400", description = "VALIDATION_ERROR — refreshToken 누락",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "401", description = "UNAUTHORIZED — 토큰 없음·만료",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "503", description = "SERVICE_UNAVAILABLE — Auth Service 호출 실패",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class)))})
	@PostMapping(value = "/logout", consumes = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<String> logout(
			@io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = RefreshTokenRequest.class)))
			@RequestBody String body,
			HttpServletRequest request) {
		return preserve(authServiceClient.logout(requestId(request), body));
	}

	@Operation(summary = "비밀번호 재설정 메일 요청 (AUTH-13)", description = """
			LOCAL 계정 이메일로 재설정 링크를 요청한다. 인증이 필요 없다.
			**계정이 있어도 없어도 같은 `202` 와 같은 본문**이다 — 응답으로 가입 여부를 알 수 없다.
			Token 은 30분 유효·일회용이며 재요청 시 이전 Token 은 폐기된다.""")
	@ApiResponses({
			@ApiResponse(responseCode = "202", description = "요청 접수 (계정 존재 여부와 무관)",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = PasswordResetAcceptedResponse.class))),
			@ApiResponse(responseCode = "400", description = "VALIDATION_ERROR — 이메일 형식 오류",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "429", description = "RATE_LIMITED — 이메일·IP 요청 제한",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "503", description = "SERVICE_UNAVAILABLE — Auth Service 호출 실패",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class)))})
	@PostMapping(value = "/password-reset-requests", consumes = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<String> requestPasswordReset(
			@io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = PasswordResetRequest.class)))
			@RequestBody String body,
			HttpServletRequest request) {
		return preserve(authServiceClient.requestPasswordReset(requestId(request), body));
	}

	@Operation(summary = "비밀번호 재설정 확정 (AUTH-14)", description = """
			메일 링크의 Token 으로 새 비밀번호를 설정한다. 인증이 필요 없다.
			성공하면 그 계정의 기존 세션이 모두 끊긴다. 없는 Token 도 `410` 이다 — 유효한 Token 을 찾는 수단이 되지 않게.""")
	@ApiResponses({
			@ApiResponse(responseCode = "204", description = "재설정 완료"),
			@ApiResponse(responseCode = "400",
					description = "VALIDATION_ERROR — 비밀번호 정책 불충족 (details 에 위반 규칙), token 누락",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "409", description = "RESET_TOKEN_ALREADY_USED — 이미 사용했거나 재발급으로 폐기됨",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "410", description = "RESET_TOKEN_EXPIRED — 만료됐거나 없는 Token",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "503", description = "SERVICE_UNAVAILABLE — Auth Service 호출 실패",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class)))})
	@PostMapping(value = "/password-resets", consumes = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<String> confirmPasswordReset(
			@io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = PasswordResetConfirmRequest.class)))
			@RequestBody String body,
			HttpServletRequest request) {
		return preserve(authServiceClient.confirmPasswordReset(requestId(request), body));
	}

	private static String requestId(HttpServletRequest request) {
		return (String) request.getAttribute(RequestIdFilter.ATTRIBUTE);
	}

	/**
	 * Auth 의 상태·Content-Type·본문을 그대로 보존한다.
	 *
	 * <p>Token 이 든 응답이라 브라우저·중간 캐시에 남지 않게 막는다 (공통규약 §2).
	 */
	private static ResponseEntity<String> preserve(AuthServiceClient.AuthResponse response) {
		return ResponseEntity.status(response.status())
				.contentType(response.contentType())
				.cacheControl(CacheControl.noStore())
				.header(HttpHeaders.PRAGMA, "no-cache")
				.body(response.body());
	}
}
