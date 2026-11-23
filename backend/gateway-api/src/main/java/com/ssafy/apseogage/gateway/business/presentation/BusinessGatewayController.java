package com.ssafy.apseogage.gateway.business.presentation;

import com.ssafy.apseogage.gateway.auth.application.AuthServiceClient;
import com.ssafy.apseogage.gateway.auth.application.UserPermissions;
import com.ssafy.apseogage.gateway.auth.web.GatewayUserContext;
import com.ssafy.apseogage.gateway.common.api.ApiPaths;
import com.ssafy.apseogage.gateway.common.error.BusinessException;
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
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 사업장 요청의 Gateway 경계 (BIZ-01~04).
 *
 * <p><b>여기가 Ownership 을 판정하는 자리다</b> (CLAUDE.md §5). JWT 가 준
 * {@code usr_} ID 로 권한을 가져와 (Redis → miss 면 Auth REST) 대상 사업장이 그 목록에
 * 있는지 본다. 없으면 <b>403 이 아니라 404</b> 다 — 403 은 그 사업장의 존재를 알려준다
 * (공통규약 §2).
 *
 * <p>판정 결과는 {@code X-User-Id} 로 내려간다 (§13.2). Auth 는 그 값을 신뢰하되
 * 사업장 접근 권한은 <b>스스로 다시 확인한다</b> — 판정이 두 겹이라 한쪽이 틀려도
 * 남의 사업장이 나가지 않는다.
 *
 * <p>{@link com.ssafy.apseogage.gateway.auth.presentation.AuthGatewayController} 와 같이
 * <b>본문을 파싱하지 않는다.</b> 검증 규칙은 Auth 가 소유한다.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/businesses")
@Tag(name = "Business", description = "사업장 생성·조회·수정·목록. 인증과 Ownership 판정이 필요하다.")
public class BusinessGatewayController {

	private final AuthServiceClient authServiceClient;
	private final GatewayUserContext userContext;

	public BusinessGatewayController(
			AuthServiceClient authServiceClient, GatewayUserContext userContext) {
		this.authServiceClient = authServiceClient;
		this.userContext = userContext;
	}

