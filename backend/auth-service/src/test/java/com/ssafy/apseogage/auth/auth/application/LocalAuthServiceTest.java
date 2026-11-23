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
import com.ssafy.apseogage.auth.auth.domain.RefreshToken;
import com.ssafy.apseogage.auth.auth.infrastructure.AppUserRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.AuthIdentityRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.LoginAttemptLimiter;
import com.ssafy.apseogage.auth.auth.infrastructure.UserIdentityRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.JwtProvider;
import com.ssafy.apseogage.auth.auth.infrastructure.RefreshTokenRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.SessionConfiguration;
import com.ssafy.apseogage.auth.auth.infrastructure.SignupIdempotencyRepository;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import jakarta.persistence.EntityManager;
import java.security.KeyPairGenerator;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class LocalAuthServiceTest {

	private static final Instant NOW = Instant.parse("2026-09-09T06:00:00Z");
	private static final String RAW_PASSWORD = "Example!2026";

	@Mock
	private AppUserRepository userRepository;
	@Mock
	private AuthIdentityRepository identityRepository;
	@Mock
	private UserIdentityRepository userIdentityRepository;
	@Mock
	private PasswordEncoder passwordEncoder;
	@Mock
	private RefreshTokenRepository refreshTokenRepository;
	@Mock
	private SignupIdempotencyRepository signupIdempotencyRepository;
	@Mock
	private EntityManager entityManager;
	@Mock
	private IdentityVerificationService identityVerificationService;
	@Mock
	private UserIdentityService userIdentityService;
	@Mock
	private LoginAttemptLimiter loginAttemptLimiter;
	@Mock
	private com.ssafy.apseogage.auth.audit.application.AuditRecorder auditRecorder;

	private LocalAuthService service;

	@BeforeEach
	void setUp() throws Exception {
		when(passwordEncoder.encode(anyString())).thenReturn("dummy-hash");
		KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
		generator.initialize(2048);
		var keyPair = generator.generateKeyPair();
		Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
		JwtProvider jwtProvider = new JwtProvider(
				keyPair.getPrivate(), keyPair.getPublic(), Duration.ofMinutes(30), clock);
		SessionService sessionService = new SessionService(
				refreshTokenRepository, userRepository, identityRepository, userIdentityRepository, jwtProvider,
				org.mockito.Mockito.mock(
						com.ssafy.apseogage.auth.business.application.PermissionCacheWriter.class),
				auditRecorder,
				new SessionConfiguration.RefreshTokenTtl(RefreshToken.DEFAULT_TIME_TO_LIVE), clock);
		service = new LocalAuthService(
				userRepository, identityRepository, passwordEncoder, sessionService,
				signupIdempotencyRepository, entityManager,
				identityVerificationService, userIdentityService, loginAttemptLimiter,
				auditRecorder, clock);
	}

	@Test
	@DisplayName("회원가입은 이메일을 정규화하고 비밀번호 Hash만 저장한다")
	void signupStoresOnlyPasswordHash() {
		when(identityRepository.existsByProviderAndProviderUserId(
				AuthProvider.LOCAL, "owner@example.com")).thenReturn(false);
		when(userRepository.save(any(AppUser.class))).thenAnswer(invocation -> {
			AppUser saved = invocation.getArgument(0);
			when(userRepository.findByPublicIdForUpdate(saved.publicId().value())).thenReturn(Optional.of(saved));
			return saved;
		});
		when(passwordEncoder.encode(RAW_PASSWORD)).thenReturn("bcrypt-hash");

		AuthenticatedSession result = service.signup(
				" Owner@Example.COM ", RAW_PASSWORD, " 김사장 ", true);

		ArgumentCaptor<AuthIdentity> identityCaptor = ArgumentCaptor.forClass(AuthIdentity.class);
		verify(identityRepository).saveAndFlush(identityCaptor.capture());
		assertThat(identityCaptor.getValue().providerUserId()).isEqualTo("owner@example.com");
		assertThat(identityCaptor.getValue().passwordHash()).isEqualTo("bcrypt-hash");
		assertThat(identityCaptor.getValue().passwordHash()).doesNotContain(RAW_PASSWORD);
		assertThat(result.email()).isEqualTo("owner@example.com");
		assertThat(result.nickname()).isEqualTo("김사장");
		assertThat(result.accessToken()).isNotBlank();
	}

	@Test
	@DisplayName("중복 이메일이면 사용자와 Identity를 만들지 않는다")
	void rejectsDuplicateEmail() {
		when(identityRepository.existsByProviderAndProviderUserId(
				AuthProvider.LOCAL, "owner@example.com")).thenReturn(true);

		assertThatThrownBy(() -> service.signup(
				"owner@example.com", RAW_PASSWORD, "김사장", true))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.EMAIL_ALREADY_EXISTS);
		verify(userRepository, never()).save(any());
		verify(identityRepository, never()).saveAndFlush(any());
	}

	@Test
	@DisplayName("없는 이메일도 Hash 비교를 수행하고 INVALID_CREDENTIALS만 반환한다")
	void hidesWhetherEmailExists() {
		when(identityRepository.findUserPublicIdByProviderAndProviderUserId(
				AuthProvider.LOCAL, "missing@example.com")).thenReturn(Optional.empty());
		when(passwordEncoder.matches(anyString(), anyString())).thenReturn(false);

		assertThatThrownBy(() -> service.login("missing@example.com", "wrong-password"))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.INVALID_CREDENTIALS);
		verify(passwordEncoder).matches("wrong-password", "dummy-hash");
	}

	// ─────────────────────────────────────────────────────────
	// 로그인 실패 제한 (AUTH-03 · 무차별 대입)

	@Test
	@DisplayName("잠긴 계정은 비밀번호를 보기 전에 429 로 거절한다 — 해시 비교도 하지 않는다")
	void blockedAccountIsRejectedBeforePasswordCheck() {
		when(loginAttemptLimiter.isBlocked("owner@example.com")).thenReturn(true);

		assertThatThrownBy(() -> service.login("owner@example.com", RAW_PASSWORD))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.RATE_LIMITED);
		verify(passwordEncoder, never()).matches(anyString(), anyString());
		verify(identityRepository, never()).findUserPublicIdByProviderAndProviderUserId(any(), anyString());
	}

	@Test
	@DisplayName("로그인 실패는 계정 단위로 센다 — 없는 이메일도 같은 규칙이라 가입 여부를 드러내지 않는다")
	void failedLoginIsCountedEvenForUnknownEmail() {
		when(identityRepository.findUserPublicIdByProviderAndProviderUserId(
				AuthProvider.LOCAL, "missing@example.com")).thenReturn(Optional.empty());
		when(passwordEncoder.matches(anyString(), anyString())).thenReturn(false);

		assertThatThrownBy(() -> service.login("missing@example.com", "wrong-password"))
				.isInstanceOf(BusinessException.class);
		verify(loginAttemptLimiter).recordFailure("missing@example.com");
		verify(loginAttemptLimiter, never()).reset(anyString());
	}

	@Test
	@DisplayName("로그인에 성공하면 실패 카운터를 지운다")
	void successfulLoginResetsCounter() {
		AppUser user = AppUser.register("owner@example.com", "김사장", NOW);
		AuthIdentity identity = AuthIdentity.local(user, "owner@example.com", "bcrypt-hash", NOW);
		when(identityRepository.findUserPublicIdByProviderAndProviderUserId(
				AuthProvider.LOCAL, "owner@example.com")).thenReturn(Optional.of(user.publicId().value()));
		when(userRepository.findByPublicIdForUpdate(user.publicId().value())).thenReturn(Optional.of(user));
		when(identityRepository.findByUserAndProvider(user, AuthProvider.LOCAL)).thenReturn(Optional.of(identity));
		when(passwordEncoder.matches(RAW_PASSWORD, "bcrypt-hash")).thenReturn(true);

		service.login("owner@example.com", RAW_PASSWORD);

		verify(loginAttemptLimiter).reset("owner@example.com");
		verify(loginAttemptLimiter, never()).recordFailure(anyString());
	}

	@Test
	@DisplayName("로그인 성공을 감사 기록에 남긴다 — 대상은 공개 사용자 ID 다")
	void recordsSuccessfulLogin() {
		AppUser user = AppUser.register("owner@example.com", "김사장", NOW);
		AuthIdentity identity = AuthIdentity.local(user, "owner@example.com", "bcrypt-hash", NOW);
		givenLoginIdentity(user, identity);
		when(passwordEncoder.matches(RAW_PASSWORD, "bcrypt-hash")).thenReturn(true);

		service.login("owner@example.com", RAW_PASSWORD);

		verify(auditRecorder).record(
				com.ssafy.apseogage.auth.audit.domain.AuditAction.LOGIN_SUCCEEDED,
				user.publicId().value(), user.internalId());
	}

	/**
	 * 실패야말로 남아야 한다 — 무차별 대입은 실패 기록으로만 보인다.
	 *
	 * <p>대상은 <b>마스킹한 이메일</b>이다. 원문을 넣으면 감사 로그 자체가 유출 대상이
	 * 되고 (NFR-008), 시도마다 값이 달라지면 같은 계정에 대한 반복을 묶을 수 없다.
	 */
	@Test
	@DisplayName("없는 이메일로 로그인 실패해도 마스킹한 대상으로 감사 기록을 남긴다")
	void recordsFailedLoginForUnknownEmail() {
		when(identityRepository.findUserPublicIdByProviderAndProviderUserId(
				AuthProvider.LOCAL, "ghost@example.com")).thenReturn(Optional.empty());
		when(passwordEncoder.matches(anyString(), anyString())).thenReturn(false);

		assertThatThrownBy(() -> service.login("ghost@example.com", RAW_PASSWORD))
				.isInstanceOf(BusinessException.class);

		verify(auditRecorder).record(
				com.ssafy.apseogage.auth.audit.domain.AuditAction.LOGIN_FAILED,
				"gho***@example.com", null);
	}

	@Test
	@DisplayName("형식조차 아닌 값으로 시도해도 감사 기록은 남는다")
	void recordsFailedLoginForMalformedEmail() {
		when(passwordEncoder.matches(anyString(), anyString())).thenReturn(false);

		assertThatThrownBy(() -> service.login("not-an-email", RAW_PASSWORD))
				.isInstanceOf(BusinessException.class);

		verify(auditRecorder).record(
				com.ssafy.apseogage.auth.audit.domain.AuditAction.LOGIN_FAILED, "unknown", null);
	}

	@Test
	@DisplayName("등록된 LOCAL 계정은 같은 공개 사용자 ID로 로그인한다")
	void logsInExistingLocalIdentity() {
		AppUser user = AppUser.register("owner@example.com", "김사장", NOW);
		AuthIdentity identity = AuthIdentity.local(
				user, "owner@example.com", "bcrypt-hash", NOW);
		givenLoginIdentity(user, identity);
		when(passwordEncoder.matches(RAW_PASSWORD, "bcrypt-hash")).thenReturn(true);

		AuthenticatedSession result = service.login(" Owner@Example.COM ", RAW_PASSWORD);

		assertThat(result.userId()).isEqualTo(user.publicId());
		assertThat(result.email()).isEqualTo("owner@example.com");
		assertThat(result.accessToken()).isNotBlank();
	}

	@Test
	@DisplayName("존재하는 이메일의 잘못된 비밀번호도 INVALID_CREDENTIALS만 반환한다")
	void hidesWhetherPasswordIsWrong() {
		AppUser user = AppUser.register("owner@example.com", "김사장", NOW);
		AuthIdentity identity = AuthIdentity.local(
				user, "owner@example.com", "bcrypt-hash", NOW);
		givenLoginIdentity(user, identity);
		when(passwordEncoder.matches("wrong-password", "bcrypt-hash")).thenReturn(false);

		assertThatThrownBy(() -> service.login("owner@example.com", "wrong-password"))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.INVALID_CREDENTIALS);
	}

	@Test
	@DisplayName("동시 가입의 DB Unique 충돌도 EMAIL_ALREADY_EXISTS로 변환한다")
	void handlesConcurrentDuplicateSignup() {
		when(identityRepository.existsByProviderAndProviderUserId(
				AuthProvider.LOCAL, "owner@example.com")).thenReturn(false);
		when(userRepository.save(any(AppUser.class))).thenAnswer(invocation -> invocation.getArgument(0));
		when(passwordEncoder.encode(RAW_PASSWORD)).thenReturn("bcrypt-hash");
		when(identityRepository.saveAndFlush(any(AuthIdentity.class)))
				.thenThrow(new DataIntegrityViolationException("test unique violation"));

		assertThatThrownBy(() -> service.signup(
				"owner@example.com", RAW_PASSWORD, "김사장", true))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.EMAIL_ALREADY_EXISTS);
	}

	@Test
	@DisplayName("이메일 사용 가능 여부는 정규화하고 잘못된 형식은 DB를 조회하지 않는다")
	void checksNormalizedEmailAvailability() {
		when(identityRepository.existsByProviderAndProviderUserId(
				AuthProvider.LOCAL, "owner@example.com")).thenReturn(false);

		EmailAvailability available = service.checkEmailAvailability(" Owner@Example.COM ");
		EmailAvailability invalid = service.checkEmailAvailability("not-an-email");

		assertThat(available.email()).isEqualTo("owner@example.com");
		assertThat(available.available()).isTrue();
		assertThat(invalid.available()).isFalse();
		assertThat(invalid.reason()).isEqualTo(EmailAvailability.UnavailableReason.INVALID_FORMAT);
		verify(identityRepository).existsByProviderAndProviderUserId(
				AuthProvider.LOCAL, "owner@example.com");
	}

	@Test
	@DisplayName("잘못된 약관 동의는 계정을 만들기 전에 거절한다")
	void requiresTermsAgreement() {
		assertThatThrownBy(() -> service.signup(
				"owner@example.com", RAW_PASSWORD, "김사장", false))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.VALIDATION_ERROR);
		verify(userRepository, never()).save(any());
	}

	private void givenLoginIdentity(AppUser user, AuthIdentity identity) {
		when(identityRepository.findUserPublicIdByProviderAndProviderUserId(
				AuthProvider.LOCAL, "owner@example.com"))
				.thenReturn(Optional.of(user.publicId().value()));
		when(userRepository.findByPublicIdForUpdate(user.publicId().value()))
				.thenReturn(Optional.of(user));
		when(identityRepository.findByUserAndProvider(user, AuthProvider.LOCAL))
				.thenReturn(Optional.of(identity));
	}
}
