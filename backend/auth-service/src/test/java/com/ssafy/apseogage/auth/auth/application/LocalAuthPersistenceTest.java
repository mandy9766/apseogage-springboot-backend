package com.ssafy.apseogage.auth.auth.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.auth.PostgresTestSupport;
import com.ssafy.apseogage.auth.auth.domain.AuthProvider;
import com.ssafy.apseogage.auth.auth.infrastructure.AppUserRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.AuthIdentityRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.RefreshTokenRepository;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
@Transactional
class LocalAuthPersistenceTest {

	@Autowired
	private LocalAuthService localAuthService;

	@Autowired
	private AppUserRepository userRepository;

	@Autowired
	private AuthIdentityRepository identityRepository;

	@Autowired
	private PasswordResetService passwordResetService;

	@Autowired
	private RefreshTokenRepository refreshTokenRepository;

	@Test
	void signupPersistsHashedPasswordAndLoginReturnsSamePublicUser() {
		String rawPassword = "Example!2026";
		long usersBefore = userRepository.count();

		AuthenticatedSession signup = localAuthService.signup(
				" Owner@Example.COM ", rawPassword, "김사장", true);

		assertThat(signup.userId().value()).startsWith("usr_");
		assertThat(signup.email()).isEqualTo("owner@example.com");
		assertThat(userRepository.count()).isEqualTo(usersBefore + 1);

		var identity = identityRepository.findByProviderAndProviderUserId(
				AuthProvider.LOCAL, "owner@example.com").orElseThrow();
		assertThat(identity.passwordHash())
				.startsWith("$2")
				.doesNotContain(rawPassword);

		AuthenticatedSession login = localAuthService.login(
				"owner@example.com", rawPassword);
		assertThat(login.userId()).isEqualTo(signup.userId());
		assertThat(login.accessToken()).isNotBlank();
	}

	@Test
	void signupIdempotencyReusesUserAndRejectsDifferentPayload() {
		UUID key = UUID.randomUUID();
		String email = "idempotent-" + key + "@example.com";
		long usersBefore = userRepository.count();

		SignupResult first = localAuthService.signupIdempotent(
				key, email, "Example!2026", "김사장", true, null);
		SignupResult replay = localAuthService.signupIdempotent(
				key, email, "Example!2026", "김사장", true, null);

		assertThat(first.replayed()).isFalse();
		assertThat(replay.replayed()).isTrue();
		assertThat(replay.session().userId()).isEqualTo(first.session().userId());
		assertThat(userRepository.count()).isEqualTo(usersBefore + 1);
		assertThatThrownBy(() -> localAuthService.signupIdempotent(
				key, email, "Different!2026", "김사장", true, null))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED);
	}

	@Test
	void originalSignupPayloadMustNotIssueSessionAfterPasswordReset() {
		UUID key = UUID.randomUUID();
		String email = "reset-idempotency-" + key + "@example.com";
		String oldPassword = "Example!2026";
		SignupResult signup = localAuthService.signupIdempotent(
				key, email, oldPassword, "김사장", true, null);
		PasswordResetIssued reset = passwordResetService.requestReset(email).orElseThrow();
		passwordResetService.confirmReset(reset.rawToken(), "Renewed!2026");

		assertThatThrownBy(() -> localAuthService.signupIdempotent(
				key, email, oldPassword, "김사장", true, null))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED);
		assertThat(refreshTokenRepository
				.findByUserAndUsedAtIsNullAndRevokedAtIsNull(
						signupIdempotentUser(signup))).isEmpty();
	}

	private com.ssafy.apseogage.auth.auth.domain.AppUser signupIdempotentUser(SignupResult signup) {
		return userRepository.findByPublicIdForUpdate(signup.session().userId().value()).orElseThrow();
	}
}
