package com.ssafy.apseogage.auth.auth.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ssafy.apseogage.auth.auth.domain.AppUser;
import com.ssafy.apseogage.auth.auth.domain.AuthIdentity;
import com.ssafy.apseogage.auth.auth.domain.AuthProvider;
import com.ssafy.apseogage.auth.auth.domain.PasswordResetToken;
import com.ssafy.apseogage.auth.auth.domain.SecretToken;
import com.ssafy.apseogage.auth.auth.infrastructure.AuthIdentityRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.AppUserRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.PasswordResetTokenRepository;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

/** FR-AUTH-012 · AUTH-13 · AUTH-14 의 검증 항목. */
@ExtendWith(MockitoExtension.class)
class PasswordResetServiceTest {

	private static final Instant NOW = Instant.parse("2026-09-09T06:00:00Z");
	private static final String EMAIL = "owner@example.com";
	private static final String NEW_PASSWORD = "Renewed!2026";

	@Mock
	private AuthIdentityRepository identityRepository;
	@Mock
	private AppUserRepository userRepository;
	@Mock
	private PasswordResetTokenRepository tokenRepository;
	@Mock
	private PasswordEncoder passwordEncoder;
	@Mock
	private SessionService sessionService;
	@Mock
	private com.ssafy.apseogage.auth.audit.application.AuditRecorder auditRecorder;

	private PasswordResetService service;
	private AppUser user;
	private AuthIdentity identity;

	@BeforeEach
	void setUp() {
		service = new PasswordResetService(
				identityRepository,
				userRepository,
				tokenRepository,
				passwordEncoder,
				sessionService,
				auditRecorder,
				Clock.fixed(NOW, ZoneOffset.UTC));
		user = AppUser.register(EMAIL, "김사장", NOW);
		identity = AuthIdentity.local(user, EMAIL, "old-bcrypt-hash", NOW);
	}

	// ────────────────────────────────────────────────────────────
	// AUTH-13 재설정 요청

	@Test
	@DisplayName("요청은 Token 원문을 저장하지 않고 Hash만 남긴다")
	void storesOnlyTokenHash() {
		givenLocalIdentityExists();
		when(tokenRepository.findByUserAndUsedAtIsNullAndRevokedAtIsNull(user))
				.thenReturn(List.of());
		when(tokenRepository.save(any(PasswordResetToken.class)))
				.thenAnswer(invocation -> invocation.getArgument(0));

		PasswordResetIssued issued = service.requestReset(" Owner@Example.COM ").orElseThrow();

		ArgumentCaptor<PasswordResetToken> captor =
				ArgumentCaptor.forClass(PasswordResetToken.class);
		verify(tokenRepository).save(captor.capture());
		PasswordResetToken saved = captor.getValue();

		assertThat(saved.tokenHash())
				.isEqualTo(SecretToken.hashOf(issued.rawToken()))
				.isNotEqualTo(issued.rawToken())
				.doesNotContain(issued.rawToken());
		assertThat(issued.email()).isEqualTo(EMAIL);
		assertThat(issued.userId()).isEqualTo(user.publicId());
		assertThat(saved.publicId().value()).startsWith("prt_");
	}

