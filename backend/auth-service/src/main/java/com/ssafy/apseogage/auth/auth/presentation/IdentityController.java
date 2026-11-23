package com.ssafy.apseogage.auth.auth.presentation;

import com.ssafy.apseogage.auth.auth.application.IdentityLinkResult;
import com.ssafy.apseogage.auth.auth.application.IdentityLinkService;
import com.ssafy.apseogage.auth.auth.application.IdentityUnlinkResult;
import com.ssafy.apseogage.auth.auth.application.LinkedIdentities;
import com.ssafy.apseogage.auth.common.api.ApiPaths;
import com.ssafy.apseogage.auth.common.api.PublicId;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import com.ssafy.apseogage.auth.common.error.ErrorResponse;
import com.ssafy.apseogage.auth.common.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 로그인 수단 연결·조회·해제 (AUTH-10·11·12 를 Gateway 가 여기로 라우팅한다).
 *
 * <p>{@link IdentityVerificationController} 와 같이 <b>{@code X-User-Id} 를 받는다</b> —
 * 로그인한 사용자가 자기 수단을 다루는 경로다 (공통규약 §13.2).
 *
 * <p>식별자 형식은 여기서 검증한다. {@code iv_}·{@code usr_}·{@code aid_} 가 아닌 값이
 * Redis 키·조회에 그대로 들어가지 않게 막는다 — 틀리면 {@code 400} 이다.
 */
@RestController
@RequestMapping(ApiPaths.INTERNAL + "/auth/identities")
public class IdentityController {

	private final IdentityLinkService identityLinkService;

	public IdentityController(IdentityLinkService identityLinkService) {
		this.identityLinkService = identityLinkService;
	}

	/**
	 * AUTH-10. {@code Idempotency-Key} 는 계약이 요구하므로 형식(UUID)을 검증하지만
	 * 결과를 저장하지는 않는다 — 토큰이 든 응답을 Redis 에 남길 수 없다 (NFR-008).
	 * 성공한 연결은 {@code VERIFIED} 기록을 지우므로 재요청은 수단을 두 번 옮기지 않는다.
	 */
	@PostMapping("/link")
	public IdentityLinkResult link(
			@RequestHeader("X-User-Id") long userId,
			@RequestHeader("Idempotency-Key") UUID idempotencyKey,
			@RequestBody AuthRequests.LinkIdentity request,
			HttpServletRequest http) {

		return identityLinkService.link(
				userId,
				parse(PublicId.Prefix.IDENTITY_VERIFICATION, request.identityVerificationId(),
						"identityVerificationId"),
				parse(PublicId.Prefix.USER, request.targetUserId(), "targetUserId"),
				request.consent(),
				requestId(http));
	}

	/** AUTH-11. */
	@GetMapping
	public LinkedIdentities list(@RequestHeader("X-User-Id") long userId) {
		return identityLinkService.list(userId);
	}

	/**
	 * AUTH-12. 본문이 없어도 받는다 — 그 경우 재인증이 없으니 {@code 401 REAUTH_REQUIRED} 다.
	 */
	@DeleteMapping("/{authIdentityId}")
	public IdentityUnlinkResult unlink(
			@RequestHeader("X-User-Id") long userId,
			@PathVariable String authIdentityId,
			@RequestBody(required = false) AuthRequests.UnlinkIdentity request,
			HttpServletRequest http) {

		return identityLinkService.unlink(
				userId,
				PublicId.parse(PublicId.Prefix.AUTH_IDENTITY, authIdentityId).value(),
				request == null ? null : request.reauth(),
				requestId(http));
	}

	/** 본문 필드의 형식 오류는 어느 필드인지 알려준다 (공통규약 §8). 경로 변수와 달리 여러 개라서다. */
	private static String parse(PublicId.Prefix prefix, String raw, String field) {
		try {
			return PublicId.parse(prefix, raw).value();
		} catch (IllegalArgumentException e) {
			throw new BusinessException(
					ErrorCode.VALIDATION_ERROR,
					List.of(ErrorResponse.FieldError.of(field, "식별자 형식이 올바르지 않습니다.")));
		}
	}

	private static String requestId(HttpServletRequest request) {
		return (String) request.getAttribute(RequestIdFilter.ATTRIBUTE);
	}
}
