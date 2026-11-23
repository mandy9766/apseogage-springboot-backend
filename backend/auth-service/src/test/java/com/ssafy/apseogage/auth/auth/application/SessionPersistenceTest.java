package com.ssafy.apseogage.auth.auth.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.auth.PostgresTestSupport;
import com.ssafy.apseogage.auth.auth.domain.SecretToken;
import com.ssafy.apseogage.auth.auth.infrastructure.RefreshTokenRepository;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

/**
 * 세션이 실제 {@code core.refresh_token} 에 저장되는지 본다 (FR-AUTH-003).
 *
 * <p>단위 테스트는 Mock Repository 라 Flyway V2 의 컬럼·제약을 확인하지 못한다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
@Transactional
class SessionPersistenceTest {

	private static final String EMAIL = "session-owner@example.com";
	private static final String PASSWORD = "Example!2026";
	private static final String NEW_PASSWORD = "Renewed!2026";

	@Autowired
	private LocalAuthService localAuthService;

	@Autowired
	private PasswordResetService passwordResetService;

	@Autowired
	private SessionService sessionService;

	@Autowired
	private RefreshTokenRepository refreshTokenRepository;

	@Test
	@DisplayName("로그인은 Refresh Token 행을 남기고 원문은 저장하지 않는다")
	void loginPersistsHashedRefreshToken() {
		localAuthService.signup(EMAIL, PASSWORD, "김사장", true);

		AuthenticatedSession session = localAuthService.login(EMAIL, PASSWORD);

		var row = refreshTokenRepository
				.findByTokenHash(SecretToken.hashOf(session.refreshToken())).orElseThrow();
		assertThat(row.tokenHash()).doesNotContain(session.refreshToken());
		assertThat(row.publicId().value()).startsWith("rt_");
		assertThat(row.usedAt()).isNull();
		assertThat(row.revokedAt()).isNull();
		assertThat(session.expiresInSeconds()).isEqualTo(1800);
	}

	@Test
	@DisplayName("재발급은 이전 행을 소비 처리하고 같은 Token을 두 번 쓸 수 없다")
	void rotateConsumesPreviousRow() {
		localAuthService.signup(EMAIL, PASSWORD, "김사장", true);
		AuthenticatedSession opened = localAuthService.login(EMAIL, PASSWORD);

		AuthenticatedSession rotated = sessionService.rotate(opened.refreshToken());

		assertThat(rotated.refreshToken()).isNotEqualTo(opened.refreshToken());
		assertThat(refreshTokenRepository
				.findByTokenHash(SecretToken.hashOf(opened.refreshToken())).orElseThrow()
				.usedAt()).isNotNull();

		assertThatThrownBy(() -> sessionService.rotate(opened.refreshToken()))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.REFRESH_TOKEN_INVALID);
	}

	@Test
	@DisplayName("로그아웃한 Token으로는 재발급할 수 없다")
	void closedSessionCannotRotate() {
		localAuthService.signup(EMAIL, PASSWORD, "김사장", true);
		AuthenticatedSession opened = localAuthService.login(EMAIL, PASSWORD);

		sessionService.close(opened.refreshToken());

		assertThatThrownBy(() -> sessionService.rotate(opened.refreshToken()))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.REFRESH_TOKEN_INVALID);
	}

	@Test
	@DisplayName("비밀번호 재설정은 살아 있던 모든 세션을 끊는다 (AUTH-14 §5)")
	void passwordResetClosesEverySession() {
		localAuthService.signup(EMAIL, PASSWORD, "김사장", true);
		AuthenticatedSession phone = localAuthService.login(EMAIL, PASSWORD);
		AuthenticatedSession laptop = localAuthService.login(EMAIL, PASSWORD);

		PasswordResetIssued issued = passwordResetService.requestReset(EMAIL).orElseThrow();
		passwordResetService.confirmReset(issued.rawToken(), NEW_PASSWORD);

		for (AuthenticatedSession session : new AuthenticatedSession[] {phone, laptop}) {
			assertThat(refreshTokenRepository
					.findByTokenHash(SecretToken.hashOf(session.refreshToken())).orElseThrow()
					.revokedAt()).isNotNull();
			assertThatThrownBy(() -> sessionService.rotate(session.refreshToken()))
					.isInstanceOf(BusinessException.class)
					.extracting(error -> ((BusinessException) error).errorCode())
					.isEqualTo(ErrorCode.REFRESH_TOKEN_INVALID);
		}
	}
}
