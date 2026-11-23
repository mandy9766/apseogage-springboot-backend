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
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 본인인증 요청의 Gateway 경계 (AUTH-08 · AUTH-09).
 *
 * <p>{@link AuthGatewayController} 와 나눈 이유는 <b>인증이 필요하기 때문</b>이다. 저쪽은
 * 공개 엔드포인트만 모아두었고 여기는 로그인한 사용자만 부른다 —
 * {@code GatewayAuthenticationFilter} 의 allowlist 에 넣지 않으므로 기본값대로 막힌다.
 *
 * <p>사업장을 지목하지 않으므로 Ownership 판정은 하지 않고 사용자만 확인한다.
 * 본인인증은 계정 단위이지 사업장 단위가 아니다.
 *
 * <p>다른 Gateway Controller 와 같이 <b>본문을 파싱하지 않는다.</b> 검증 규칙은 Auth 가
 * 소유한다. 그래서 명세는 손으로 붙인다 — 전달만 하는 핸들러의 시그니처는
 * {@code String → String} 이라 springdoc 이 그대로 적으면 프론트 타입에 "본문은 문자열"이
 * 박힌다 ({@link AuthGatewayController} 와 같은 이유).
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/auth/identity-verifications")
@Tag(name = "Identity Verification",
		description = "PortOne V2 본인인증 시작·서버 검증. 로그인한 사용자만 호출한다. "
				+ "PortOne 은 로그인 제공자가 아니라 계정 연결을 위한 본인 확인 수단이다 (BR-024).")
public class IdentityVerificationGatewayController {

	private final AuthServiceClient authServiceClient;
	private final GatewayUserContext userContext;

	public IdentityVerificationGatewayController(
			AuthServiceClient authServiceClient, GatewayUserContext userContext) {
		this.authServiceClient = authServiceClient;
		this.userContext = userContext;
	}

	@Operation(summary = "본인인증 시작 (AUTH-08)", description = """
			PortOne V2 본인인증을 시작하기 위한 식별자와 SDK 호출 정보를 발급한다.
			식별자는 서버가 만들고, 클라이언트는 `storeId`·`channelKey`·`identityVerificationId` 로
			PortOne SDK 를 띄운다. 이 단계에서 PortOne 을 호출하지는 않는다.

			`Location` 은 이어지는 검증 경로(`/verify`)를 가리킨다. 본인인증 자원에는 조회 계약이 없다.

			같은 `Idempotency-Key` 로 다시 요청하면 새 자원을 만들지 않고 `200` 으로 기존 것을
			돌려준다. 최초 발급은 `201` 이다. 같은 키에 다른 `purpose` 는 `409` 다.""")
	@ApiResponses({
			@ApiResponse(responseCode = "201", description = "발급 성공",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = IdentityVerificationStartResponse.class))),
			@ApiResponse(responseCode = "200",
					description = "같은 Idempotency-Key 재요청. 새 자원을 만들지 않는다",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = IdentityVerificationStartResponse.class))),
			@ApiResponse(responseCode = "400",
					description = "VALIDATION_ERROR — 지원하지 않는 purpose, Idempotency-Key 누락·형식 오류",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "401",
					description = "UNAUTHORIZED — 토큰 없음·만료·모르는 사용자",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "409",
					description = "IDEMPOTENCY_KEY_REUSED — 같은 키를 다른 purpose 에 재사용",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "502",
					description = "PORTONE_UNAVAILABLE — 상점·채널 미설정. 기존 로그인은 유지된다",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "503",
					description = "SERVICE_UNAVAILABLE — Auth Service 호출 실패 또는 발급 기록 저장 실패",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class)))})
	@PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<String> start(
			@Parameter(description = "중복 실행 방지 키 (UUID)", required = true,
					example = "4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f")
			@RequestHeader("Idempotency-Key") UUID idempotencyKey,
			@io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = IdentityVerificationStartRequest.class)))
			@RequestBody String body,
			HttpServletRequest request) {
		return preserve(authServiceClient.startIdentityVerification(
				userContext.internalUserId(request),
				idempotencyKey,
				GatewayUserContext.requestId(request),
				body));
	}

	@Operation(summary = "본인인증 결과 검증 (AUTH-09)", description = """
			서버가 PortOne 에 직접 조회해 `VERIFIED` 와 CI 를 확인한다. 클라이언트가 보낸 결과는
			신뢰하지 않는다 (FR-AUTH-007).

			CI 가 같은 기존 계정이 있으면 `linkable: true` 와 마스킹 요약(`linkCandidate`)을 준다.
			**계정은 연결되지 않는다** — 연결은 사용자 동의를 받는 AUTH-10 이 한다 (BR-025).
			CI 원문·해시는 어떤 응답에도 없다 (NFR-032).

			연결 가능한 계정이 없어도 `200` 이다. 이미 검증된 식별자를 다시 부르면 PortOne 을 다시
			묻지 않고 저장된 결과를 준다.""")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "검증 완료 (linkable: false 도 200)",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = IdentityVerificationResultResponse.class))),
			@ApiResponse(responseCode = "400",
					description = "VALIDATION_ERROR — identityVerificationId 가 iv_ 형식이 아님",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "401",
					description = "UNAUTHORIZED — 토큰 없음·만료·모르는 사용자",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "404",
					description = "VERIFICATION_NOT_FOUND — 없거나·만료됐거나·남의 식별자. 처음부터 다시 시작",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "409",
					description = "VERIFICATION_NOT_COMPLETED — 사용자가 아직 인증 창을 마치지 않음. 다시 시도",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "422",
					description = "VERIFICATION_FAILED — 실패·취소·만료, 또는 인증사가 CI 를 주지 않음. "
							+ "계정을 연결하지 않고 기존 로그인 유지 (FR-AUTH-010)",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "502",
					description = "PORTONE_UNAVAILABLE — PortOne 장애·타임아웃·미설정",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "503",
					description = "SERVICE_UNAVAILABLE — Auth Service 호출 실패 또는 발급 기록 조회 실패",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class)))})
	@PostMapping("/{identityVerificationId}/verify")
	public ResponseEntity<String> verify(
			@Parameter(description = "AUTH-08 이 발급한 식별자", required = true,
					example = "iv_01JT3K9M7XKPZ9WY2RTBCDEFGH")
			@PathVariable String identityVerificationId, HttpServletRequest request) {
		return preserve(authServiceClient.verifyIdentityVerification(
				userContext.internalUserId(request),
				GatewayUserContext.requestId(request),
				identityVerificationId));
	}

	/**
	 * Auth 의 상태·Content-Type·본문·{@code Location} 을 그대로 보존한다.
	 *
	 * <p>본인 확인 결과가 든 응답이라 브라우저·중간 캐시에 남지 않게 막는다 (공통규약 §2).
	 */
	private static ResponseEntity<String> preserve(AuthServiceClient.AuthResponse response) {
		ResponseEntity.BodyBuilder builder = ResponseEntity.status(response.status())
				.contentType(response.contentType())
				.cacheControl(CacheControl.noStore())
				.header(HttpHeaders.PRAGMA, "no-cache");
		if (response.location() != null) {
			// 자원 URI 를 아는 쪽은 Auth 다. Gateway 가 합성하지 않는다.
			builder = builder.header(HttpHeaders.LOCATION, response.location());
		}
		return builder.body(response.body());
	}
}
