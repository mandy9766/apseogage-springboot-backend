package com.ssafy.apseogage.auth.auth.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ssafy.apseogage.auth.auth.domain.AppUser;
import com.ssafy.apseogage.auth.auth.domain.RefreshToken;
import com.ssafy.apseogage.auth.auth.domain.SecretToken;
import com.ssafy.apseogage.auth.auth.domain.UserIdentity;
import com.ssafy.apseogage.auth.auth.infrastructure.AppUserRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.AuthIdentityRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.UserIdentityRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.JwtProvider;
import com.ssafy.apseogage.auth.auth.infrastructure.RefreshTokenRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.SessionConfiguration;
import com.ssafy.apseogage.auth.business.application.PermissionCacheWriter;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import java.security.KeyPairGenerator;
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

/** FR-AUTH-003 · AUTH-03 · AUTH-05 · AUTH-07 의 세션 수명 규칙. */
@ExtendWith(MockitoExtension.class)
class SessionServiceTest {

	private static final Instant NOW = Instant.parse("2026-09-09T06:00:00Z");
	/** 운영 기본값과 같다 (JWT_REFRESH_TTL_SECONDS=1209600). */
	private static final Duration TTL = RefreshToken.DEFAULT_TIME_TO_LIVE;

	@Mock
	private RefreshTokenRepository refreshTokenRepository;
	@Mock
	private AppUserRepository userRepository;
	@Mock
	private AuthIdentityRepository identityRepository;
	@Mock
	private UserIdentityRepository userIdentityRepository;
	@Mock
	private PermissionCacheWriter permissionCache;
	@Mock
	private com.ssafy.apseogage.auth.audit.application.AuditRecorder auditRecorder;

	private SessionService service;
	private JwtProvider jwtProvider;
	private AppUser user;

	@BeforeEach
	void setUp() throws Exception {
		KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
		generator.initialize(2048);
		var keyPair = generator.generateKeyPair();
		Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
		jwtProvider = new JwtProvider(
				keyPair.getPrivate(), keyPair.getPublic(), Duration.ofMinutes(30), clock);
		service = new SessionService(
				refreshTokenRepository, userRepository, identityRepository, userIdentityRepository, jwtProvider,
				permissionCache, auditRecorder, new SessionConfiguration.RefreshTokenTtl(TTL), clock);
		user = AppUser.register("owner@example.com", "김사장", NOW);
		org.mockito.Mockito.lenient().when(userRepository.findByPublicIdForUpdate(user.publicId().value()))
				.thenReturn(Optional.of(user));
	}

	@Test
	void sameSecondReplayAndRepeatedInvalidationAdvanceIssuedVersion() {
		SecretToken secret = SecretToken.generate();
		givenStoredToken(secret, NOW);
		AuthenticatedSession opened = service.open(user);
		AuthenticatedSession rotated = service.rotate(secret.raw());
		assertThat(payloadOf(opened.accessToken())).contains("\"sv\":0");
		assertThat(payloadOf(rotated.accessToken())).contains("\"sv\":0");
		assertThatThrownBy(() -> service.rotate(secret.raw())).isInstanceOf(RefreshTokenReusedException.class);
		assertThat(payloadOf(service.open(user).accessToken())).contains("\"sv\":1");
		service.closeAll(user);
		assertThat(payloadOf(service.open(user).accessToken())).contains("\"sv\":2");
	}

	@Test
	@DisplayName("세션을 열면 Refresh Token 원문은 저장하지 않고 Hash만 남긴다")
	void openStoresOnlyHash() {
		AuthenticatedSession session = service.open(user);

		ArgumentCaptor<RefreshToken> captor = ArgumentCaptor.forClass(RefreshToken.class);
		verify(refreshTokenRepository).save(captor.capture());
		RefreshToken saved = captor.getValue();

		assertThat(saved.tokenHash())
				.isEqualTo(SecretToken.hashOf(session.refreshToken()))
				.isNotEqualTo(session.refreshToken())
				.doesNotContain(session.refreshToken());
		assertThat(saved.publicId().value()).startsWith("rt_");
		assertThat(session.accessToken()).isNotBlank();
		assertThat(jwtProvider.parseUserId(session.accessToken())).isEqualTo(user.publicId());
	}

	@Test
	@DisplayName("Refresh Token은 14일에 만료되고 Access Token은 30분이다")
	void tokenLifetimesFollowContract() {
		AuthenticatedSession session = service.open(user);

		ArgumentCaptor<RefreshToken> captor = ArgumentCaptor.forClass(RefreshToken.class);
		verify(refreshTokenRepository).save(captor.capture());

		assertThat(captor.getValue().expiresAt()).isEqualTo(NOW.plus(Duration.ofDays(14)));
		assertThat(session.expiresInSeconds()).isEqualTo(1800);
	}

