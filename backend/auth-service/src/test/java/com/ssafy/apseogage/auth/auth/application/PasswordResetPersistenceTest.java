package com.ssafy.apseogage.auth.auth.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.auth.PostgresTestSupport;
import com.ssafy.apseogage.auth.auth.domain.AuthProvider;
import com.ssafy.apseogage.auth.auth.domain.SecretToken;
import com.ssafy.apseogage.auth.auth.infrastructure.AuthIdentityRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.PasswordResetTokenRepository;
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
 * 비밀번호 재설정이 실제 {@code core.password_reset_token} 에 저장되는지 본다 (FR-AUTH-012).
 *
 * <p>단위 테스트는 Mock Repository 라 컬럼 매핑·제약을 확인하지 못한다.
 * 여기서는 Flyway V1 이 만든 실제 테이블에 쓴다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
@Transactional
class PasswordResetPersistenceTest {

	private static final String EMAIL = "reset-owner@example.com";
	private static final String OLD_PASSWORD = "Example!2026";
	private static final String NEW_PASSWORD = "Renewed!2026";

	@Autowired
	private LocalAuthService localAuthService;

	@Autowired
	private PasswordResetService passwordResetService;

	@Autowired
	private AuthIdentityRepository identityRepository;

	@Autowired
	private PasswordResetTokenRepository tokenRepository;

	@Test
	@DisplayName("재설정 후 새 비밀번호로 로그인하고 이전 비밀번호와 Token은 막힌다")
	void resetsPasswordAndBlocksOldSecrets() {
		localAuthService.signup(EMAIL, OLD_PASSWORD, "김사장", true);

		PasswordResetIssued issued = passwordResetService.requestReset(EMAIL).orElseThrow();

		var stored = tokenRepository.findByTokenHash(SecretToken.hashOf(issued.rawToken()))
				.orElseThrow();
		assertThat(stored.tokenHash()).doesNotContain(issued.rawToken());
		assertThat(stored.publicId().value()).startsWith("prt_");
		assertThat(stored.usedAt()).isNull();

		passwordResetService.confirmReset(issued.rawToken(), NEW_PASSWORD);

		var identity = identityRepository
				.findByProviderAndProviderUserId(AuthProvider.LOCAL, EMAIL).orElseThrow();
		assertThat(identity.passwordHash())
				.startsWith("$2")
				.doesNotContain(NEW_PASSWORD);

		assertThat(localAuthService.login(EMAIL, NEW_PASSWORD).accessToken()).isNotBlank();
		assertThatThrownBy(() -> localAuthService.login(EMAIL, OLD_PASSWORD))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.INVALID_CREDENTIALS);

		// 같은 Token 을 두 번 쓸 수 없다 (FR-AUTH-012 일회용).
		assertThatThrownBy(() -> passwordResetService.confirmReset(issued.rawToken(), NEW_PASSWORD))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.RESET_TOKEN_ALREADY_USED);
	}

	@Test
	@DisplayName("재발급하면 이전 Token 행이 폐기 상태로 남는다")
	void reissueRevokesPreviousRow() {
		localAuthService.signup(EMAIL, OLD_PASSWORD, "김사장", true);

		PasswordResetIssued first = passwordResetService.requestReset(EMAIL).orElseThrow();
		PasswordResetIssued second = passwordResetService.requestReset(EMAIL).orElseThrow();

		var firstRow = tokenRepository.findByTokenHash(SecretToken.hashOf(first.rawToken()))
				.orElseThrow();
		assertThat(firstRow.revokedAt()).isNotNull();
		assertThat(tokenRepository.findByTokenHash(SecretToken.hashOf(second.rawToken())).orElseThrow()
				.revokedAt()).isNull();

		assertThatThrownBy(() -> passwordResetService.confirmReset(first.rawToken(), NEW_PASSWORD))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.RESET_TOKEN_ALREADY_USED);
	}
}