	@Operation(summary = "사업장 생성 (BIZ-01)", description = """
			사업장명·업종·최소 유지 희망 잔액으로 사업장을 만든다.

			아직 사업장이 없을 수 있으므로 **Ownership 판정 대상이 아니다** — 로그인 사용자
			판정만 한다. 최초 생성은 대표 사업장이 되고, 이후 생성은 대표를 덮어쓰지 않는다.

			Gateway 는 `Idempotency-Key` 가 UUID 인지만 확인하고 본문은 그대로 Auth 로 넘긴다.
			같은 키로 다시 요청하면 새 사업장을 만들지 않고 `200` 으로 기존 것을 돌려준다.""")
	@ApiResponses({
			@ApiResponse(responseCode = "201", description = "생성 성공. Location 에 조회 URL",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = BusinessResponse.class))),
			@ApiResponse(responseCode = "200",
					description = "같은 Idempotency-Key 재요청. 새 사업장을 만들지 않고 기존 것을 반환한다",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = BusinessResponse.class))),
			@ApiResponse(responseCode = "400",
					description = "VALIDATION_ERROR — Idempotency-Key 누락·형식 오류, "
							+ "필수값 누락 (details 에 누락 항목). 저장하지 않는다",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "401",
					description = "UNAUTHORIZED — Access Token 없음·만료·위조",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "409",
					description = "IDEMPOTENCY_KEY_REUSED — 같은 키로 다른 본문을 보냈다",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "503",
					description = "SERVICE_UNAVAILABLE — Auth Service 호출 실패. 재시도할 수 있다",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class)))})
	@PostMapping
	public ResponseEntity<String> create(
			@Parameter(description = "중복 실행 방지 키 (UUID)", required = true,
					example = "4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f")
			@RequestHeader("Idempotency-Key") UUID idempotencyKey,
			@io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = BusinessCreateRequest.class)))
			@RequestBody String body,
			HttpServletRequest request) {
		return preserve(authServiceClient.createBusiness(
				internalUserId(request), idempotencyKey, requestId(request), body));
	}

	@Operation(summary = "내 사업장 목록 조회 (BIZ-04)", description = """
			인증 사용자가 접근할 수 있는 사업장을 준다. `userId` 를 요청받지 않는다 —
			서버가 토큰의 사용자로 소유·활성 멤버십을 조회한다.

			탈퇴·권한 해제된 사업장과 남의 사업장은 포함되지 않는다. 사업장이 없으면
			빈 `content` 와 0건 메타데이터다 — 그 상태가 온보딩의 시작점이다.

			Query 는 공통 `page`·`size` 를 그대로 전달한다 (공통규약 §4).""")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "조회 성공",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = BusinessPageResponse.class))),
			@ApiResponse(responseCode = "400",
					description = "VALIDATION_ERROR — page/size 범위 위반",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "401",
					description = "UNAUTHORIZED — Access Token 없음·만료·위조",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "503",
					description = "SERVICE_UNAVAILABLE — Auth Service 호출 실패. 재시도할 수 있다",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class)))})
	@GetMapping
	public ResponseEntity<String> list(HttpServletRequest request) {
		return preserve(authServiceClient.listBusinesses(
				internalUserId(request), requestId(request), request.getQueryString()));
	}

	@Operation(summary = "사업장 조회 (BIZ-02)", description = """
			사업장 상세를 준다. 접근 권한이 없거나 없는 사업장이면 **404** 다 —
			403 은 그 사업장이 존재한다는 사실을 알려준다 (공통규약 §2).

			응답의 `ETag` 를 BIZ-03 의 `If-Match` 로 되돌려 보낸다.""")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "조회 성공. ETag 포함",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = BusinessResponse.class))),
			@ApiResponse(responseCode = "401",
					description = "UNAUTHORIZED — Access Token 없음·만료·위조",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "404",
					description = "RESOURCE_NOT_FOUND — 없는 사업장과 남의 사업장을 구분하지 않는다",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "503",
					description = "SERVICE_UNAVAILABLE — Auth Service 호출 실패. 재시도할 수 있다",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class)))})
	@GetMapping("/{businessId}")
	public ResponseEntity<String> read(
			@Parameter(description = "사업장 공개 ID", required = true,
					example = "biz_01JAV8K3M2Q8XZPWY4RTBCDEFG")
			@PathVariable String businessId, HttpServletRequest request) {
		return preserve(authServiceClient.readBusiness(
				ownedUserId(request, businessId), requestId(request), businessId));
	}

	@Operation(summary = "사업장 정보 수정 (BIZ-03)", description = """
			BIZ-02 가 준 `ETag` 를 `If-Match` 로 실어야 한다. 그 사이 누가 먼저 고쳤으면
			`409 VERSION_CONFLICT` 다 — 마지막 저장이 이기지 않는다.

			본문은 그대로 Auth 로 넘긴다. 검증 규칙은 Auth 가 소유한다.""")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "수정 성공. 새 ETag 포함",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = BusinessResponse.class))),
			@ApiResponse(responseCode = "400",
					description = "VALIDATION_ERROR — If-Match 누락, 값 형식 오류",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "401",
					description = "UNAUTHORIZED — Access Token 없음·만료·위조",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "404",
					description = "RESOURCE_NOT_FOUND — 없는 사업장과 남의 사업장을 구분하지 않는다",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "409",
					description = "VERSION_CONFLICT — If-Match 가 현재 버전과 다르다",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class))),
			@ApiResponse(responseCode = "503",
					description = "SERVICE_UNAVAILABLE — Auth Service 호출 실패. 재시도할 수 있다",
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = ErrorResponse.class)))})
	@PatchMapping("/{businessId}")
	public ResponseEntity<String> update(
			@Parameter(description = "사업장 공개 ID", required = true,
					example = "biz_01JAV8K3M2Q8XZPWY4RTBCDEFG")
			@PathVariable String businessId,
			@Parameter(description = "BIZ-02 가 준 ETag", required = true)
			@RequestHeader(HttpHeaders.IF_MATCH) String ifMatch,
			@io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
					content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
							schema = @Schema(implementation = BusinessCreateRequest.class)))
			@RequestBody String body,
			HttpServletRequest request) {
		return preserve(authServiceClient.updateBusiness(
				ownedUserId(request, businessId), requestId(request), businessId, ifMatch, body));
	}

	/**
	 * 그 사업장에 접근할 수 있는지 판정하고 내부 사용자 ID 를 돌려준다.
	 *
	 * <p>사업장 Ownership 은 이 경로에만 필요하므로 {@link GatewayUserContext} 가 아니라
	 * 여기 남는다. 사용자 판정 자체는 모든 인증 경로가 똑같이 하므로 그쪽이 갖는다.
	 */
	private long ownedUserId(HttpServletRequest request, String businessId) {
		UserPermissions permissions = userContext.permissions(request);
		if (permissions.access(businessId).isEmpty()) {
			// 없는 사업장과 남의 사업장을 구분하지 않는다.
			throw BusinessException.notFound();
		}
		return GatewayUserContext.requireInternalUserId(permissions);
	}

	private long internalUserId(HttpServletRequest request) {
		return userContext.internalUserId(request);
	}

	private static String requestId(HttpServletRequest request) {
		return GatewayUserContext.requestId(request);
	}

	/** Auth 의 상태·Content-Type·본문·{@code ETag} 를 그대로 보존한다. */
	private static ResponseEntity<String> preserve(AuthServiceClient.AuthResponse response) {
		ResponseEntity.BodyBuilder builder = ResponseEntity.status(response.status())
				.contentType(response.contentType());
		if (response.etag() != null) {
			builder = builder.eTag(response.etag());
		}
		if (response.location() != null) {
			builder = builder.header(HttpHeaders.LOCATION, response.location());
		}
		return builder.body(response.body());
	}
}
