package com.ssafy.apseogage.gateway.auth.application;

import java.util.UUID;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;

public interface AuthServiceClient {

	UserSessionState sessionState(String userPublicId, String requestId);

	AuthResponse signup(UUID idempotencyKey, String requestId, String body);

	/**
	 * AUTH-04 소셜 로그인.
	 *
	 * <p>{@code Idempotency-Key} 를 받지 않는다. 계약에 없고, 같은 요청을 다시 보내도
	 * 같은 {@code (provider, providerUserId)} 가 같은 사용자로 수렴한다.
	 */
	AuthResponse socialLogin(String requestId, String body);

	/** AUTH-01 이메일 중복 확인. {@code email} 은 쿼리스트링으로 전달한다. */
	AuthResponse emailAvailability(String requestId, String email);

	/** AUTH-03 이메일 로그인. */
	AuthResponse login(String requestId, String body);

	/** AUTH-05 토큰 재발급. 본문의 refreshToken 이 자격증명이다. */
	AuthResponse refreshToken(String requestId, String body);

	/**
	 * AUTH-07 로그아웃. 인증 필요 경로지만 Auth 는 본문의 refreshToken 으로 대상을 정하므로
	 * {@code X-User-Id} 를 넘기지 않는다.
	 */
	AuthResponse logout(String requestId, String body);

	/** AUTH-13 재설정 메일 요청. 계정 존재 여부와 무관하게 항상 같은 202 다. */
	AuthResponse requestPasswordReset(String requestId, String body);

	/** AUTH-14 재설정 확정. */
	AuthResponse confirmPasswordReset(String requestId, String body);

	/**
	 * AUTH-I01 권한 조회.
	 *
	 * <p><b>타임아웃 1초.</b> 모든 요청 경로에 있으므로 여기서 늦어지면 전체가 늦어진다
	 * (공통규약 §13.5).
	 *
	 * @throws com.ssafy.apseogage.gateway.common.error.BusinessException
	 *     확인할 수 없으면 {@code SERVICE_UNAVAILABLE} — 통과시키지 않는다 (fail-closed)
	 */
	UserPermissions permissions(String userPublicId, String requestId);

	/**
	 * AUTH-08 본인인증 시작.
	 *
	 * <p>로그인 후 경로라 {@code X-User-Id} 를 함께 보낸다 (공통규약 §13.2).
	 */
	AuthResponse startIdentityVerification(
			long userId, UUID idempotencyKey, String requestId, String body);

	/**
	 * AUTH-15 가입 전 본인인증 시작. 로그인 전이라 {@code X-User-Id} 가 없다.
	 *
	 * <p>본문도 없다 — purpose 는 경로가 정한다({@code SIGNUP}). 클라이언트가 purpose 를
	 * 고르게 두면 이 공개 경로로 {@code ACCOUNT_LINK} 기록을 만들 수 있다.
	 */
	AuthResponse startSignupVerification(UUID idempotencyKey, String requestId);

	/** AUTH-16 가입 전 본인인증 검증. 본문이 없고 인증도 필요 없다. */
	AuthResponse verifySignupVerification(String requestId, String identityVerificationId);

	/** AUTH-09 본인인증 결과 검증. 본문이 없다 — 식별자는 경로에 있다. */
	AuthResponse verifyIdentityVerification(
			long userId, String requestId, String identityVerificationId);

	/** AUTH-10 계정 연결. 응답에 토큰이 든다 — 호출자는 {@code no-store} 로 내보낸다. */
	AuthResponse linkIdentity(long userId, UUID idempotencyKey, String requestId, String body);

	/** AUTH-11 연결된 로그인 수단 조회. */
	AuthResponse listIdentities(long userId, String requestId);

	/** AUTH-12 로그인 수단 해제. DELETE 지만 재인증 본문이 있다. */
	AuthResponse unlinkIdentity(long userId, String requestId, String authIdentityId, String body);

	/** BIZ-01 사업장 생성. */
	AuthResponse createBusiness(
			long userId, UUID idempotencyKey, String requestId, String body);

	/** BIZ-04 내 사업장 목록. */
	AuthResponse listBusinesses(long userId, String requestId, String query);

	/** BIZ-02 사업장 조회. */
	AuthResponse readBusiness(long userId, String requestId, String businessId);

	/** BIZ-03 사업장 정보 수정. */
	AuthResponse updateBusiness(
			long userId, String requestId, String businessId, String ifMatch, String body);

	/**
	 * @param etag Auth 가 준 {@code ETag}. 없으면 {@code null}. BIZ-02·03 이 쓴다 —
	 *     클라이언트가 그 값을 {@code If-Match} 로 되돌려 보낸다
	 * @param location Auth 가 준 {@code Location}. 없으면 {@code null}. BIZ-01 이 쓴다.
	 *     <b>Gateway 가 합성하지 않는다</b> — 자원 URI 를 아는 쪽은 Auth 다
	 */
	record AuthResponse(
			HttpStatusCode status,
			MediaType contentType,
			String body,
			String etag,
			String location) {

		public static AuthResponse of(
				HttpStatusCode status, MediaType contentType, String body) {
			return new AuthResponse(status, contentType, body, null, null);
		}

		public static AuthResponse of(
				HttpStatusCode status, MediaType contentType, String body, String etag) {
			return new AuthResponse(status, contentType, body, etag, null);
		}
	}
}
