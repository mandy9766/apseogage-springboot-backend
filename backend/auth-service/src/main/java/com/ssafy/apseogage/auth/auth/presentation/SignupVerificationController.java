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
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 가입 전 본인인증 (AUTH-15 · AUTH-16).
 *
 * <p><b>{@code X-User-Id} 를 받지 않는다.</b> 로그인 전에 부르는 경로라 사용자가 없다.
 * 그래서 {@link IdentityVerificationController}(AUTH-08·09)와 <b>경로를 나눴다</b> —
 * 한 경로를 공개로 바꾸면 로그인 상태의 계정 연결(ACCOUNT_LINK)까지 인증이 풀린다.
 *
 * <p>여기서 만들어진 기록은 {@code purpose=SIGNUP} 이고 사용자 없음으로 저장된다.
 * AUTH-10(계정 연결)·AUTH-12(재인증)는 {@code X-User-Id} 로 주인을 확인하므로 이 기록을
 * 쓸 수 없다.
 *
 * <p>계정은 여기서 만들어지지 않는다. 가입(AUTH-02)이 {@code identityVerificationId} 를
 * 받아 CI 행을 만든다.
 */
@RestController
@RequestMapping(ApiPaths.INTERNAL + "/auth/signup-verifications")
public class SignupVerificationController {

	/** {@code Location} 이 가리키는 공개 경로. 내부 경로를 노출하지 않는다. */
	private static final String PUBLIC_PATH = "/api/v1/auth/signup-verifications";

	private final IdentityVerificationService identityVerificationService;

	public SignupVerificationController(
			IdentityVerificationService identityVerificationService) {
		this.identityVerificationService = identityVerificationService;
	}

	/** AUTH-15. 최초 발급은 {@code 201}, 같은 키의 재요청은 {@code 200} 이다. */
	@PostMapping
	public ResponseEntity<IdentityVerificationResponse> start(
			@RequestHeader("Idempotency-Key") UUID idempotencyKey) {

		VerificationStart start =
				identityVerificationService.startForSignup(idempotencyKey.toString());

		return ResponseEntity
				.status(start.created() ? HttpStatus.CREATED : HttpStatus.OK)
				.header(HttpHeaders.LOCATION,
						PUBLIC_PATH + "/" + start.identityVerificationId() + "/verify")
				.body(IdentityVerificationResponse.of(start));
	}

	/**
	 * AUTH-16. 이 CI 의 주인이 이미 있으면 {@code linkCandidate} 에 담아 {@code 200} 으로
	 * 준다 — 오류가 아니다. 화면은 그때 "이미 가입된 계정"으로 안내한다.
	 *
	 * <p>식별자 형식을 먼저 검증한다. {@code iv_} 가 아닌 값이 Redis 키 뒤에 붙으면 다른
	 * 네임스페이스를 읽게 된다 ({@link IdentityVerificationController} 와 같은 이유).
	 */
	@PostMapping("/{identityVerificationId}/verify")
	public VerificationResultResponse verify(
			@PathVariable String identityVerificationId, HttpServletRequest request) {

		VerificationOutcome outcome = identityVerificationService.verifyForSignup(
				PublicId.parse(PublicId.Prefix.IDENTITY_VERIFICATION, identityVerificationId).value(),
				(String) request.getAttribute(RequestIdFilter.ATTRIBUTE));

		return VerificationResultResponse.of(outcome);
	}
}