	@Test
	@DisplayName("세션을 열 때마다 다른 Refresh Token이 나온다")
	void everySessionGetsItsOwnToken() {
		String first = service.open(user).refreshToken();
		String second = service.open(user).refreshToken();

		assertThat(first).isNotEqualTo(second);
	}

	@Test
	@DisplayName("재발급은 이전 Token을 소비하고 새 Token을 내준다 (Rotation)")
	void rotateConsumesOldAndIssuesNew() {
		SecretToken secret = SecretToken.generate();
		RefreshToken stored = givenStoredToken(secret, NOW);

		AuthenticatedSession rotated = service.rotate(secret.raw());

		assertThat(stored.usedAt()).isEqualTo(NOW);
		assertThat(rotated.refreshToken()).isNotEqualTo(secret.raw());
		assertThat(rotated.accessToken()).isNotBlank();
		assertThat(user.sessionsInvalidatedAt()).isNull();
		verify(permissionCache, never()).evict(anyString());

		ArgumentCaptor<RefreshToken> captor = ArgumentCaptor.forClass(RefreshToken.class);
		verify(refreshTokenRepository, org.mockito.Mockito.times(2)).save(captor.capture());
		assertThat(captor.getAllValues().get(1).tokenHash())
				.isEqualTo(SecretToken.hashOf(rotated.refreshToken()));
	}

	@Test
	@DisplayName("이미 재발급에 쓴 Token 이 다시 오면 탈취로 보고 그 사용자의 살아 있는 세션을 전부 끊는다")
	void reusedRotatedTokenRevokesAllLiveSessions() {
		SecretToken secret = SecretToken.generate();
		RefreshToken stored = givenStoredToken(secret, NOW);
		stored.markUsed(NOW);
		RefreshToken otherLive = RefreshToken.issue(user, SecretToken.generate().hash(), NOW, TTL);
		when(refreshTokenRepository.findByUserAndUsedAtIsNullAndRevokedAtIsNull(user))
				.thenReturn(java.util.List.of(otherLive));

		assertThatThrownBy(() -> service.rotate(secret.raw()))
				// noRollbackFor 대상이라 별도 타입이다. 응답 코드는 기존과 같아 탈취 감지 여부를 드러내지 않는다.
				.isInstanceOf(RefreshTokenReusedException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.REFRESH_TOKEN_INVALID);
		assertThat(otherLive.revokedAt()).as("다른 세션도 끊는다").isEqualTo(NOW);
		assertThat(user.sessionsInvalidatedAt()).as("기존 Access Token도 무효화한다").isNotNull();
		verify(userRepository).save(user);
		verify(permissionCache).evict(user.publicId().value());
		verify(refreshTokenRepository).saveAll(java.util.List.of(otherLive));
		verify(refreshTokenRepository, never()).save(any());
	}

	@Test
	@DisplayName("살아 있는 Refresh Token이 없어도 재사용 감지는 기존 Access Token과 권한 캐시를 무효화한다")
	void reuseInvalidatesAccessEvenWhenNoRefreshTokenRemains() {
		SecretToken secret = SecretToken.generate();
		RefreshToken stored = givenStoredToken(secret, NOW);
		stored.markUsed(NOW);
		when(refreshTokenRepository.findByUserAndUsedAtIsNullAndRevokedAtIsNull(user))
				.thenReturn(List.of());

		assertThatThrownBy(() -> service.rotate(secret.raw())).isInstanceOf(RefreshTokenReusedException.class);
		assertThat(user.sessionsInvalidatedAt()).isNotNull();
		verify(userRepository).save(user);
		verify(permissionCache).evict(user.publicId().value());
	}

	@Test
	@DisplayName("세션을 열 때 본인인증 여부를 iv claim 으로 넣는다 — AUTH-11 과 같은 조회 기준")
	void openCarriesIdentityVerifiedClaim() {
		// 저장된 사용자여야 CI 행을 조회한다 — JPA 가 채우는 PK 를 테스트에서 직접 넣는다.
		org.springframework.test.util.ReflectionTestUtils.setField(user, "userId", 7L);
		when(userIdentityRepository.findFirstByUserUserIdAndIdentityTypeOrderByIdentityIdAsc(
				7L, UserIdentity.TYPE_CI))
				.thenReturn(Optional.of(org.mockito.Mockito.mock(UserIdentity.class)));

		assertThat(payloadOf(service.open(user).accessToken())).contains("\"iv\":true");
	}

