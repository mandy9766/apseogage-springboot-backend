package com.ssafy.apseogage.auth.auth.presentation;

import com.ssafy.apseogage.auth.auth.application.Reauth;
import jakarta.validation.constraints.NotBlank;

/**
 * Auth Internal REST 의 요청 본문들.
 *
 * <p>한 파일에 모은 이유: 전부 필드 한두 개짜리 껍데기이고 같은 계약(AUTH-02·03·05·07·13·14)에
 * 속한다. 파일 여섯 개로 흩으면 계약이 바뀔 때 어디를 함께 고쳐야 하는지가 안 보인다.
 *
 * <p><b>형식 검증만 여기서 한다.</b> 비밀번호 정책·이메일 정규화 같은 규칙은 Domain 이
 * 갖는다 — {@code @NotBlank} 로 막으면 오류 상세가 계약과 달라지고 규칙이 두 곳에 생긴다.
 */
public final class AuthRequests {

	private AuthRequests() {
	}

	/** AUTH-02 회원가입. */
	/**
	 * @param identityVerificationId 가입 전 본인인증(AUTH-15·16)에서 {@code VERIFIED} 된 식별자.
	 *     <b>선택</b>이다 — 필수로 만들면 소셜 가입·기존 클라이언트가 한꺼번에 깨진다.
	 *     화면이 필수로 강제하고, 값이 오면 서버가 CI 행을 만든다
	 */
	public record Signup(
			String email,
			String password,
			String nickname,
			boolean termsAgreed,
			String identityVerificationId) {
	}

	/** AUTH-03 로그인. */
	public record Login(String email, String password) {
	}

	/**
	 * AUTH-04 소셜 로그인.
	 *
	 * <p>{@code provider} 를 {@code String} 으로 받는다. Enum 으로 받으면 미지원 값이
	 * 역직렬화 단계에서 걸려 어느 필드가 틀렸는지 계약대로 알려주지 못한다.
	 * {@code LOCAL} 거절도 같은 자리에서 해야 한다.
	 *
	 * <p>{@code deviceId} 는 계약에 있으나 아직 쓰지 않는다. 기기별 세션 구분은 Refresh
	 * Token 에 기기를 기록해야 하는데 그 컬럼이 없다 — 보안 하드닝(BE-040) 범위다.
	 * 계약에 있는 필드를 지우면 클라이언트가 보낸 값이 400 이 되므로 받아만 둔다.
	 */
	public record SocialLogin(
			String provider,
			String authorizationCode,
			String redirectUri,
			String deviceId) {
	}

	/** AUTH-05 토큰 재발급 · AUTH-07 로그아웃. */
	public record RefreshTokenBody(@NotBlank String refreshToken) {
	}

	/**
	 * AUTH-08 본인인증 시작.
	 *
	 * <p>{@code purpose} 를 Enum 으로 받지 않는 이유는 {@code SocialLogin.provider} 와 같다 —
	 * 미지원 값이 역직렬화에서 걸리면 계약이 정한 {@code VALIDATION_ERROR} 상세를 줄 수 없다.
	 *
	 * <p>{@code redirectUrl} 은 계약의 선택 필드다. 인증 완료 후 돌아올 곳은 SDK 를 띄운
	 * 클라이언트가 정하고 서버는 관여하지 않으므로 받아만 둔다 — 계약에 있는 필드를
	 * 지우면 클라이언트가 보낸 값이 400 이 된다.
	 */
	public record StartIdentityVerification(String purpose, String redirectUrl) {
	}

	/**
	 * AUTH-10 계정 연결.
	 *
	 * <p>{@code consent} 를 {@code Boolean} 으로 받는다. 빠지면 {@code null} 이고 그것은
	 * 동의가 아니다 — {@code boolean} 이면 누락이 {@code false} 로 조용히 바뀐다.
	 */
	public record LinkIdentity(
			String identityVerificationId,
			String targetUserId,
			Boolean consent) {
	}

	/** AUTH-12 로그인 수단 해제. 재인증 없이는 진행하지 않는다 (FR-AUTH-011). */
	public record UnlinkIdentity(Reauth reauth) {
	}

	/** AUTH-13 재설정 메일 요청. */
	public record PasswordResetRequest(String email) {
	}

	/** AUTH-14 재설정 확정. */
	public record PasswordResetConfirm(@NotBlank String token, String newPassword) {
	}
}
