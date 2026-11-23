package com.ssafy.apseogage.gateway.auth.presentation;

import com.ssafy.apseogage.gateway.auth.application.AuthServiceClient;
import com.ssafy.apseogage.gateway.auth.web.GatewayUserContext;
import com.ssafy.apseogage.gateway.common.api.ApiPaths;
import com.ssafy.apseogage.gateway.common.error.ErrorResponse;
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
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 가입 전 본인인증의 Gateway 경계 (AUTH-15 · AUTH-16).
 *
 * <p><b>공개 엔드포인트다.</b> 회원가입 폼 안에서 부르므로 토큰이 없다
 * ({@code GatewayAuthenticationFilter} 의 allowlist).
 *
 * <p><b>AUTH-08·09 와 경로를 나눈 것이 핵심이다.</b> 같은 경로를 공개로 바꾸면 로그인 상태의
 * 계정 연결(ACCOUNT_LINK)까지 인증이 풀린다. 여기서 만든 기록은 {@code purpose=SIGNUP} ·
 * 사용자 없음이라 AUTH-10·12 가 쓸 수 없다.
 *
 * <p>본문을 파싱하지 않는다 — 검증 규칙은 Auth 가 소유한다. 명세는 손으로 붙인다
 * ({@link AuthGatewayController} 와 같은 이유).
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/auth/signup-verifications")
@Tag(name = "Signup Verification",
		description = "회원가입 전 PortOne 본인인증. 인증이 필요 없는 공개 엔드포인트다.")
public class SignupVerificationGatewayController {

	private final AuthServiceClient authServiceClient;

	public SignupVerificationGatewayController(AuthServiceClient authServiceClient) {
		this.authServiceClient = authServiceClient;
	}

	@Operation(summary = "가입 전 본인인증 시작 (AUTH-15)", description = """
			회원가입 폼에서 휴대폰 본인인증을 시작한다. **인증이 필요 없다** — 아직 계정이 없다.

			본문이 없다. 목적은 경로가 `SIGNUP` 으로 고정한다 — 클라이언트가 고르게 두면 이
			공개 경로로 계정 연결용 기록을 만들 수 있다.

			응답의 `storeId`·`channelKey` 를 PortOne 브라우저 SDK 에 그대로 넘긴다. 키를 프론트
			번들에 박지 않기 위해 서버가 내려준다.

			같은 `Idempotency-Key` 로 다시 요청하면 새 건을 만들지 않고 `200` 으로 기존 것을 준다.""")
	@ApiResponses({
			@ApiResponse(responseCode = "201", description = "발급 성공. Location 에 검증 경로",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = IdentityVerificationStartResponse.class))),
			@ApiResponse(responseCode = "200",
					description = "같은 Idempotency-Key 재요청. 기존 건을 반환한다",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = IdentityVerificationStartResponse.class))),
			@ApiResponse(responseCode = "400",
					description = "VALIDATION_ERROR — Idempotency-Key 누락·형식 오류",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "409",
					description = "IDEMPOTENCY_KEY_REUSED — 같은 키를 다른 목적에 재사용",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "502",
					description = "PORTONE_UNAVAILABLE — 상점·채널 설정 없음",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "503",
					description = "SERVICE_UNAVAILABLE — Auth Service 호출 실패",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class)))})
	@PostMapping
	public ResponseEntity<String> start(
			@Parameter(description = "중복 실행 방지 키 (UUID)", required = true,
					example = "4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f")
			@RequestHeader("Idempotency-Key") UUID idempotencyKey,
			HttpServletRequest request) {
		return preserve(authServiceClient.startSignupVerification(
				idempotencyKey, GatewayUserContext.requestId(request)));
	}

	@Operation(summary = "가입 전 본인인증 검증 (AUTH-16)", description = """
			PortOne 서버에 조회해 인증 결과와 CI 를 확인한다. **판정은 여기서 난다** —
			SDK 반환값을 믿지 않는다 (FR-AUTH-007).

			이 CI 로 이미 가입한 계정이 있으면 `linkCandidate` 에 담아 `200` 으로 준다.
			오류가 아니다 — 화면은 "이미 가입된 계정" 으로 안내하고 로그인·비밀번호 재설정으로 보낸다.

			성공한 건은 회원가입(AUTH-02)의 `identityVerificationId` 로 한 번만 쓸 수 있다.""")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "검증 완료 (후보 없음도 200)",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = IdentityVerificationResultResponse.class))),
			@ApiResponse(responseCode = "400",
					description = "VALIDATION_ERROR — identityVerificationId 가 iv_ 형식이 아님",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "404",
					description = "VERIFICATION_NOT_FOUND — 없거나 만료(10분)된 건, 또는 가입용이 아닌 건",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "409",
					description = "VERIFICATION_NOT_COMPLETED — 사용자가 아직 인증을 마치지 않음",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "422",
					description = "VERIFICATION_FAILED — 실패·취소·만료, 또는 CI 미제공",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "502",
					description = "PORTONE_UNAVAILABLE — PortOne 조회 실패",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "503",
					description = "SERVICE_UNAVAILABLE — Auth Service 호출 실패",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class)))})
	@PostMapping("/{identityVerificationId}/verify")
	public ResponseEntity<String> verify(
			@Parameter(description = "AUTH-15 가 준 본인인증 식별자", required = true,
					example = "iv_01JT3K9M7XKPZ9WY2RTBCDEFGH")
			@PathVariable String identityVerificationId,
			HttpServletRequest request) {
		return preserve(authServiceClient.verifySignupVerification(
				GatewayUserContext.requestId(request), identityVerificationId));
	}

	/**
	 * Auth 의 상태·본문을 그대로 보존하고 저장을 막는다.
	 *
	 * <p>{@code no-store} 인 이유는 응답에 <b>연결 후보의 마스킹 이메일</b>이 들어가기
	 * 때문이다. 공용 캐시에 남을 값이 아니다.
	 */
	private static ResponseEntity<String> preserve(AuthServiceClient.AuthResponse response) {
		ResponseEntity.BodyBuilder builder = ResponseEntity.status(response.status())
				.contentType(response.contentType())
				.cacheControl(CacheControl.noStore());
		if (response.location() != null) {
			builder = builder.header(org.springframework.http.HttpHeaders.LOCATION,
					response.location());
		}
		return builder.body(response.body());
	}
}
