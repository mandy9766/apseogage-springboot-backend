package com.ssafy.apseogage.auth.auth.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.ssafy.apseogage.auth.auth.domain.ProtectedCi;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * 본인인증 시작·검증의 분기 (AUTH-08 · AUTH-09).
 *
 * <p>PortOne HTTP 와 DB 는 각각 다른 테스트가 본다. 여기서 보는 것은 <b>어떤 조건에서
 * 계정 연결로 넘어가는가</b>다 — 그 판정이 틀리면 남의 계정이 연결된다.
 */
@ExtendWith(MockitoExtension.class)
class IdentityVerificationServiceTest {

	private static final long USER_ID = 42L;
	private static final long OTHER_USER_ID = 77L;
	private static final String IDEMPOTENCY_KEY = "4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f";
	private static final String REQUEST_ID = "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11";
	private static final String CI = "kE7pQ2mXvR4tYuIoPaSdFgHjKlZxCvBnM1234567890=";
	private static final String PEPPER = "test-pepper-9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11";
	private static final Instant NOW = Instant.parse("2026-09-11T03:00:00Z");
	private static final PortOneClient.StoreChannel STORE_CHANNEL =
			new PortOneClient.StoreChannel("store-4a2b1c8d", "channel-key-9f1c3a5e");

	@Mock
	private PortOneClient portOneClient;
	@Mock
	private PendingVerificationStore pendingStore;
	@Mock
	private UserIdentityService userIdentityService;

	private IdentityVerificationService service;

	@BeforeEach
	void setUp() {
		service = new IdentityVerificationService(
				portOneClient, pendingStore, userIdentityService,
				Clock.fixed(NOW, ZoneOffset.UTC), PEPPER, false);
	}

	// ── AUTH-08 발급 ────────────────────────────────────────────

	@Test
	@DisplayName("발급하면 iv_ 식별자와 상점 정보를 주고 10분 뒤 만료다")
	void issuesIdentifierWithStoreChannel() {
		when(portOneClient.storeChannel()).thenReturn(STORE_CHANNEL);
		when(pendingStore.findByIdempotencyKey(USER_ID, IDEMPOTENCY_KEY))
				.thenReturn(Optional.empty());

		VerificationStart start = service.start(USER_ID, IDEMPOTENCY_KEY, "ACCOUNT_LINK");

		assertThat(start.created()).isTrue();
		assertThat(start.identityVerificationId()).startsWith("iv_");
		assertThat(start.storeId()).isEqualTo("store-4a2b1c8d");
		assertThat(start.channelKey()).isEqualTo("channel-key-9f1c3a5e");
		assertThat(start.expiresAt()).isEqualTo(NOW.plusSeconds(600));
	}

	@Test
	@DisplayName("같은 Idempotency-Key 재요청은 새 자원을 만들지 않는다")
	void reusesIdentifierForSameIdempotencyKey() {
		String existingId = "iv_01JT3K9M7XKPZ9WY2RTBCDEF";
		when(portOneClient.storeChannel()).thenReturn(STORE_CHANNEL);
		when(pendingStore.findByIdempotencyKey(USER_ID, IDEMPOTENCY_KEY))
				.thenReturn(Optional.of(existingId));
		when(pendingStore.find(existingId)).thenReturn(Optional.of(
				PendingVerificationStore.Pending.ready(
						existingId, USER_ID, "ACCOUNT_LINK", NOW.plusSeconds(300))));

		VerificationStart start = service.start(USER_ID, IDEMPOTENCY_KEY, "ACCOUNT_LINK");

		assertThat(start.created()).isFalse();
		assertThat(start.identityVerificationId()).isEqualTo(existingId);
		verify(pendingStore, never()).save(any());
	}

	@Test
	@DisplayName("기록이 이미 만료됐으면 그 키로도 새로 발급한다")
	void issuesAgainWhenRememberedRecordExpired() {
		when(portOneClient.storeChannel()).thenReturn(STORE_CHANNEL);
		when(pendingStore.findByIdempotencyKey(USER_ID, IDEMPOTENCY_KEY))
				.thenReturn(Optional.of("iv_01JT3K9M7XKPZ9WY2RTBCDEF"));
		when(pendingStore.find(anyString())).thenReturn(Optional.empty());

		VerificationStart start = service.start(USER_ID, IDEMPOTENCY_KEY, "ACCOUNT_LINK");

		assertThat(start.created()).isTrue();
		verify(pendingStore).save(any());
	}

