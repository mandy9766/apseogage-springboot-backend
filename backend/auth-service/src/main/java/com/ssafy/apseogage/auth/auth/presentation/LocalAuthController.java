package com.ssafy.apseogage.auth.auth.presentation;

import com.ssafy.apseogage.auth.auth.application.LocalAuthService;
import com.ssafy.apseogage.auth.common.api.ApiPaths;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import java.util.UUID;

/**
 * 자체 계정 가입·로그인 (AUTH-01·02·03 을 Gateway 가 여기로 라우팅한다).
 *
 * <p><b>{@code /internal} 아래에 두는 이유.</b> Auth Service 는 외부 진입점이 아니다.
 * 공개 {@code /api/v1/auth/**} 는 Gateway 가 받아 이 경로로 넘긴다. Nginx 는
 * {@code /internal/} 을 외부로 라우팅하지 않고 내부 서비스는 공개 포트를 갖지 않는다
 * (공통규약 §13.1).
 *
 * <p><b>문맥 헤더를 받지 않는다.</b> 가입·로그인은 사용자 문맥이 아직 없는 호출이다
 * (공통규약 §13.3). {@code X-Request-Id}·{@code X-Internal-Caller} 만 오간다.
 */
@RestController
@RequestMapping(ApiPaths.INTERNAL + "/auth")
public class LocalAuthController {

	private final LocalAuthService localAuthService;

	public LocalAuthController(LocalAuthService localAuthService) {
		this.localAuthService = localAuthService;
	}

	/** AUTH-01. 형식이 틀린 이메일도 200 으로 답하고 {@code reason} 으로 구분한다. */
	@GetMapping("/email-availability")
	public EmailAvailabilityResponse emailAvailability(@RequestParam String email) {
		return EmailAvailabilityResponse.of(localAuthService.checkEmailAvailability(email));
	}

	/** AUTH-02. 이메일 로그인은 항상 신규이므로 {@code isNewUser} 는 true 다. */
	@PostMapping("/signup")
	public ResponseEntity<SessionResponse> signup(
			@RequestHeader("Idempotency-Key") UUID idempotencyKey,
			@Valid @RequestBody AuthRequests.Signup request) {
		var result = localAuthService.signupIdempotent(
				idempotencyKey,
				request.email(),
				request.password(),
				request.nickname(),
				request.termsAgreed(),
				request.identityVerificationId());
		SessionResponse response = SessionResponse.of(result.session(), true);
		return result.replayed()
				? ResponseEntity.ok(response)
				: ResponseEntity.status(HttpStatus.CREATED).body(response);
	}

	/** AUTH-03. 계약대로 {@code isNewUser} 는 항상 false 다. */
	@PostMapping("/login")
	public SessionResponse login(@Valid @RequestBody AuthRequests.Login request) {
		return SessionResponse.of(
				localAuthService.login(request.email(), request.password()), false);
	}
}