	@Test
	@DisplayName("Token은 발급 후 30분에 만료된다")
	void expiresThirtyMinutesAfterIssue() {
		givenLocalIdentityExists();
		when(tokenRepository.findByUserAndUsedAtIsNullAndRevokedAtIsNull(user))
				.thenReturn(List.of());
		when(tokenRepository.save(any(PasswordResetToken.class)))
				.thenAnswer(invocation -> invocation.getArgument(0));

		PasswordResetIssued issued = service.requestReset(EMAIL).orElseThrow();

		assertThat(issued.expiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(30)));
	}

	@Test
	@DisplayName("재발급하면 살아 있던 이전 Token을 모두 폐기한다")
	void revokesPreviousTokensOnReissue() {
		givenLocalIdentityExists();
		PasswordResetToken previous = PasswordResetToken.issue(user, "previous-hash", NOW);
		when(tokenRepository.findByUserAndUsedAtIsNullAndRevokedAtIsNull(user))
				.thenReturn(List.of(previous));
		when(tokenRepository.save(any(PasswordResetToken.class)))
				.thenAnswer(invocation -> invocation.getArgument(0));

		service.requestReset(EMAIL);

		assertThat(previous.revokedAt()).isEqualTo(NOW);
		verify(tokenRepository).saveAll(List.of(previous));
	}

	@Test
	@DisplayName("없는 이메일은 Token을 만들지 않고 같은 빈 결과를 준다")
	void hidesWhetherAccountExists() {
		when(identityRepository.findUserPublicIdByProviderAndProviderUserId(
				AuthProvider.LOCAL, "missing@example.com"))
				.thenReturn(Optional.empty());

		Optional<PasswordResetIssued> issued = service.requestReset("missing@example.com");

		assertThat(issued).isEmpty();
		verify(tokenRepository, never()).save(any());
	}

	@Test
	@DisplayName("이메일 형식 오류는 계정 조회 전에 거절한다")
	void rejectsMalformedEmail() {
		assertThatThrownBy(() -> service.requestReset("not-an-email"))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.VALIDATION_ERROR);
		verify(tokenRepository, never()).save(any());
	}

	// ────────────────────────────────────────────────────────────
	// AUTH-14 재설정 확정

	@Test
	@DisplayName("확정은 비밀번호 Hash를 교체하고 Token을 사용 처리한다")
	void confirmReplacesPasswordHashAndConsumesToken() {
		SecretToken token = SecretToken.generate();
		PasswordResetToken stored = givenStoredToken(token, NOW);
		when(identityRepository.findByUserAndProvider(user, AuthProvider.LOCAL))
				.thenReturn(Optional.of(identity));
		when(passwordEncoder.encode(NEW_PASSWORD)).thenReturn("new-bcrypt-hash");
		when(tokenRepository.findByUserAndUsedAtIsNullAndRevokedAtIsNull(user))
				.thenReturn(List.of());

		var userId = service.confirmReset(token.raw(), NEW_PASSWORD);

		assertThat(userId).isEqualTo(user.publicId());
		assertThat(identity.passwordHash())
				.isEqualTo("new-bcrypt-hash")
				.doesNotContain(NEW_PASSWORD);
		assertThat(stored.usedAt()).isEqualTo(NOW);
		// AUTH-14 §5: 비밀번호가 바뀌면 기존 로그인 세션도 함께 끊긴다.
		verify(sessionService).closeAll(user);
	}

	@Test
	@DisplayName("확정 후 남아 있던 다른 Token도 폐기한다")
	void revokesRemainingTokensAfterConfirm() {
		SecretToken token = SecretToken.generate();
		givenStoredToken(token, NOW);
		PasswordResetToken other = PasswordResetToken.issue(user, "other-hash", NOW);
		when(identityRepository.findByUserAndProvider(user, AuthProvider.LOCAL))
				.thenReturn(Optional.of(identity));
		when(passwordEncoder.encode(NEW_PASSWORD)).thenReturn("new-bcrypt-hash");
		when(tokenRepository.findByUserAndUsedAtIsNullAndRevokedAtIsNull(user))
				.thenReturn(List.of(other));

		service.confirmReset(token.raw(), NEW_PASSWORD);

		assertThat(other.revokedAt()).isEqualTo(NOW);
	}

	@Test
	@DisplayName("이미 사용한 Token은 RESET_TOKEN_ALREADY_USED로 거절한다")
	void rejectsUsedToken() {
		SecretToken token = SecretToken.generate();
		PasswordResetToken stored = givenStoredToken(token, NOW);
		stored.markUsed(NOW);

		assertThatThrownBy(() -> service.confirmReset(token.raw(), NEW_PASSWORD))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.RESET_TOKEN_ALREADY_USED);
		verify(passwordEncoder, never()).encode(anyString());
	}

	@Test
	@DisplayName("재발급으로 폐기된 Token도 RESET_TOKEN_ALREADY_USED로 거절한다")
	void rejectsRevokedToken() {
		SecretToken token = SecretToken.generate();
		PasswordResetToken stored = givenStoredToken(token, NOW);
		stored.revoke(NOW);

		assertThatThrownBy(() -> service.confirmReset(token.raw(), NEW_PASSWORD))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.RESET_TOKEN_ALREADY_USED);
	}

	@Test
	@DisplayName("만료된 Token은 RESET_TOKEN_EXPIRED로 거절한다")
	void rejectsExpiredToken() {
		SecretToken token = SecretToken.generate();
		givenStoredToken(token, NOW.minus(Duration.ofMinutes(31)));

		assertThatThrownBy(() -> service.confirmReset(token.raw(), NEW_PASSWORD))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.RESET_TOKEN_EXPIRED);
		verify(passwordEncoder, never()).encode(anyString());
	}

	@Test
	@DisplayName("만료 시각과 현재 시각이 같으면 만료로 처리한다")
	void treatsExactExpiryInstantAsExpired() {
		SecretToken token = SecretToken.generate();
		givenStoredToken(token, NOW.minus(PasswordResetToken.TIME_TO_LIVE));

		assertThatThrownBy(() -> service.confirmReset(token.raw(), NEW_PASSWORD))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.RESET_TOKEN_EXPIRED);
	}

	@Test
	@DisplayName("없는 Token은 만료와 같은 코드로 거절해 유효한 Token을 찾을 수 없게 한다")
	void rejectsUnknownTokenAsExpired() {
		when(tokenRepository.findUserPublicIdByTokenHash(anyString())).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.confirmReset("forged-token", NEW_PASSWORD))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.RESET_TOKEN_EXPIRED);
	}

	@Test
	@DisplayName("LOCAL 로그인 수단이 없으면 만료와 같은 코드로 거절한다")
	void rejectsWhenLocalIdentityIsGone() {
		SecretToken token = SecretToken.generate();
		givenStoredToken(token, NOW);
		when(identityRepository.findByUserAndProvider(user, AuthProvider.LOCAL))
				.thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.confirmReset(token.raw(), NEW_PASSWORD))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.RESET_TOKEN_EXPIRED);
	}

	@Test
	@DisplayName("정책에 맞지 않는 새 비밀번호는 Token을 소비하지 않고 원문도 노출하지 않는다")
	void rejectsWeakPasswordWithoutConsumingToken() {
		SecretToken token = SecretToken.generate();
		PasswordResetToken stored = givenStoredToken(token, NOW);
		when(identityRepository.findByUserAndProvider(user, AuthProvider.LOCAL))
				.thenReturn(Optional.of(identity));
		String weakPassword = "short";

		assertThatThrownBy(() -> service.confirmReset(token.raw(), weakPassword))
				.isInstanceOf(BusinessException.class)
				.hasMessageNotContaining(weakPassword)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.VALIDATION_ERROR);

		assertThat(stored.usedAt()).isNull();
		assertThat(identity.passwordHash()).isEqualTo("old-bcrypt-hash");
		verify(passwordEncoder, never()).encode(anyString());
	}

	private void givenLocalIdentityExists() {
		when(identityRepository.findUserPublicIdByProviderAndProviderUserId(
				AuthProvider.LOCAL, EMAIL)).thenReturn(Optional.of(user.publicId().value()));
		when(userRepository.findByPublicIdForUpdate(user.publicId().value()))
				.thenReturn(Optional.of(user));
		when(identityRepository.findByUserAndProvider(user, AuthProvider.LOCAL))
				.thenReturn(Optional.of(identity));
	}

	@Test
	@DisplayName("사용자 잠금을 기다리는 동안 만료된 재설정 Token은 거절한다")
	void resetExpiringWhileWaitingForUserLockMustBeRejected() {
		SecretToken secret = SecretToken.generate();
		PasswordResetToken stored = PasswordResetToken.issue(user, secret.hash(), NOW);
		Instant expiresAt = stored.expiresAt();
		MutableClock mutableClock = new MutableClock(expiresAt.minusSeconds(1));
		PasswordResetService lockAwareService = new PasswordResetService(
				identityRepository, userRepository, tokenRepository, passwordEncoder,
				sessionService, auditRecorder, mutableClock);
		when(tokenRepository.findUserPublicIdByTokenHash(secret.hash()))
				.thenReturn(Optional.of(user.publicId().value()));
		when(userRepository.findByPublicIdForUpdate(user.publicId().value()))
				.thenAnswer(ignored -> {
					mutableClock.set(expiresAt);
					return Optional.of(user);
				});
		when(tokenRepository.findByTokenHash(secret.hash())).thenReturn(Optional.of(stored));

		assertThatThrownBy(() -> lockAwareService.confirmReset(secret.raw(), NEW_PASSWORD))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.RESET_TOKEN_EXPIRED);
		verify(passwordEncoder, never()).encode(anyString());
	}

	private PasswordResetToken givenStoredToken(SecretToken token, Instant issuedAt) {
		PasswordResetToken stored = PasswordResetToken.issue(user, token.hash(), issuedAt);
		when(tokenRepository.findUserPublicIdByTokenHash(token.hash()))
				.thenReturn(Optional.of(user.publicId().value()));
		when(userRepository.findByPublicIdForUpdate(user.publicId().value()))
				.thenReturn(Optional.of(user));
		when(tokenRepository.findByTokenHash(token.hash())).thenReturn(Optional.of(stored));
		return stored;
	}
}
