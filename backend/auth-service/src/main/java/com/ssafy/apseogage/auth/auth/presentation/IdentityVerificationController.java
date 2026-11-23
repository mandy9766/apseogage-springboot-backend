package com.ssafy.apseogage.auth.auth.presentation;

import com.ssafy.apseogage.auth.auth.application.IdentityVerificationService;
import com.ssafy.apseogage.auth.auth.application.VerificationOutcome;
import com.ssafy.apseogage.auth.auth.application.VerificationStart;
import com.ssafy.apseogage.auth.common.api.ApiPaths;
import com.ssafy.apseogage.auth.common.api.PublicId;
import com.ssafy.apseogage.auth.common.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 본인인증 (AUTH-08 · AUTH-09 를 Gateway 가 여기로 라우팅한다).
 *
 * <p><b>{@code X-User-Id} 를 받는다.</b> 로그인·가입과 달리 인증을 마친 사용자가 부르는
 * 경로다 (공통규약 §13.2). PortOne 은 로그인 제공자가 아니라 <b>이미 로그인한 사용자가</b>
 * 다른 수단을 연결하려고 본인을 확인하는 절차다 (BR-024).
 *
 * <p>여기서 계정이 연결되지는 않는다. 연결은 AUTH-10 이다 (S15P21A308-428).
 */
@RestController
@RequestMapping(ApiPaths.INTERNAL + "/auth/identity-verifications")
public class IdentityVerificationController {

	/** {@code Location} 이 가리키는 공개 경로. 내부 경로를 노출하지 않는다. */
	private static final String PUBLIC_PATH = "/api/v1/auth/identity-verifications";

	private final IdentityVerificationService identityVerificationService;

	public IdentityVerificationController(
			IdentityVerificationService identityVerificationService) {
		this.identityVerificationService = identityVerificationService;
	}

	/**
	 * AUTH-08. 최초 발급은 {@code 201}, 같은 키의 재요청은 {@code 200} 이다.
	 *
	 * <p>{@code Location} 은 이어지는 <b>검증 경로</b>를 가리킨다. 본인인증 자원에는 조회
	 * 계약이 없다 — 계약 §2 의 예시가 사업장 URI 인 것은 오기다
	 * (Spec 2026-09-11-portone-identity-verification §요구사항과 차이).
	 */
	@PostMapping
	public ResponseEntity<IdentityVerificationResponse> start(
			@RequestHeader("X-User-Id") long userId,
			@RequestHeader("Idempotency-Key") UUID idempotencyKey,
			@RequestBody AuthRequests.StartIdentityVerification request) {

		VerificationStart start = identityVerificationService.start(
				userId, idempotencyKey.toString(), request.purpose());

		return ResponseEntity
				.status(start.created() ? HttpStatus.CREATED : HttpStatus.OK)
				.header(HttpHeaders.LOCATION,
						PUBLIC_PATH + "/" + start.identityVerificationId() + "/verify")
				.body(IdentityVerificationResponse.of(start));
	}

	/**
	 * AUTH-09. 연결 가능한 계정이 없어도 {@code 200} 이다 — 오류가 아니다.
	 *
	 * <p>식별자 형식을 먼저 검증한다. {@code iv_} 가 아닌 값이 Redis 키 뒤에 붙으면
	 * 다른 네임스페이스({@code auth:iv:idem:…})를 읽게 된다. 형식이 틀리면 {@code 400} 이다 —
	 * {@link PublicId#parse} 의 예외를 기존 핸들러가 그렇게 바꾼다.
	 */
	@PostMapping("/{identityVerificationId}/verify")
	public VerificationResultResponse verify(
			@RequestHeader("X-User-Id") long userId,
			@PathVariable String identityVerificationId,
			HttpServletRequest request) {

		VerificationOutcome outcome = identityVerificationService.verify(
				userId,
				PublicId.parse(PublicId.Prefix.IDENTITY_VERIFICATION, identityVerificationId).value(),
				(String) request.getAttribute(RequestIdFilter.ATTRIBUTE));

		return VerificationResultResponse.of(outcome);
	}
}