	@Test
	@DisplayName("CI 행이 없으면 iv=false 다 — Gateway 가 사업 데이터 API 를 막는다")
	void openMarksUnverifiedWhenNoCi() {
		org.springframework.test.util.ReflectionTestUtils.setField(user, "userId", 7L);
		when(userIdentityRepository.findFirstByUserUserIdAndIdentityTypeOrderByIdentityIdAsc(
				7L, UserIdentity.TYPE_CI))
				.thenReturn(Optional.empty());

		assertThat(payloadOf(service.open(user).accessToken())).contains("\"iv\":false");
	}

	/** JWT 본문(2번째 조각)을 그대로 읽는다. 서명 검증은 JwtProviderTest 몫이다. */
	private static String payloadOf(String jwt) {
		String payload = jwt.split("\\.")[1];
		return new String(java.util.Base64.getUrlDecoder().decode(payload), java.nio.charset.StandardCharsets.UTF_8);
	}

	@Test
	@DisplayName("로그아웃으로 폐기된 Token은 REFRESH_TOKEN_INVALID로 거절한다")
	void rejectsRevokedToken() {
		SecretToken secret = SecretToken.generate();
		RefreshToken stored = givenStoredToken(secret, NOW);
		stored.revoke(NOW);

		assertThatThrownBy(() -> service.rotate(secret.raw()))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.REFRESH_TOKEN_INVALID);
		assertThat(user.sessionsInvalidatedAt()).isNull();
		verify(permissionCache, never()).evict(anyString());
	}

	@Test
	@DisplayName("만료된 Token은 REFRESH_TOKEN_EXPIRED로 거절한다")
	void rejectsExpiredToken() {
		SecretToken secret = SecretToken.generate();
		givenStoredToken(secret, NOW.minus(Duration.ofDays(15)));

		assertThatThrownBy(() -> service.rotate(secret.raw()))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.REFRESH_TOKEN_EXPIRED);
		assertThat(user.sessionsInvalidatedAt()).isNull();
		verify(permissionCache, never()).evict(anyString());
	}

	@Test
	@DisplayName("만료 시각과 현재 시각이 같으면 만료로 처리한다")
	void treatsExactExpiryInstantAsExpired() {
		SecretToken secret = SecretToken.generate();
		givenStoredToken(secret, NOW.minus(TTL));

		assertThatThrownBy(() -> service.rotate(secret.raw()))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.REFRESH_TOKEN_EXPIRED);
	}

	@Test
	@DisplayName("사용자 잠금을 기다리는 동안 만료된 Refresh Token은 거절한다")
	void refreshExpiringWhileWaitingForUserLockMustBeRejected() {
		SecretToken secret = SecretToken.generate();
		RefreshToken stored = RefreshToken.issue(user, secret.hash(), NOW, TTL);
		Instant expiresAt = stored.expiresAt();
		MutableClock mutableClock = new MutableClock(expiresAt.minusSeconds(1));
		SessionService lockAwareService = new SessionService(
				refreshTokenRepository, userRepository, identityRepository, userIdentityRepository, jwtProvider,
				permissionCache, auditRecorder, new SessionConfiguration.RefreshTokenTtl(TTL), mutableClock);
		when(refreshTokenRepository.findUserPublicIdByTokenHash(secret.hash()))
				.thenReturn(Optional.of(user.publicId().value()));
		when(userRepository.findByPublicIdForUpdate(user.publicId().value()))
				.thenAnswer(ignored -> {
					mutableClock.set(expiresAt);
					return Optional.of(user);
				});
		when(refreshTokenRepository.findByTokenHash(secret.hash())).thenReturn(Optional.of(stored));

		assertThatThrownBy(() -> lockAwareService.rotate(secret.raw()))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.REFRESH_TOKEN_EXPIRED);
		verify(refreshTokenRepository, never()).save(any());
	}

	@Test
	@DisplayName("없는 Token은 REFRESH_TOKEN_INVALID로 거절한다")
	void rejectsUnknownToken() {
		when(refreshTokenRepository.findUserPublicIdByTokenHash(anyString()))
				.thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.rotate("forged-token"))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.REFRESH_TOKEN_INVALID);
	}

	@Test
	@DisplayName("로그아웃은 그 세션만 폐기한다")
	void closeRevokesOnlyThatSession() {
		SecretToken secret = SecretToken.generate();
		RefreshToken stored = givenStoredToken(secret, NOW);

		service.close(secret.raw());

		assertThat(stored.revokedAt()).isEqualTo(NOW);
		verify(refreshTokenRepository).save(stored);
	}

	@Test
	void repeatedLogoutDoesNotInvalidateNewLogin() {
		SecretToken secret = SecretToken.generate();
		givenStoredToken(secret, NOW);
		service.close(secret.raw());
		AuthenticatedSession newLogin = service.open(user);

		service.close(secret.raw());

		assertThat(user.sessionVersion()).isEqualTo(1);
		assertThat(payloadOf(newLogin.accessToken())).contains("\"sv\":1");
		verify(permissionCache).evict(user.publicId().value());
	}

	@Test
	void logoutOfRotatedTokenDoesNotInvalidateCurrentSession() {
		SecretToken secret = SecretToken.generate();
		RefreshToken stored = givenStoredToken(secret, NOW);
		AuthenticatedSession rotated = service.rotate(secret.raw());

		service.close(secret.raw());

		assertThat(user.sessionVersion()).isZero();
		assertThat(stored.revokedAt()).isNull();
		assertThat(payloadOf(rotated.accessToken())).contains("\"sv\":0");
		verify(permissionCache, never()).evict(anyString());
	}

	@Test
	void logoutOfExpiredTokenDoesNotInvalidateCurrentSession() {
		SecretToken secret = SecretToken.generate();
		RefreshToken stored = givenStoredToken(secret, NOW.minus(TTL));

		service.close(secret.raw());

		assertThat(user.sessionVersion()).isZero();
		assertThat(stored.revokedAt()).isNull();
		verify(permissionCache, never()).evict(anyString());
	}

	@Test
	void logoutRechecksTokenStateAfterWaitingForUserLock() {
		SecretToken secret = SecretToken.generate();
		RefreshToken stored = givenStoredToken(secret, NOW);
		when(userRepository.findByPublicIdForUpdate(user.publicId().value())).thenAnswer(invocation -> {
			stored.revoke(NOW);
			user.invalidateSessions(NOW);
			return Optional.of(user);
		});

		service.close(secret.raw());

		assertThat(user.sessionVersion()).isEqualTo(1);
		verify(refreshTokenRepository, never()).save(any());
		verify(permissionCache, never()).evict(anyString());
	}

	@Test
	@DisplayName("모르는 Token으로 로그아웃해도 조용히 성공한다")
	void closeIsIdempotentForUnknownToken() {
		when(refreshTokenRepository.findUserPublicIdByTokenHash(anyString()))
				.thenReturn(Optional.empty());

		service.close("already-gone");

		verify(refreshTokenRepository, never()).save(any());
	}

	@Test
	@DisplayName("로그아웃은 Gateway 권한 캐시도 즉시 지운다 — TTL 을 기다리지 않는다 (NFR-007)")
	void closeEvictsPermissionCache() {
		SecretToken secret = SecretToken.generate();
		givenStoredToken(secret, NOW);

		service.close(secret.raw());

		verify(permissionCache).evict(user.publicId().value());
	}

	@Test
	@DisplayName("모르는 Token 이면 지울 캐시도 없다 — 남의 공개 ID 를 추측해 캐시를 비우지 못한다")
	void closeDoesNotEvictForUnknownToken() {
		when(refreshTokenRepository.findUserPublicIdByTokenHash(anyString()))
				.thenReturn(Optional.empty());

		service.close("already-gone");

		verify(permissionCache, never()).evict(anyString());
	}

	@Test
	@DisplayName("전체 폐기는 살아 있는 세션만 끊고 그 수를 돌려준다")
	void closeAllRevokesLiveSessions() {
		RefreshToken first = RefreshToken.issue(user, "hash-1", NOW, TTL);
		RefreshToken second = RefreshToken.issue(user, "hash-2", NOW, TTL);
		when(userRepository.findByPublicIdForUpdate(user.publicId().value()))
				.thenReturn(Optional.of(user));
		when(refreshTokenRepository.findByUserAndUsedAtIsNullAndRevokedAtIsNull(user))
				.thenReturn(List.of(first, second));

		int closed = service.closeAll(user);

		assertThat(closed).isEqualTo(2);
		assertThat(first.revokedAt()).isEqualTo(NOW);
		assertThat(second.revokedAt()).isEqualTo(NOW);
		verify(refreshTokenRepository).saveAll(List.of(first, second));
		// 비밀번호 재설정(AUTH-14)이 이 경로를 쓴다 — 자격증명이 바뀌었는데 캐시가 남으면 안 된다.
		verify(permissionCache).evict(user.publicId().value());
	}

	private RefreshToken givenStoredToken(SecretToken secret, Instant issuedAt) {
		RefreshToken stored = RefreshToken.issue(user, secret.hash(), issuedAt, TTL);
		when(refreshTokenRepository.findUserPublicIdByTokenHash(secret.hash()))
				.thenReturn(Optional.of(user.publicId().value()));
		when(userRepository.findByPublicIdForUpdate(user.publicId().value()))
				.thenReturn(Optional.of(user));
		when(refreshTokenRepository.findByTokenHash(secret.hash())).thenReturn(Optional.of(stored));
		return stored;
	}
}