	@Test
	@DisplayName("발급 기록에 요청자를 남긴다 — 검증 때 남의 식별자를 걸러내는 근거다")
	void recordsRequesterOnPending() {
		when(portOneClient.storeChannel()).thenReturn(STORE_CHANNEL);
		when(pendingStore.findByIdempotencyKey(USER_ID, IDEMPOTENCY_KEY))
				.thenReturn(Optional.empty());

		service.start(USER_ID, IDEMPOTENCY_KEY, "IDENTITY_CONFIRM");

		ArgumentCaptor<PendingVerificationStore.Pending> saved =
				ArgumentCaptor.forClass(PendingVerificationStore.Pending.class);
		verify(pendingStore).save(saved.capture());
		assertThat(saved.getValue().userId()).isEqualTo(USER_ID);
		assertThat(saved.getValue().purpose()).isEqualTo("IDENTITY_CONFIRM");
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"", "LOGIN", "account_link"})
	@DisplayName("지원하지 않는 purpose 는 400 이고 아무것도 발급하지 않는다")
	void rejectsUnsupportedPurpose(String purpose) {
		assertThatThrownBy(() -> service.start(USER_ID, IDEMPOTENCY_KEY, purpose))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.VALIDATION_ERROR);
		verifyNoInteractions(pendingStore);
	}

	// ── AUTH-09 검증 ────────────────────────────────────────────

	@Test
	@DisplayName("VERIFIED 면 CI 를 보호값으로 저장하고 후보를 알려준다")
	void verifiesAndReportsCandidate() {
		Instant verifiedAt = NOW.minusSeconds(30);
		givenPendingOf(USER_ID);
		when(portOneClient.fetch("iv_x")).thenReturn(
				PortOneClient.Verification.verified(CI, verifiedAt));
		when(userIdentityService.recordAndFindCandidate(
				eq(USER_ID), any(), eq("iv_x"), eq(verifiedAt), eq(REQUEST_ID)))
				.thenReturn(new VerificationOutcome.LinkCandidate(
						"usr_01JAV0", "own***@example.com", List.of("LOCAL")));

		VerificationOutcome outcome = service.verify(USER_ID, "iv_x", REQUEST_ID);

		assertThat(outcome.status()).isEqualTo("VERIFIED");
		assertThat(outcome.linkable()).isTrue();
		assertThat(outcome.linkCandidate().userId()).isEqualTo("usr_01JAV0");
		assertThat(outcome.linkExpiresAt()).isEqualTo(NOW.plusSeconds(600));
	}

	@Test
	@DisplayName("저장하는 값은 CI 원문이 아니라 보호값이다")
	void storesProtectedCiNotRaw() {
		givenPendingOf(USER_ID);
		when(portOneClient.fetch("iv_x")).thenReturn(
				PortOneClient.Verification.verified(CI, NOW));

		service.verify(USER_ID, "iv_x", REQUEST_ID);

		ArgumentCaptor<ProtectedCi> stored = ArgumentCaptor.forClass(ProtectedCi.class);
		verify(userIdentityService).recordAndFindCandidate(
				anyLong(), stored.capture(), anyString(), any(), anyString());
		assertThat(stored.getValue().value())
				.isEqualTo(ProtectedCi.of(CI, PEPPER).value())
				.doesNotContain(CI);
	}

	/** AUTH-12 재인증의 근거다. 기록(덮어쓰기) 전에 판정해 저장해야 한다. */
	@Test
	@DisplayName("검증 전부터 내 CI 였는지를 기록에 남긴다 — 처음 인증이면 false")
	void storesWhetherCiWasAlreadyOwn() {
		givenPendingOf(USER_ID);
		when(portOneClient.fetch("iv_x")).thenReturn(
				PortOneClient.Verification.verified(CI, NOW));
		when(userIdentityService.isOwnCi(eq(USER_ID), any())).thenReturn(true);
		ArgumentCaptor<PendingVerificationStore.Pending> saved =
				ArgumentCaptor.forClass(PendingVerificationStore.Pending.class);

		service.verify(USER_ID, "iv_x", REQUEST_ID);

		verify(pendingStore).save(saved.capture());
		assertThat(saved.getValue().ownCiConfirmed()).isTrue();
		// isOwnCi 가 record 보다 먼저 불려야 한다 — 그 뒤에는 항상 내 것이 된다.
		var order = inOrder(userIdentityService);
		order.verify(userIdentityService).isOwnCi(eq(USER_ID), any());
		order.verify(userIdentityService).recordAndFindCandidate(
				anyLong(), any(), anyString(), any(), anyString());
	}

	@Test
	@DisplayName("후보가 없어도 오류가 아니다 — linkable false 로 성공이다")
	void noCandidateIsStillSuccess() {
		givenPendingOf(USER_ID);
		when(portOneClient.fetch("iv_x")).thenReturn(
				PortOneClient.Verification.verified(CI, NOW));
		when(userIdentityService.recordAndFindCandidate(
				anyLong(), any(), anyString(), any(), anyString())).thenReturn(null);

		VerificationOutcome outcome = service.verify(USER_ID, "iv_x", REQUEST_ID);

		assertThat(outcome.linkable()).isFalse();
		assertThat(outcome.linkCandidate()).isNull();
	}

	@Test
	@DisplayName("아직 인증을 마치지 않았으면 409 이고 CI 를 저장하지 않는다")
	void rejectsIncompleteVerification() {
		givenPendingOf(USER_ID);
		when(portOneClient.fetch("iv_x")).thenReturn(PortOneClient.Verification.pending());

		assertThatThrownBy(() -> service.verify(USER_ID, "iv_x", REQUEST_ID))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.VERIFICATION_NOT_COMPLETED);
		verifyNoInteractions(userIdentityService);
	}

	@Test
	@DisplayName("실패·취소·만료는 422 이고 계정을 연결하지 않는다 (FR-AUTH-010)")
	void rejectsFailedVerification() {
		givenPendingOf(USER_ID);
		when(portOneClient.fetch("iv_x")).thenReturn(PortOneClient.Verification.failed());

		assertThatThrownBy(() -> service.verify(USER_ID, "iv_x", REQUEST_ID))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.VERIFICATION_FAILED);
		verifyNoInteractions(userIdentityService);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"", "   "})
	@DisplayName("VERIFIED 인데 CI 가 없으면 422 다 — 빈 CI 를 저장하면 서로 다른 사람이 묶인다")
	void rejectsVerifiedWithoutCi(String missingCi) {
		givenPendingOf(USER_ID);
		when(portOneClient.fetch("iv_x")).thenReturn(
				PortOneClient.Verification.verified(missingCi, NOW));

		assertThatThrownBy(() -> service.verify(USER_ID, "iv_x", REQUEST_ID))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.VERIFICATION_FAILED);
		verifyNoInteractions(userIdentityService);
	}

	@Test
	@DisplayName("남의 식별자는 403 이 아니라 404 다 — 403 은 존재를 알려준다")
	void hidesOtherUsersVerificationAsNotFound() {
		givenPendingOf(OTHER_USER_ID);

		assertThatThrownBy(() -> service.verify(USER_ID, "iv_x", REQUEST_ID))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.VERIFICATION_NOT_FOUND);
		verifyNoInteractions(portOneClient, userIdentityService);
	}

	@Test
	@DisplayName("없거나 만료된 식별자도 404 다")
	void rejectsUnknownVerification() {
		when(pendingStore.find("iv_x")).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.verify(USER_ID, "iv_x", REQUEST_ID))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.VERIFICATION_NOT_FOUND);
		verifyNoInteractions(portOneClient, userIdentityService);
	}

	@Test
	@DisplayName("CI 보호 키가 없으면 502 다 — 보호 없이 저장하지 않는다")
	void failsWhenCiPepperMissing() {
		IdentityVerificationService withoutPepper = new IdentityVerificationService(
				portOneClient, pendingStore, userIdentityService,
				Clock.fixed(NOW, ZoneOffset.UTC), "", false);
		givenPendingOf(USER_ID);
		when(portOneClient.fetch("iv_x")).thenReturn(
				PortOneClient.Verification.verified(CI, NOW));

		assertThatThrownBy(() -> withoutPepper.verify(USER_ID, "iv_x", REQUEST_ID))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.PORTONE_UNAVAILABLE);
		verifyNoInteractions(userIdentityService);
	}

	@Test
	@DisplayName("PortOne 이 시각을 주지 않아도 인증은 성립한다")
	void fallsBackToNowWhenVerifiedAtMissing() {
		givenPendingOf(USER_ID);
		when(portOneClient.fetch("iv_x")).thenReturn(
				PortOneClient.Verification.verified(CI, null));

		VerificationOutcome outcome = service.verify(USER_ID, "iv_x", REQUEST_ID);

		assertThat(outcome.verifiedAt()).isEqualTo(NOW);
	}

	// ── 검증 결과 기록 · 재조회 · 경합 ─────────────────────────────

	/** 이 기록이 AUTH-10 이 믿을 근거다. 없으면 계정 연결은 클라이언트를 믿어야 한다 (FR-AUTH-007). */
	@Test
	@DisplayName("성공하면 기록을 VERIFIED 로 덮고 연결 유효 시간을 새로 건다")
	void recordsVerifiedStateWithFreshLinkWindow() {
		Instant verifiedAt = NOW.minusSeconds(30);
		givenPendingOf(USER_ID);
		when(portOneClient.fetch("iv_x")).thenReturn(
				PortOneClient.Verification.verified(CI, verifiedAt));
		when(userIdentityService.recordAndFindCandidate(
				anyLong(), any(), anyString(), any(), anyString()))
				.thenReturn(new VerificationOutcome.LinkCandidate(
						"usr_01JAV0", "own***@example.com", List.of("LOCAL")));

		service.verify(USER_ID, "iv_x", REQUEST_ID);

		ArgumentCaptor<PendingVerificationStore.Pending> saved =
				ArgumentCaptor.forClass(PendingVerificationStore.Pending.class);
		verify(pendingStore).save(saved.capture());
		assertThat(saved.getValue().isVerified()).isTrue();
		assertThat(saved.getValue().userId()).isEqualTo(USER_ID);
		assertThat(saved.getValue().verifiedAt()).isEqualTo(verifiedAt);
		assertThat(saved.getValue().candidateUserId()).isEqualTo("usr_01JAV0");
		// 응답의 linkExpiresAt 과 실제 만료가 같아야 한다.
		assertThat(saved.getValue().expiresAt()).isEqualTo(NOW.plusSeconds(600));
	}

	@Test
	@DisplayName("후보가 없으면 기록의 후보도 비어 있다")
	void recordsVerifiedStateWithoutCandidate() {
		givenPendingOf(USER_ID);
		when(portOneClient.fetch("iv_x")).thenReturn(
				PortOneClient.Verification.verified(CI, NOW));
		when(userIdentityService.recordAndFindCandidate(
				anyLong(), any(), anyString(), any(), anyString())).thenReturn(null);

		service.verify(USER_ID, "iv_x", REQUEST_ID);

		ArgumentCaptor<PendingVerificationStore.Pending> saved =
				ArgumentCaptor.forClass(PendingVerificationStore.Pending.class);
		verify(pendingStore).save(saved.capture());
		assertThat(saved.getValue().isVerified()).isTrue();
		assertThat(saved.getValue().candidateUserId()).isNull();
	}

	@Test
	@DisplayName("이미 VERIFIED 면 PortOne 을 다시 묻지 않고 저장된 결과를 준다")
	void replaysStoredResultWithoutCallingPortOne() {
		Instant verifiedAt = NOW.minusSeconds(120);
		Instant linkExpiresAt = NOW.plusSeconds(480);
		when(pendingStore.find("iv_x")).thenReturn(Optional.of(
				PendingVerificationStore.Pending.ready("iv_x", USER_ID, "ACCOUNT_LINK", NOW)
						.verified(verifiedAt, "usr_01JAV0", linkExpiresAt, false)));
		when(userIdentityService.candidateOf("usr_01JAV0")).thenReturn(
				new VerificationOutcome.LinkCandidate(
						"usr_01JAV0", "own***@example.com", List.of("LOCAL")));

		VerificationOutcome outcome = service.verify(USER_ID, "iv_x", REQUEST_ID);

		assertThat(outcome.status()).isEqualTo("VERIFIED");
		assertThat(outcome.verifiedAt()).isEqualTo(verifiedAt);
		assertThat(outcome.linkExpiresAt()).isEqualTo(linkExpiresAt);
		assertThat(outcome.linkCandidate().userId()).isEqualTo("usr_01JAV0");
		verifyNoInteractions(portOneClient);
		verify(userIdentityService, never()).recordAndFindCandidate(
				anyLong(), any(), anyString(), any(), anyString());
		verify(pendingStore, never()).save(any());
	}

	/** 남의 VERIFIED 기록도 404 다 — 소유자 확인이 재조회 경로보다 먼저다. */
	@Test
	@DisplayName("남의 VERIFIED 기록은 재조회할 수 없다")
	void neverReplaysOtherUsersVerifiedRecord() {
		when(pendingStore.find("iv_x")).thenReturn(Optional.of(
				PendingVerificationStore.Pending.ready("iv_x", OTHER_USER_ID, "ACCOUNT_LINK", NOW)
						.verified(NOW, "usr_01JAV0", NOW.plusSeconds(600), false)));

		assertThatThrownBy(() -> service.verify(USER_ID, "iv_x", REQUEST_ID))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.VERIFICATION_NOT_FOUND);
		verifyNoInteractions(userIdentityService);
	}

	/** SocialAuthService.createOrJoinRace 와 같은 판단. 더블클릭이 500 이면 안 된다. */
	@Test
	@DisplayName("CI 저장이 UNIQUE 에 걸리면 한 번 다시 읽는다")
	void retriesOnceWhenCiInsertRaces() {
		givenPendingOf(USER_ID);
		when(portOneClient.fetch("iv_x")).thenReturn(
				PortOneClient.Verification.verified(CI, NOW));
		VerificationOutcome.LinkCandidate candidate = new VerificationOutcome.LinkCandidate(
				"usr_01JAV0", "own***@example.com", List.of("LOCAL"));
		when(userIdentityService.recordAndFindCandidate(
				anyLong(), any(), anyString(), any(), anyString()))
				.thenThrow(new DataIntegrityViolationException("user_identity_identity_uq"))
				.thenReturn(candidate);

		VerificationOutcome outcome = service.verify(USER_ID, "iv_x", REQUEST_ID);

		assertThat(outcome.linkCandidate()).isEqualTo(candidate);
		verify(userIdentityService, times(2)).recordAndFindCandidate(
				anyLong(), any(), anyString(), any(), anyString());
	}

	@Test
	@DisplayName("두 번째 시도도 실패하면 삼키지 않는다 — UNIQUE 가 아닌 다른 위반이다")
	void doesNotSwallowSecondFailure() {
		givenPendingOf(USER_ID);
		when(portOneClient.fetch("iv_x")).thenReturn(
				PortOneClient.Verification.verified(CI, NOW));
		when(userIdentityService.recordAndFindCandidate(
				anyLong(), any(), anyString(), any(), anyString()))
				.thenThrow(new DataIntegrityViolationException("first"))
				.thenThrow(new DataIntegrityViolationException("second"));

		assertThatThrownBy(() -> service.verify(USER_ID, "iv_x", REQUEST_ID))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessage("second");
		verify(pendingStore, never()).save(any());
	}

	// ── 멱등성 내용 불일치 ──────────────────────────────────────

	/** 공통규약 §9. 기존 자원을 주면 클라이언트는 자기가 보낸 purpose 로 발급됐다고 믿는다. */
	@Test
	@DisplayName("같은 Idempotency-Key 에 다른 purpose 는 409 다")
	void rejectsSameKeyWithDifferentPurpose() {
		String existingId = "iv_01JT3K9M7XKPZ9WY2RTBCDEF";
		when(portOneClient.storeChannel()).thenReturn(STORE_CHANNEL);
		when(pendingStore.findByIdempotencyKey(USER_ID, IDEMPOTENCY_KEY))
				.thenReturn(Optional.of(existingId));
		when(pendingStore.find(existingId)).thenReturn(Optional.of(
				PendingVerificationStore.Pending.ready(
						existingId, USER_ID, "ACCOUNT_LINK", NOW.plusSeconds(300))));

		assertThatThrownBy(() -> service.start(USER_ID, IDEMPOTENCY_KEY, "IDENTITY_CONFIRM"))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED);
		verify(pendingStore, never()).save(any());
	}

	@Test
	@DisplayName("멱등성 키의 수명은 가리키는 기록과 같다")
	void idempotencyKeyLivesAsLongAsTheRecord() {
		when(portOneClient.storeChannel()).thenReturn(STORE_CHANNEL);
		when(pendingStore.findByIdempotencyKey(USER_ID, IDEMPOTENCY_KEY))
				.thenReturn(Optional.empty());

		service.start(USER_ID, IDEMPOTENCY_KEY, "ACCOUNT_LINK");

		verify(pendingStore).rememberIdempotencyKey(
				eq(USER_ID), eq(IDEMPOTENCY_KEY), anyString(), eq(NOW.plusSeconds(600)));
	}

	private void givenPendingOf(long ownerUserId) {
		when(pendingStore.find("iv_x")).thenReturn(Optional.of(
				PendingVerificationStore.Pending.ready(
						"iv_x", ownerUserId, "ACCOUNT_LINK", NOW.plusSeconds(300))));
	}

	// ── AUTH-15·16 가입 전 본인인증 ──────────────────────────────

	@Test
	@DisplayName("가입 전 발급은 사용자 없이 되고 purpose 는 SIGNUP 이다")
	void issuesSignupVerificationWithoutUser() {
		when(portOneClient.storeChannel()).thenReturn(STORE_CHANNEL);
		when(pendingStore.findByIdempotencyKey(
				PendingVerificationStore.Pending.NO_USER, IDEMPOTENCY_KEY))
				.thenReturn(Optional.empty());

		VerificationStart start = service.startForSignup(IDEMPOTENCY_KEY);

		assertThat(start.created()).isTrue();
		assertThat(start.identityVerificationId()).startsWith("iv_");
		ArgumentCaptor<PendingVerificationStore.Pending> saved =
				ArgumentCaptor.forClass(PendingVerificationStore.Pending.class);
		verify(pendingStore).save(saved.capture());
		assertThat(saved.getValue().purpose()).isEqualTo("SIGNUP");
		assertThat(saved.getValue().userId())
				.isEqualTo(PendingVerificationStore.Pending.NO_USER);
	}

	/**
	 * SIGNUP 은 공개 경로 전용이다. 로그인 상태의 AUTH-08 로 만들 수 있으면 사용자 없는
	 * 기록이 생기고, 그것으로 AUTH-10·12 가 통과할 길이 열린다.
	 */
	@Test
	@DisplayName("로그인 경로(AUTH-08)로는 SIGNUP 목적을 만들 수 없다")
	void rejectsSignupPurposeOnAuthenticatedStart() {
		assertThatThrownBy(() -> service.start(USER_ID, IDEMPOTENCY_KEY, "SIGNUP"))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.VALIDATION_ERROR);
		verifyNoInteractions(pendingStore);
	}

	@Test
	@DisplayName("가입 전 검증은 CI 행을 만들지 않고 주인만 확인해 보호값을 남긴다")
	void verifyForSignupRecordsHashWithoutCreatingRow() {
		long noUser = PendingVerificationStore.Pending.NO_USER;
		when(pendingStore.find("iv_s")).thenReturn(Optional.of(
				PendingVerificationStore.Pending.ready("iv_s", noUser, "SIGNUP", NOW.plusSeconds(300))));
		when(portOneClient.fetch("iv_s"))
				.thenReturn(new PortOneClient.Verification(true, true, CI, NOW));
		when(userIdentityService.ownerOfCi(any())).thenReturn(null);

		VerificationOutcome outcome = service.verifyForSignup("iv_s", REQUEST_ID);

		assertThat(outcome.linkCandidate()).isNull();
		// 붙일 사용자가 없다 — 행을 만들면 안 된다.
		verify(userIdentityService, never()).recordAndFindCandidate(
				anyLong(), any(), anyString(), any(), anyString());
		ArgumentCaptor<PendingVerificationStore.Pending> saved =
				ArgumentCaptor.forClass(PendingVerificationStore.Pending.class);
		verify(pendingStore).save(saved.capture());
		assertThat(saved.getValue().isVerified()).isTrue();
		assertThat(saved.getValue().ciHash()).isEqualTo(ProtectedCi.of(CI, PEPPER).value());
	}

	/**
	 * 한 사람이 같은 휴대폰으로 두 번째 테스트 계정을 만들면 CI_ALREADY_REGISTERED 로
	 * 막힌다 (FR-AUTH-009). 테스트 모드는 그 유일성만 완화한다 (OI-041).
	 */
	@Test
	@DisplayName("테스트 모드면 같은 CI 라도 가입마다 다른 보호값이 된다")
	void sharedCiTestModeSeparatesSignupsOfSameCi() {
		IdentityVerificationService testMode = new IdentityVerificationService(
				portOneClient, pendingStore, userIdentityService,
				Clock.fixed(NOW, ZoneOffset.UTC), PEPPER, true);
		long noUser = PendingVerificationStore.Pending.NO_USER;
		when(pendingStore.find(anyString())).thenAnswer(call ->
				Optional.of(PendingVerificationStore.Pending.ready(
						call.getArgument(0), noUser, "SIGNUP", NOW.plusSeconds(300))));
		when(portOneClient.fetch(anyString()))
				.thenReturn(new PortOneClient.Verification(true, true, CI, NOW));
		when(userIdentityService.ownerOfCi(any())).thenReturn(null);

		testMode.verifyForSignup("iv_first", REQUEST_ID);
		testMode.verifyForSignup("iv_second", REQUEST_ID);

		ArgumentCaptor<PendingVerificationStore.Pending> saved =
				ArgumentCaptor.forClass(PendingVerificationStore.Pending.class);
		verify(pendingStore, times(2)).save(saved.capture());
		String first = saved.getAllValues().get(0).ciHash();
		String second = saved.getAllValues().get(1).ciHash();
		assertThat(first).isNotEqualTo(second);
		// 원문 그대로도 아니다 — 보호는 그대로 걸려 있다.
		assertThat(first).isNotEqualTo(ProtectedCi.of(CI, PEPPER).value());
	}

	@Test
	@DisplayName("로그인 상태에서 받은 인증 건은 가입에 쓸 수 없다")
	void rejectsNonSignupPendingOnSignupVerify() {
		long noUser = PendingVerificationStore.Pending.NO_USER;
		when(pendingStore.find("iv_a")).thenReturn(Optional.of(
				PendingVerificationStore.Pending.ready("iv_a", noUser, "ACCOUNT_LINK", NOW.plusSeconds(300))));

		assertThatThrownBy(() -> service.verifyForSignup("iv_a", REQUEST_ID))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.VERIFICATION_NOT_FOUND);
		verifyNoInteractions(portOneClient);
	}

	@Test
	@DisplayName("가입이 쓸 CI 는 VERIFIED 인 SIGNUP 기록에서만 나온다")
	void signupCiOnlyFromVerifiedSignupPending() {
		long noUser = PendingVerificationStore.Pending.NO_USER;
		when(pendingStore.find("iv_r")).thenReturn(Optional.of(
				PendingVerificationStore.Pending.ready("iv_r", noUser, "SIGNUP", NOW.plusSeconds(300))));

		// 아직 인증을 마치지 않은 건으로 계정을 만들 수 없다.
		assertThatThrownBy(() -> service.signupVerification("iv_r"))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.VERIFICATION_NOT_COMPLETED);
	}
}
