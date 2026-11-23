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
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 로그인 수단 연결·조회·해제의 Gateway 경계 (AUTH-10 · AUTH-11 · AUTH-12).
 *
 * <p>{@link IdentityVerificationGatewayController} 와 같은 규칙이다 — 인증 필요(allowlist 에
 * 없음), 사업장 Ownership 판정 없음(계정 단위), 본문은 파싱하지 않고 전달. 검증 규칙은
 * Auth 가 소유한다.
 *
 * <p>AUTH-10 응답에는 새 토큰이 든다. 어느 응답도 캐시에 남기지 않는다 (공통규약 §2).
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/auth/identities")
@Tag(name = "Identity",
		description = "로그인 수단 연결·조회·해제. 로그인한 사용자만 호출한다. "
				+ "연결은 CI 일치와 사용자 동의가 모두 있어야 한다 (BR-025).")
public class IdentityGatewayController {

	private final AuthServiceClient authServiceClient;
	private final GatewayUserContext userContext;

	public IdentityGatewayController(
			AuthServiceClient authServiceClient, GatewayUserContext userContext) {
		this.authServiceClient = authServiceClient;
		this.userContext = userContext;
	}

	@Operation(summary = "계정 연결 (AUTH-10)", description = """
			AUTH-09 가 `VERIFIED` 로 판정한 본인인증을 근거로, 현재 로그인한 계정의 로그인 수단을
			`targetUserId`(AUTH-09 의 `linkCandidate.userId`) 계정으로 옮긴다. `consent` 가 `true` 여야 한다.

			판정 근거는 서버가 저장한 후보다 — 다른 `usr_` 를 넣으면 `409 CI_MISMATCH`. 이메일·이름이
			같아도 CI 가 다르면 연결하지 않는다 (BR-026).

			성공하면 **대상 계정 기준으로 새 토큰**을 준다. 현재 계정의 세션은 모두 끊긴다.
			사업장·데이터는 옮기지 않는다. 한 번의 본인인증은 한 번만 쓸 수 있다.""")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "연결 성공 · 대상 사용자 기준 토큰 재발급",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = IdentityLinkResponse.class))),
			@ApiResponse(responseCode = "400",
					description = "VALIDATION_ERROR — 식별자 형식, Idempotency-Key 누락·형식 오류",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "401",
					description = "UNAUTHORIZED — 토큰 없음·만료·모르는 사용자",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "404",
					description = "VERIFICATION_NOT_FOUND — 본인인증이 없거나·만료됐거나·남의 것 / "
							+ "USER_NOT_FOUND — 대상 계정 없음 / IDENTITY_NOT_FOUND — 옮길 수단 없음(이미 옮김)",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "409",
					description = "CI_MISMATCH — 대상이 이 CI 의 주인이 아님. 별도 계정 / "
							+ "ALREADY_LINKED — 대상에 같은 제공자가 이미 있음 / "
							+ "VERIFICATION_NOT_COMPLETED — 아직 검증(AUTH-09)을 마치지 않음",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "422",
					description = "CONSENT_REQUIRED — consent 가 true 가 아님 / "
							+ "VERIFICATION_EXPIRED — 연결 유효 시간(10분) 초과. 본인인증부터 재시도",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "503",
					description = "SERVICE_UNAVAILABLE — Auth Service 호출 실패 또는 본인인증 기록 조회 실패",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class)))})
	@PostMapping(path = "/link", consumes = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<String> link(
			@Parameter(description = "중복 실행 방지 키 (UUID)", required = true,
					example = "4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f")
			@RequestHeader("Idempotency-Key") UUID idempotencyKey,
			@io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = IdentityLinkRequest.class)))
			@RequestBody String body,
			HttpServletRequest request) {
		return preserve(authServiceClient.linkIdentity(
				userContext.internalUserId(request),
				idempotencyKey,
				GatewayUserContext.requestId(request),
				body));
	}

	@Operation(summary = "연결된 로그인 수단 조회 (AUTH-11)", description = """
			마이페이지용. 현재 계정의 로그인 수단과 해제 가능 여부(`removable` — 마지막 1개는 false),
			본인인증 완료 여부(`identityVerified`)를 준다. CI 원문·비밀번호는 없다.""")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "조회 성공",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = IdentitiesResponse.class))),
			@ApiResponse(responseCode = "401",
					description = "UNAUTHORIZED — 토큰 없음·만료·모르는 사용자",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "503",
					description = "SERVICE_UNAVAILABLE — Auth Service 호출 실패",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class)))})
	@GetMapping
	public ResponseEntity<String> list(HttpServletRequest request) {
		return preserve(authServiceClient.listIdentities(
				userContext.internalUserId(request),
				GatewayUserContext.requestId(request)));
	}

	@Operation(summary = "로그인 수단 해제 (AUTH-12)", description = """
			재인증(`PASSWORD` 또는 `IDENTITY_VERIFICATION`)에 성공한 경우에만 해제한다.
			마지막 하나 남은 수단은 해제할 수 없다 (FR-AUTH-003·011).

			`IDENTITY_VERIFICATION` 은 AUTH-09 에서 `VERIFIED` 이고 **연결 후보가 없는**(내 CI 인) 본인인증만
			인정한다. 해제한 수단으로는 더 이상 로그인할 수 없고, 같은 이메일·소셜 계정으로 다시
			가입하면 새 계정이 된다.""")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "해제 성공",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = IdentityUnlinkResponse.class))),
			@ApiResponse(responseCode = "400",
					description = "VALIDATION_ERROR — authIdentityId 가 aid_ 형식이 아님",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "401",
					description = "UNAUTHORIZED — 토큰 없음·만료 / REAUTH_REQUIRED — 재인증 실패 또는 미수행",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "404",
					description = "IDENTITY_NOT_FOUND — 없거나 남의 로그인 수단",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "409",
					description = "LAST_IDENTITY_NOT_REMOVABLE — 마지막 로그인 수단은 해제 불가",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "503",
					description = "SERVICE_UNAVAILABLE — Auth Service 호출 실패 또는 본인인증 기록 조회 실패",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class)))})
	@DeleteMapping("/{authIdentityId}")
	public ResponseEntity<String> unlink(
			@Parameter(description = "로그인 수단 공개 ID", required = true,
					example = "aid_01JT5AM7XKPZ9WY2RTBCDEFGH")
			@PathVariable String authIdentityId,
			@io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = IdentityUnlinkRequest.class)))
			@RequestBody(required = false) String body,
			HttpServletRequest request) {
		return preserve(authServiceClient.unlinkIdentity(
				userContext.internalUserId(request),
				GatewayUserContext.requestId(request),
				authIdentityId,
				body));
	}

	/** Auth 의 상태·Content-Type·본문을 그대로 보존하고, 캐시에 남지 않게 막는다 (공통규약 §2). */
	private static ResponseEntity<String> preserve(AuthServiceClient.AuthResponse response) {
		return ResponseEntity.status(response.status())
				.contentType(response.contentType())
				.cacheControl(CacheControl.noStore())
				.header(HttpHeaders.PRAGMA, "no-cache")
				.body(response.body());
	}
}
