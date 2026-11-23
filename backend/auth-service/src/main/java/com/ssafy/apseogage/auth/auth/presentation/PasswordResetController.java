package com.ssafy.apseogage.auth.auth.presentation;

import com.ssafy.apseogage.auth.auth.application.PasswordResetIssued;
import com.ssafy.apseogage.auth.auth.application.PasswordResetService;
import com.ssafy.apseogage.auth.auth.infrastructure.PasswordResetMailSender;
import com.ssafy.apseogage.auth.common.api.ApiPaths;
import jakarta.validation.Valid;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 비밀번호 재설정 (AUTH-13·14 를 Gateway 가 여기로 라우팅한다).
 */
@RestController
@RequestMapping(ApiPaths.INTERNAL + "/auth")
public class PasswordResetController {

	private static final Logger log = LoggerFactory.getLogger(PasswordResetController.class);

	private final PasswordResetService passwordResetService;
	private final PasswordResetMailSender mailSender;
	private final PasswordResetResponseTiming responseTiming;
	private final boolean exposeTokenTestMode;

	public PasswordResetController(
			PasswordResetService passwordResetService,
			PasswordResetMailSender mailSender,
			PasswordResetResponseTiming responseTiming,
			@Value("${apseogage.auth.password-reset.expose-token-test-mode:false}")
			boolean exposeTokenTestMode) {
		this.passwordResetService = passwordResetService;
		this.mailSender = mailSender;
		this.responseTiming = responseTiming;
		this.exposeTokenTestMode = exposeTokenTestMode;
		if (exposeTokenTestMode) {
			log.warn("expose-token-test-mode 가 켜져 있다 — 재설정 Token 이 응답으로도 나간다. "
					+ "메일과 별개로 응답만 보고도 남의 비밀번호를 바꿀 수 있다. 로컬 전용, 운영에서는 켜지 않는다");
		}
	}

	/**
	 * AUTH-13.
	 *
	 * <p>계정이 없어도 같은 202 를 돌려준다. 계약 §2 가 "존재·부재 이메일에 상태·본문·헤더
	 * 차이가 없어야 한다"고 못박고 있고, {@code Location} 도 반환하지 않는다 —
	 * 내부 발송 Job ID 를 노출하지 않기 위한 공통 202 규칙의 예외다.
	 *
	 * <p>발급된 Token 원문은 <b>응답에 넣지 않고 버린다.</b> 대신 {@link PasswordResetMailSender}가
	 * 가입된 이메일로 재설정 링크를 비동기 발송한다 (S15P21A308-452).
	 *
	 * <p><b>예외 — 테스트 모드.</b> 메일 서버를 붙이지 않은 로컬 환경을 위해, 플래그가 켜져
	 * 있으면 Token 을 응답에도 담는다. 그 순간 위 §2 계약은 성립하지 않는다 — 토큰의 유무가
	 * 계정 존재를 드러내고, 아무 이메일로나 남의 비밀번호를 바꿀 수 있다.
	 * 기본값은 꺼짐이고 로컬 profile 에서만 켠다 (운영은 항상 꺼짐).
	 */
	@PostMapping("/password-reset-requests")
	@ResponseStatus(HttpStatus.ACCEPTED)
	public PasswordResetAcceptedResponse requestReset(
			@Valid @RequestBody AuthRequests.PasswordResetRequest request) {

		long startedAt = responseTiming.start();
		try {
			Optional<PasswordResetIssued> issued = passwordResetService.requestReset(request.email());
			// 메일 발송은 비동기라 여기서 기다리지 않는다 — 응답시간에 반영되면 계정 존재가 샌다.
			issued.ifPresent(mailSender::send);
			// 결과를 응답에 반영하지 않는 것이 의도다. 분기하면 계정 존재 여부가 드러난다.
			if (exposeTokenTestMode) {
				return issued
						.map(PasswordResetIssued::rawToken)
						.map(PasswordResetAcceptedResponse::withToken)
						.orElseGet(PasswordResetAcceptedResponse::alwaysSame);
			}
			return PasswordResetAcceptedResponse.alwaysSame();
		} finally {
			// 트랜잭션과 DB 잠금이 끝난 뒤 HTTP 경계에서만 기다린다.
			responseTiming.pad(startedAt);
		}
	}

	/** AUTH-14. 성공하면 본문 없이 204 다. */
	@PostMapping("/password-resets")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void confirmReset(@Valid @RequestBody AuthRequests.PasswordResetConfirm request) {
		passwordResetService.confirmReset(request.token(), request.newPassword());
	}
}
