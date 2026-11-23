package com.ssafy.apseogage.auth.auth.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ssafy.apseogage.auth.auth.domain.AppUser;
import com.ssafy.apseogage.auth.auth.domain.AuthIdentity;
import com.ssafy.apseogage.auth.auth.domain.AuthProvider;
import com.ssafy.apseogage.auth.auth.domain.IdentityLinkStatus;
import com.ssafy.apseogage.auth.auth.domain.IdentityLinkedBy;
import com.ssafy.apseogage.auth.auth.domain.UserIdentity;
import com.ssafy.apseogage.auth.auth.domain.UserStatus;
import com.ssafy.apseogage.auth.auth.infrastructure.AppUserRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.AuthIdentityRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.UserIdentityRepository;
import com.ssafy.apseogage.auth.business.domain.Business;
import com.ssafy.apseogage.auth.business.infrastructure.BusinessRepository;
import com.ssafy.apseogage.auth.common.api.PublicId;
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
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * 계정 연결·해제의 분기 (AUTH-10 · AUTH-12).
 *
 * <p>DB 는 {@code IdentityLinkPersistenceTest} 가 본다. 여기서 보는 것은 <b>어떤 조건에서
 * 수단이 옮겨지거나 지워지는가</b>다 — 그 판정이 틀리면 동의 없이 계정이 병합되거나
 * 마지막 로그인 수단이 사라진다.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class IdentityLinkServiceTest {

	private static final long CALLER_ID = 42L;
	private static final long TARGET_ID = 7L;
	private static final Instant NOW = Instant.parse("2026-09-13T03:00:00Z");
	private static final String IV_ID = "iv_01JT3K9M7XKPZ9WY2RTBCDEFGH";
	private static final String TARGET_PUBLIC_ID = "usr_01JAV0K3M2Q8XZPWY4RTBCDEFG";
	private static final String REQUEST_ID = "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11";
	private static final String PASSWORD_HASH = "$2a$10$hash";

	@Mock
	private AppUserRepository appUserRepository;
	@Mock
	private AuthIdentityRepository authIdentityRepository;
	@Mock
	private UserIdentityRepository userIdentityRepository;
	@Mock
	private BusinessRepository businessRepository;
	@Mock
	private PendingVerificationStore pendingStore;
	@Mock
	private SessionService sessionService;
	@Mock
	private PasswordEncoder passwordEncoder;
	@Mock
	private com.ssafy.apseogage.auth.business.application.PermissionCacheWriter permissionCache;
	@Mock
	private com.ssafy.apseogage.auth.audit.application.AuditRecorder auditRecorder;

	private AppUser caller;
	private AppUser target;
	private IdentityLinkService service;

	@BeforeEach
	void setUp() {
		caller = user(CALLER_ID, "usr_01JAV7K3M2Q8XZPWY4RTBCDEFG");
		target = user(TARGET_ID, TARGET_PUBLIC_ID);
		service = new IdentityLinkService(
				appUserRepository, authIdentityRepository, userIdentityRepository,
				businessRepository, pendingStore, sessionService, passwordEncoder,
				permissionCache, auditRecorder, Clock.fixed(NOW, ZoneOffset.UTC));

		when(appUserRepository.findByIdForUpdate(CALLER_ID)).thenReturn(Optional.of(caller));
		when(appUserRepository.findByIdForUpdate(TARGET_ID)).thenReturn(Optional.of(target));
		when(appUserRepository.findByPublicId(TARGET_PUBLIC_ID)).thenReturn(Optional.of(target));
		PublicId targetPublicId = target.publicId();
		when(sessionService.open(target)).thenReturn(new AuthenticatedSession(
				"access", "refresh", Duration.ofMinutes(30), targetPublicId,
				null, "김사장", List.of(AuthProvider.LOCAL, AuthProvider.KAKAO)));
	}

	// ── AUTH-10 ────────────────────────────────────────────────

	@Test
	@DisplayName("동의·CI 일치·대상 존재가 모두 맞으면 수단을 옮기고 대상 기준 세션을 연다")
	void movesIdentityAndOpensTargetSession() {
		AuthIdentity kakao = AuthIdentity.social(caller, AuthProvider.KAKAO, "kakao-123", NOW);
		verified(TARGET_PUBLIC_ID);
		when(authIdentityRepository.findByUserAndLinkStatus(caller, IdentityLinkStatus.LINKED))
				.thenReturn(List.of(kakao));
		when(authIdentityRepository.existsByUserAndProvider(target, AuthProvider.KAKAO))
				.thenReturn(false);
		when(authIdentityRepository.findByUserOrderByLinkedAtAsc(target))
				.thenReturn(List.of(AuthIdentity.local(target, "own@example.com", PASSWORD_HASH, NOW), kakao));

		Business primary = mock(Business.class);
		when(primary.publicId()).thenReturn(
				PublicId.parse(PublicId.Prefix.BUSINESS, "biz_01JAV8K3M2Q8XZPWY4RTBCDEFG"));
		when(businessRepository.findByOwnerAndPrimaryIsTrue(target)).thenReturn(Optional.of(primary));

		IdentityLinkResult result = service.link(CALLER_ID, IV_ID, TARGET_PUBLIC_ID, true, REQUEST_ID);

		assertThat(kakao.user()).isSameAs(target);
		assertThat(kakao.linkedAt()).isEqualTo(NOW);
		// Spec §옮긴 뒤 — CI_MERGE 와 검증 시각이 "언제 어떤 근거로 붙였는가"의 기록이다.
		assertThat(kakao).extracting("linkedBy").isEqualTo(IdentityLinkedBy.CI_MERGE);
		assertThat(kakao).extracting("verifiedAt").isEqualTo(NOW.minusSeconds(60));
		assertThat(result.userId()).isEqualTo(TARGET_PUBLIC_ID);
		assertThat(result.linkedProvider()).isEqualTo("KAKAO");
		assertThat(result.businessId()).isEqualTo("biz_01JAV8K3M2Q8XZPWY4RTBCDEFG");
		assertThat(result.accessToken()).isEqualTo("access");
		assertThat(result.linkedAt()).isEqualTo(NOW);
		assertThat(result.identities()).extracting(LinkedIdentities.Item::provider)
				.containsExactly("LOCAL", "KAKAO");
		assertThat(result.identities()).allMatch(LinkedIdentities.Item::removable);
		verify(sessionService).closeAll(caller);
		verify(pendingStore).delete(IV_ID);
	}

	@Test
	@DisplayName("호출자 PK 가 대상보다 작아도 호출자·대상이 뒤바뀌지 않고, 대표 사업장이 없으면 businessId 는 null 이다")
	void lockOrderDoesNotSwapCallerAndTarget() {
		long smallCaller = 3L;
		AppUser lowCaller = user(smallCaller, "usr_01JAV1K3M2Q8XZPWY4RTBCDEFG");
		when(appUserRepository.findByIdForUpdate(smallCaller)).thenReturn(Optional.of(lowCaller));
		AuthIdentity kakao = AuthIdentity.social(lowCaller, AuthProvider.KAKAO, "kakao-123", NOW);
		when(pendingStore.find(IV_ID)).thenReturn(Optional.of(
				PendingVerificationStore.Pending.ready(IV_ID, smallCaller, "ACCOUNT_LINK", NOW.plusSeconds(600))
						.verified(NOW.minusSeconds(60), TARGET_PUBLIC_ID, NOW.plusSeconds(600), false)));
		when(authIdentityRepository.findByUserAndLinkStatus(lowCaller, IdentityLinkStatus.LINKED))
				.thenReturn(List.of(kakao));
		when(authIdentityRepository.findByUserOrderByLinkedAtAsc(target)).thenReturn(List.of(kakao));

		IdentityLinkResult result = service.link(smallCaller, IV_ID, TARGET_PUBLIC_ID, true, REQUEST_ID);

		assertThat(kakao.user()).isSameAs(target);
		assertThat(result.businessId()).isNull();
		verify(sessionService).closeAll(lowCaller);
		verify(sessionService).open(target);
	}

	@Test
	@DisplayName("사전 검사와 커밋 사이에 같은 provider 가 생기면 UNIQUE 위반을 ALREADY_LINKED 로 바꾸고 세션을 건드리지 않는다")
	void uniqueRaceBecomesAlreadyLinked() {
		AuthIdentity kakao = AuthIdentity.social(caller, AuthProvider.KAKAO, "kakao-123", NOW);
		verified(TARGET_PUBLIC_ID);
		when(authIdentityRepository.findByUserAndLinkStatus(caller, IdentityLinkStatus.LINKED))
				.thenReturn(List.of(kakao));
		when(authIdentityRepository.existsByUserAndProvider(target, AuthProvider.KAKAO)).thenReturn(false);
		doThrow(new DataIntegrityViolationException("auth_identity_user_provider_uq"))
				.when(authIdentityRepository).flush();

		assertError(() -> service.link(CALLER_ID, IV_ID, TARGET_PUBLIC_ID, true, REQUEST_ID),
				ErrorCode.ALREADY_LINKED);

		verify(sessionService, never()).closeAll(any());
		verify(sessionService, never()).open(any());
		verify(pendingStore, never()).delete(anyString());
	}

	@Test
	@DisplayName("잠근 뒤 대상이 ACTIVE 가 아니면 USER_NOT_FOUND 다 — 정지 계정에 수단을 붙이지 않는다")
	void targetSuspendedAfterLockIsRejected() {
		verified(TARGET_PUBLIC_ID);
		AppUser suspendedLocked = user(TARGET_ID, TARGET_PUBLIC_ID);
		when(suspendedLocked.status()).thenReturn(UserStatus.SUSPENDED);
		when(appUserRepository.findByIdForUpdate(TARGET_ID)).thenReturn(Optional.of(suspendedLocked));

		assertError(() -> service.link(CALLER_ID, IV_ID, TARGET_PUBLIC_ID, true, REQUEST_ID),
				ErrorCode.USER_NOT_FOUND);

		verify(authIdentityRepository, never()).saveAll(any());
	}

	// ── AUTH-11 ────────────────────────────────────────────────

	@Test
	@DisplayName("조회는 마스킹 식별자와 CI 확인 여부를 주고, 수단이 하나면 removable 이 false 다")
	void listMasksIdentifiersAndMarksLastIdentity() {
		AuthIdentity local = AuthIdentity.local(caller, "owner@example.com", PASSWORD_HASH, NOW);
		when(appUserRepository.findById(CALLER_ID)).thenReturn(Optional.of(caller));
		when(authIdentityRepository.findByUserOrderByLinkedAtAsc(caller)).thenReturn(List.of(local));
		when(userIdentityRepository.findFirstByUserUserIdAndIdentityTypeOrderByIdentityIdAsc(
				CALLER_ID, UserIdentity.TYPE_CI)).thenReturn(Optional.of(mock(UserIdentity.class)));

		LinkedIdentities list = service.list(CALLER_ID);

		assertThat(list.identityVerified()).isTrue();
		assertThat(list.identities()).singleElement().satisfies(item -> {
			assertThat(item.maskedIdentifier()).isEqualTo("own***@example.com");
			assertThat(item.status()).isEqualTo("ACTIVE");
			assertThat(item.removable()).isFalse();
			assertThat(item.authIdentityId()).startsWith("aid_");
		});
	}

	@Test
	@DisplayName("사라진 사용자의 조회는 401 이다")
	void listForUnknownUserIsUnauthorized() {
		when(appUserRepository.findById(CALLER_ID)).thenReturn(Optional.empty());

		assertError(() -> service.list(CALLER_ID), ErrorCode.UNAUTHORIZED);
	}

	@Test
	@DisplayName("소셜 식별자는 앞 2자만 남기고 제공자명을 붙인다 — 1자짜리도 원문이 드러나지 않는다")
	void socialIdentifierIsMasked() {
		assertThat(AuthIdentity.social(caller, AuthProvider.KAKAO, "3412345678", NOW).maskedIdentifier())
				.isEqualTo("34***@kakao");
		assertThat(AuthIdentity.social(caller, AuthProvider.TOSS, "7", NOW).maskedIdentifier())
				.isEqualTo("7***@toss");
	}

	@Test
	@DisplayName("동의가 없으면 Redis 도 DB 도 보지 않고 422 CONSENT_REQUIRED 다 (BR-025)")
	void refusesWithoutConsent() {
		assertError(() -> service.link(CALLER_ID, IV_ID, TARGET_PUBLIC_ID, false, REQUEST_ID),
				ErrorCode.CONSENT_REQUIRED);
		assertError(() -> service.link(CALLER_ID, IV_ID, TARGET_PUBLIC_ID, null, REQUEST_ID),
				ErrorCode.CONSENT_REQUIRED);

		verify(pendingStore, never()).find(anyString());
		verify(appUserRepository, never()).findByIdForUpdate(anyLong());
	}

	@Test
	@DisplayName("없거나 남의 본인인증은 404 다")
	void unknownOrForeignVerificationIsNotFound() {
		when(pendingStore.find(IV_ID)).thenReturn(Optional.empty());
		assertError(() -> service.link(CALLER_ID, IV_ID, TARGET_PUBLIC_ID, true, REQUEST_ID),
				ErrorCode.VERIFICATION_NOT_FOUND);

		when(pendingStore.find(IV_ID)).thenReturn(Optional.of(
				PendingVerificationStore.Pending.ready(IV_ID, 99L, "ACCOUNT_LINK", NOW.plusSeconds(600))
						.verified(NOW, TARGET_PUBLIC_ID, NOW.plusSeconds(600), false)));
		assertError(() -> service.link(CALLER_ID, IV_ID, TARGET_PUBLIC_ID, true, REQUEST_ID),
				ErrorCode.VERIFICATION_NOT_FOUND);
	}

	@Test
	@DisplayName("아직 검증을 마치지 않은 기록(READY)은 409 다")
	void readyRecordIsNotCompleted() {
		when(pendingStore.find(IV_ID)).thenReturn(Optional.of(
				PendingVerificationStore.Pending.ready(IV_ID, CALLER_ID, "ACCOUNT_LINK", NOW.plusSeconds(600))));

		assertError(() -> service.link(CALLER_ID, IV_ID, TARGET_PUBLIC_ID, true, REQUEST_ID),
				ErrorCode.VERIFICATION_NOT_COMPLETED);
	}

	@Test
	@DisplayName("연결 유효 시간이 지났으면 422 VERIFICATION_EXPIRED 다")
	void expiredRecordIsRejected() {
		when(pendingStore.find(IV_ID)).thenReturn(Optional.of(
				PendingVerificationStore.Pending.ready(IV_ID, CALLER_ID, "ACCOUNT_LINK", NOW)
						.verified(NOW.minusSeconds(700), TARGET_PUBLIC_ID, NOW, false)));

		assertError(() -> service.link(CALLER_ID, IV_ID, TARGET_PUBLIC_ID, true, REQUEST_ID),
				ErrorCode.VERIFICATION_EXPIRED);
	}

	@Test
	@DisplayName("클라이언트가 보낸 대상이 저장된 후보와 다르면 CI_MISMATCH — 이메일이 같아도 (BR-026)")
	void targetMustBeTheStoredCandidate() {
		verified("usr_01JAV9K3M2Q8XZPWY4RTBCDEFG");
		assertError(() -> service.link(CALLER_ID, IV_ID, TARGET_PUBLIC_ID, true, REQUEST_ID),
				ErrorCode.CI_MISMATCH);

		verified(null);
		assertError(() -> service.link(CALLER_ID, IV_ID, TARGET_PUBLIC_ID, true, REQUEST_ID),
				ErrorCode.CI_MISMATCH);

		verify(authIdentityRepository, never()).saveAll(any());
	}

	@Test
	@DisplayName("대상이 없거나 ACTIVE 가 아니면 404 USER_NOT_FOUND 다")
	void targetMustBeActive() {
		verified(TARGET_PUBLIC_ID);
		when(target.status()).thenReturn(UserStatus.SUSPENDED);

		assertError(() -> service.link(CALLER_ID, IV_ID, TARGET_PUBLIC_ID, true, REQUEST_ID),
				ErrorCode.USER_NOT_FOUND);
	}

	@Test
	@DisplayName("대상에 같은 제공자가 이미 있으면 409 ALREADY_LINKED 고 아무것도 옮기지 않는다")
	void refusesWhenTargetAlreadyHasProvider() {
		AuthIdentity kakao = AuthIdentity.social(caller, AuthProvider.KAKAO, "kakao-123", NOW);
		verified(TARGET_PUBLIC_ID);
		when(authIdentityRepository.findByUserAndLinkStatus(caller, IdentityLinkStatus.LINKED))
				.thenReturn(List.of(kakao));
		when(authIdentityRepository.existsByUserAndProvider(target, AuthProvider.KAKAO))
				.thenReturn(true);

		assertError(() -> service.link(CALLER_ID, IV_ID, TARGET_PUBLIC_ID, true, REQUEST_ID),
				ErrorCode.ALREADY_LINKED);

		assertThat(kakao.user()).isSameAs(caller);
		verify(sessionService, never()).closeAll(any());
		verify(sessionService, never()).open(any());
		verify(pendingStore, never()).delete(anyString());
	}

	@Test
	@DisplayName("옮길 수단이 없으면(이미 옮긴 재요청) 404 IDENTITY_NOT_FOUND 다 — 두 번 옮기지 않는다")
	void replayAfterSuccessMovesNothing() {
		verified(TARGET_PUBLIC_ID);
		when(authIdentityRepository.findByUserAndLinkStatus(caller, IdentityLinkStatus.LINKED))
				.thenReturn(List.of());

		assertError(() -> service.link(CALLER_ID, IV_ID, TARGET_PUBLIC_ID, true, REQUEST_ID),
				ErrorCode.IDENTITY_NOT_FOUND);
	}

	// ── AUTH-12 ────────────────────────────────────────────────

	@Test
	@DisplayName("비밀번호 재인증에 성공하면 수단을 지우고 남은 수를 준다")
	void unlinksAfterPasswordReauth() {
		AuthIdentity local = AuthIdentity.local(caller, "own@example.com", PASSWORD_HASH, NOW);
		AuthIdentity kakao = AuthIdentity.social(caller, AuthProvider.KAKAO, "kakao-123", NOW);
		String kakaoId = kakao.publicId().value();
		when(authIdentityRepository.findByPublicIdAndUser(kakaoId, caller)).thenReturn(Optional.of(kakao));
		when(authIdentityRepository.findByUserAndProvider(caller, AuthProvider.LOCAL))
				.thenReturn(Optional.of(local));
		when(passwordEncoder.matches("Example!2026", PASSWORD_HASH)).thenReturn(true);
		when(authIdentityRepository.findByUserOrderByLinkedAtAsc(caller)).thenReturn(List.of(local, kakao));

		IdentityUnlinkResult result = service.unlink(
				CALLER_ID, kakaoId, new Reauth("PASSWORD", "Example!2026", null), REQUEST_ID);

		assertThat(result.provider()).isEqualTo("KAKAO");
		assertThat(result.status()).isEqualTo("UNLINKED");
		assertThat(result.remainingIdentities()).isEqualTo(1);
		verify(authIdentityRepository).delete(kakao);
		// CLAUDE.md §5 — 연결 해제는 즉시 무효화 대상이다. TTL 만큼 해제 이전 권한이 남으면 NFR-007 위반.
		verify(permissionCache).evict(caller.publicId().value());
	}

	@Test
	@DisplayName("재인증이 없거나 비밀번호가 틀리면 401 REAUTH_REQUIRED 고 지우지 않는다")
	void unlinkRequiresReauth() {
		AuthIdentity local = AuthIdentity.local(caller, "own@example.com", PASSWORD_HASH, NOW);
		AuthIdentity kakao = AuthIdentity.social(caller, AuthProvider.KAKAO, "kakao-123", NOW);
		String kakaoId = kakao.publicId().value();
		when(authIdentityRepository.findByPublicIdAndUser(kakaoId, caller)).thenReturn(Optional.of(kakao));
		when(authIdentityRepository.findByUserAndProvider(caller, AuthProvider.LOCAL))
				.thenReturn(Optional.of(local));
		when(passwordEncoder.matches(anyString(), anyString())).thenReturn(false);

		assertError(() -> service.unlink(CALLER_ID, kakaoId, null, REQUEST_ID),
				ErrorCode.REAUTH_REQUIRED);
		assertError(() -> service.unlink(CALLER_ID, kakaoId,
						new Reauth("PASSWORD", "wrong", null), REQUEST_ID),
				ErrorCode.REAUTH_REQUIRED);
		assertError(() -> service.unlink(CALLER_ID, kakaoId,
						new Reauth("FINGERPRINT", null, null), REQUEST_ID),
				ErrorCode.REAUTH_REQUIRED);

		verify(authIdentityRepository, never()).delete(any());
	}

	@Test
	@DisplayName("본인인증 재인증은 검증 전부터 내 것이던 CI · IDENTITY_CONFIRM 목적 · 후보 없음일 때만 인정한다")
	void identityVerificationReauthMustBeOwnCi() {
		AuthIdentity local = AuthIdentity.local(caller, "own@example.com", PASSWORD_HASH, NOW);
		AuthIdentity kakao = AuthIdentity.social(caller, AuthProvider.KAKAO, "kakao-123", NOW);
		String kakaoId = kakao.publicId().value();
		Reauth byVerification = new Reauth("IDENTITY_VERIFICATION", null, IV_ID);
		when(authIdentityRepository.findByPublicIdAndUser(kakaoId, caller)).thenReturn(Optional.of(kakao));
		when(authIdentityRepository.findByUserOrderByLinkedAtAsc(caller)).thenReturn(List.of(local, kakao));

		// 후보가 있다 = 남의 CI 다.
		verified(TARGET_PUBLIC_ID, "IDENTITY_CONFIRM", false);
		assertError(() -> service.unlink(CALLER_ID, kakaoId, byVerification, REQUEST_ID),
				ErrorCode.REAUTH_REQUIRED);
		// 후보는 없지만 이 계정에 처음 등록된(또는 덮어쓴) CI 다 — 탈취 세션으로 자기 휴대폰을
		// 인증한 경우가 여기다. "본인 확인"이 아니라 "CI 등록"이므로 재인증이 아니다.
		verified(null, "IDENTITY_CONFIRM", false);
		assertError(() -> service.unlink(CALLER_ID, kakaoId, byVerification, REQUEST_ID),
				ErrorCode.REAUTH_REQUIRED);
		// 계정 연결 목적으로 발급한 인증은 재인증에 쓸 수 없다.
		verified(null, "ACCOUNT_LINK", true);
		assertError(() -> service.unlink(CALLER_ID, kakaoId, byVerification, REQUEST_ID),
				ErrorCode.REAUTH_REQUIRED);
		verify(authIdentityRepository, never()).delete(any());
		verify(pendingStore, never()).delete(anyString());

		verified(null, "IDENTITY_CONFIRM", true);
		IdentityUnlinkResult result = service.unlink(CALLER_ID, kakaoId, byVerification, REQUEST_ID);

		assertThat(result.remainingIdentities()).isEqualTo(1);
		verify(authIdentityRepository).delete(kakao);
		verify(pendingStore).delete(IV_ID);
	}

	@Test
	@DisplayName("만료·READY·없는 본인인증으로는 재인증할 수 없고 이유를 구분해 주지 않는다")
	void unusableVerificationIsJustReauthRequired() {
		AuthIdentity local = AuthIdentity.local(caller, "own@example.com", PASSWORD_HASH, NOW);
		AuthIdentity kakao = AuthIdentity.social(caller, AuthProvider.KAKAO, "kakao-123", NOW);
		String kakaoId = kakao.publicId().value();
		Reauth byVerification = new Reauth("IDENTITY_VERIFICATION", null, IV_ID);
		when(authIdentityRepository.findByPublicIdAndUser(kakaoId, caller)).thenReturn(Optional.of(kakao));
		when(authIdentityRepository.findByUserOrderByLinkedAtAsc(caller)).thenReturn(List.of(local, kakao));

		when(pendingStore.find(IV_ID)).thenReturn(Optional.empty());
		assertError(() -> service.unlink(CALLER_ID, kakaoId, byVerification, REQUEST_ID),
				ErrorCode.REAUTH_REQUIRED);
		when(pendingStore.find(IV_ID)).thenReturn(Optional.of(
				PendingVerificationStore.Pending.ready(IV_ID, CALLER_ID, "IDENTITY_CONFIRM", NOW.plusSeconds(600))));
		assertError(() -> service.unlink(CALLER_ID, kakaoId, byVerification, REQUEST_ID),
				ErrorCode.REAUTH_REQUIRED);
		when(pendingStore.find(IV_ID)).thenReturn(Optional.of(
				PendingVerificationStore.Pending.ready(IV_ID, CALLER_ID, "IDENTITY_CONFIRM", NOW)
						.verified(NOW.minusSeconds(700), null, NOW, true)));
		assertError(() -> service.unlink(CALLER_ID, kakaoId, byVerification, REQUEST_ID),
				ErrorCode.REAUTH_REQUIRED);
		assertError(() -> service.unlink(CALLER_ID, kakaoId,
						new Reauth("IDENTITY_VERIFICATION", null, null), REQUEST_ID),
				ErrorCode.REAUTH_REQUIRED);

		verify(authIdentityRepository, never()).delete(any());
		verify(pendingStore, never()).delete(anyString());
	}

	@Test
	@DisplayName("LOCAL 수단이 없는 계정은 비밀번호로 재인증할 수 없다")
	void passwordReauthNeedsLocalIdentity() {
		AuthIdentity kakao = AuthIdentity.social(caller, AuthProvider.KAKAO, "kakao-123", NOW);
		AuthIdentity toss = AuthIdentity.social(caller, AuthProvider.TOSS, "toss-456", NOW);
		String kakaoId = kakao.publicId().value();
		when(authIdentityRepository.findByPublicIdAndUser(kakaoId, caller)).thenReturn(Optional.of(kakao));
		when(authIdentityRepository.findByUserAndProvider(caller, AuthProvider.LOCAL))
				.thenReturn(Optional.empty());
		when(authIdentityRepository.findByUserOrderByLinkedAtAsc(caller)).thenReturn(List.of(kakao, toss));

		assertError(() -> service.unlink(CALLER_ID, kakaoId,
						new Reauth("PASSWORD", "Example!2026", null), REQUEST_ID),
				ErrorCode.REAUTH_REQUIRED);

		verify(passwordEncoder, never()).matches(any(), any());
		verify(authIdentityRepository, never()).delete(any());
	}

	@Test
	@DisplayName("재인증 기록은 마지막-수단 검사를 통과한 뒤에만 소비한다")
	void verificationIsNotConsumedWhenLastIdentityBlocks() {
		AuthIdentity kakao = AuthIdentity.social(caller, AuthProvider.KAKAO, "kakao-123", NOW);
		String kakaoId = kakao.publicId().value();
		when(authIdentityRepository.findByPublicIdAndUser(kakaoId, caller)).thenReturn(Optional.of(kakao));
		when(authIdentityRepository.findByUserOrderByLinkedAtAsc(caller)).thenReturn(List.of(kakao));
		verified(null, "IDENTITY_CONFIRM", true);

		assertError(() -> service.unlink(CALLER_ID, kakaoId,
						new Reauth("IDENTITY_VERIFICATION", null, IV_ID), REQUEST_ID),
				ErrorCode.LAST_IDENTITY_NOT_REMOVABLE);

		verify(pendingStore, never()).delete(anyString());
	}

	@Test
	@DisplayName("마지막 로그인 수단은 재인증에 성공해도 지우지 않는다 (FR-AUTH-003)")
	void lastIdentityIsNotRemovable() {
		AuthIdentity local = AuthIdentity.local(caller, "own@example.com", PASSWORD_HASH, NOW);
		String localId = local.publicId().value();
		when(authIdentityRepository.findByPublicIdAndUser(localId, caller)).thenReturn(Optional.of(local));
		when(authIdentityRepository.findByUserAndProvider(caller, AuthProvider.LOCAL))
				.thenReturn(Optional.of(local));
		when(passwordEncoder.matches("Example!2026", PASSWORD_HASH)).thenReturn(true);
		when(authIdentityRepository.findByUserOrderByLinkedAtAsc(caller)).thenReturn(List.of(local));

		assertError(() -> service.unlink(CALLER_ID, localId,
						new Reauth("PASSWORD", "Example!2026", null), REQUEST_ID),
				ErrorCode.LAST_IDENTITY_NOT_REMOVABLE);

		verify(authIdentityRepository, never()).delete(any());
	}

	@Test
	@DisplayName("남의 로그인 수단은 404 다 — 존재를 알려주지 않는다")
	void foreignIdentityIsNotFound() {
		when(authIdentityRepository.findByPublicIdAndUser(anyString(), eq(caller)))
				.thenReturn(Optional.empty());

		assertError(() -> service.unlink(CALLER_ID, "aid_01JT5AM7XKPZ9WY2RTBCDEFGH",
						new Reauth("PASSWORD", "Example!2026", null), REQUEST_ID),
				ErrorCode.IDENTITY_NOT_FOUND);
	}

	// ── helpers ────────────────────────────────────────────────

	private void verified(String candidateUserId) {
		verified(candidateUserId, "ACCOUNT_LINK", false);
	}

	private void verified(String candidateUserId, String purpose, boolean ownCiConfirmed) {
		when(pendingStore.find(IV_ID)).thenReturn(Optional.of(
				PendingVerificationStore.Pending.ready(IV_ID, CALLER_ID, purpose, NOW.plusSeconds(600))
						.verified(NOW.minusSeconds(60), candidateUserId, NOW.plusSeconds(600),
								ownCiConfirmed)));
	}

	/** Entity 의 내부 PK 는 DB 가 준다. 단위 테스트에서는 흉내 낸다. */
	private static AppUser user(long internalId, String publicId) {
		AppUser user = mock(AppUser.class);
		when(user.internalId()).thenReturn(internalId);
		when(user.publicId()).thenReturn(PublicId.parse(PublicId.Prefix.USER, publicId));
		when(user.status()).thenReturn(UserStatus.ACTIVE);
		return user;
	}

	private static void assertError(Runnable call, ErrorCode expected) {
		assertThatThrownBy(call::run)
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(expected);
	}
}
