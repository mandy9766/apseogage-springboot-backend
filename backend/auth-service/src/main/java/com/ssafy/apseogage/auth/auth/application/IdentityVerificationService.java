package com.ssafy.apseogage.auth.auth.application;

import com.ssafy.apseogage.auth.auth.domain.ProtectedCi;
import com.ssafy.apseogage.auth.common.api.PublicId;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import com.ssafy.apseogage.auth.common.error.ErrorResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * PortOne V2 본인인증의 시작과 서버 검증 (AUTH-08 · AUTH-09).
 *
 * <p><b>이 서비스는 계정을 연결하지 않는다.</b> "이 사람이 누구인지"를 확인하고, CI 가 같은
 * 기존 계정이 있으면 알려주기만 한다. 연결은 사용자가 동의를 담아 AUTH-10 을 부를 때만
 * 일어난다 (BR-025 · S15P21A308-428).
 *
 * <p><b>Client 가 보낸 결과를 믿지 않는다</b> (FR-AUTH-007). 상태와 CI 는 PortOne 에게
 * 직접 물어 확인한 값만 쓴다. 확인한 결과는 {@link PendingVerificationStore} 에
 * {@code VERIFIED} 로 남긴다 — AUTH-10 이 믿을 서버 측 근거가 그것이다.
 */
@Service
public class IdentityVerificationService {

	private static final Logger log = LoggerFactory.getLogger(IdentityVerificationService.class);

	/** 인증 요청·연결 절차의 유효 시간. 계약이 정한 10분이다 (AUTH-08 §2 · AUTH-09 §2). */
	static final Duration VALIDITY = Duration.ofMinutes(10);

	private static final Set<String> PURPOSES = Set.of("ACCOUNT_LINK", "IDENTITY_CONFIRM");

	/**
	 * 가입 전 본인인증 (AUTH-15·16). 로그인 전에 부르므로 사용자가 없다.
	 *
	 * <p>위 {@link #PURPOSES} 에 넣지 않는다 — 로그인 상태의 AUTH-08 이 이 purpose 를
	 * 받으면 사용자 없는 기록을 만들고, 그것으로 AUTH-10·12 가 통과할 길이 생긴다.
	 */
	static final String PURPOSE_SIGNUP = "SIGNUP";

	private final PortOneClient portOneClient;
	private final PendingVerificationStore pendingStore;
	private final UserIdentityService userIdentityService;
	private final Clock clock;
	private final String ciPepper;
	private final boolean sharedCiTestMode;

	public IdentityVerificationService(
			PortOneClient portOneClient,
			PendingVerificationStore pendingStore,
			UserIdentityService userIdentityService,
			Clock clock,
			// .env.example 이 이미 정한 CI_HASH_SECRET 을 읽는다 (application.yml 참조).
			@Value("${apseogage.auth.identity.ci-pepper:}") String ciPepper,
			@Value("${apseogage.auth.identity.shared-ci-test-mode:false}")
			boolean sharedCiTestMode) {
		this.portOneClient = portOneClient;
		this.pendingStore = pendingStore;
		this.userIdentityService = userIdentityService;
		this.clock = clock;
		this.ciPepper = ciPepper;
		this.sharedCiTestMode = sharedCiTestMode;
		if (sharedCiTestMode) {
			log.warn("shared-ci-test-mode 가 켜져 있다 — CI 유일성(FR-AUTH-009)을 강제하지 않는다. "
					+ "운영 채널로 전환할 때 반드시 끈다");
		}
	}

	/**
	 * AUTH-08. PortOne 을 부르지 않는다 — 식별자는 <b>가맹점이 만들어</b> SDK 에 넘기는
	 * 값이고, {@code storeId}·{@code channelKey} 는 설정에 있다.
	 */
	public VerificationStart start(long userId, String idempotencyKey, String purpose) {
		requireSupported(purpose);
		return issue(userId, idempotencyKey, purpose);
	}

	/**
	 * 발급 본체. {@link #requireSupported} 를 거치지 않는다 — {@code SIGNUP} 은 공개 경로만
	 * 쓸 수 있는 목적이라 {@link #PURPOSES} 에 없기 때문이다.
	 */
	private VerificationStart issue(long userId, String idempotencyKey, String purpose) {
		PortOneClient.StoreChannel storeChannel = portOneClient.storeChannel();

		Optional<PendingVerificationStore.Pending> reused =
				pendingStore.findByIdempotencyKey(userId, idempotencyKey)
						.flatMap(pendingStore::find);
		if (reused.isPresent()) {
			PendingVerificationStore.Pending pending = reused.get();
			if (!pending.purpose().equals(purpose)) {
				// 같은 키를 다른 내용에 썼다 (공통규약 §9). 기존 자원을 돌려주면 클라이언트는
				// 자기가 보낸 purpose 로 발급됐다고 믿는다.
				throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
			}
			// 같은 키의 재요청이다. 새 자원을 만들지 않는다.
			return new VerificationStart(
					pending.identityVerificationId(),
					storeChannel.storeId(),
					storeChannel.channelKey(),
					pending.expiresAt(),
					false);
		}

		String identityVerificationId =
				PublicId.generate(PublicId.Prefix.IDENTITY_VERIFICATION).value();
		Instant expiresAt = clock.instant().plus(VALIDITY);

		pendingStore.save(PendingVerificationStore.Pending.ready(
				identityVerificationId, userId, purpose, expiresAt));
		pendingStore.rememberIdempotencyKey(
				userId, idempotencyKey, identityVerificationId, expiresAt);

		return new VerificationStart(
				identityVerificationId,
				storeChannel.storeId(),
				storeChannel.channelKey(),
				expiresAt,
				true);
	}

	/**
	 * AUTH-15 가입 전 본인인증 시작. 로그인 전이라 사용자가 없다 ({@code NO_USER} 버킷).
	 *
	 * <p><b>토큰 없이 부를 수 있는 경로다.</b> 처리율 제한을 두지 않았다 — 지금은 PortOne
	 * 테스트 모드라 호출이 무료이기 때문이다. <b>운영 전환 전에 반드시 넣어야 한다.</b>
	 */
	// ponytail: 익명 공개 경로에 처리율 제한 없음. 운영(실 채널) 전환 시 IP 당 제한 필수 —
	// PortOne 본인인증은 건당 과금이라 방치하면 비용이 그대로 나간다.
	public VerificationStart startForSignup(String idempotencyKey) {
		return issue(PendingVerificationStore.Pending.NO_USER, idempotencyKey, PURPOSE_SIGNUP);
	}

	/**
	 * AUTH-16 가입 전 본인인증 검증.
	 *
	 * <p>{@link #verify} 와 다른 점은 <b>CI 행을 만들지 않는다</b>는 것이다. 붙일 사용자가
	 * 아직 없다. 대신 이 CI 의 주인이 이미 있는지만 보고, 보호값을 기록에 담아 둔다 —
	 * 가입이 성공하는 순간 {@code LocalAuthService} 가 그 값으로 행을 만든다.
	 *
	 * @return 주인이 이미 있으면 그 계정 요약이 후보로 담긴다. 화면은 "이미 가입된 계정"으로 안내한다
	 */
	public VerificationOutcome verifyForSignup(String identityVerificationId, String requestId) {
		PendingVerificationStore.Pending pending =
				requirePendingOf(PendingVerificationStore.Pending.NO_USER, identityVerificationId);
		if (!PURPOSE_SIGNUP.equals(pending.purpose())) {
			// 로그인 상태에서 받은 인증 건을 가입에 쓰려는 시도다.
			throw new BusinessException(ErrorCode.VERIFICATION_NOT_FOUND);
		}
		if (pending.isVerified()) {
			return VerificationOutcome.verified(
					identityVerificationId,
					pending.verifiedAt(),
					userIdentityService.candidateOf(pending.candidateUserId()),
					pending.expiresAt());
		}

		PortOneClient.Verification verification = portOneClient.fetch(identityVerificationId);
		if (!verification.completed()) {
			throw new BusinessException(ErrorCode.VERIFICATION_NOT_COMPLETED);
		}
		if (!verification.verified() || verification.ci() == null || verification.ci().isBlank()) {
			log.info("가입 전 본인인증이 성립하지 않았다 identityVerificationId={} verified={}",
					identityVerificationId, verification.verified());
			throw new BusinessException(ErrorCode.VERIFICATION_FAILED);
		}

		ProtectedCi ci = protect(verification.ci(), identityVerificationId);
		Instant verifiedAt = verification.verifiedAt() == null
				? clock.instant() : verification.verifiedAt();
		VerificationOutcome.LinkCandidate candidate = userIdentityService.ownerOfCi(ci);

		Instant linkExpiresAt = clock.instant().plus(VALIDITY);
		pendingStore.save(pending.verifiedForSignup(
				verifiedAt, candidate == null ? null : candidate.userId(), linkExpiresAt, ci.value()));

		return VerificationOutcome.verified(
				identityVerificationId, verifiedAt, candidate, linkExpiresAt);
	}

	/**
	 * 가입이 쓸 수 있는 검증인지 확인하고 CI 보호값을 돌려준다 (AUTH-02).
	 *
	 * <p>{@code VERIFIED} 이고 purpose 가 {@code SIGNUP} 이어야 한다 — 로그인 상태에서 받은
	 * 인증 건이나 아직 마치지 않은 건으로 계정을 만들 수 없다.
	 */
	public SignupVerification signupVerification(String identityVerificationId) {
		PendingVerificationStore.Pending pending =
				requirePendingOf(PendingVerificationStore.Pending.NO_USER, identityVerificationId);
		if (!PURPOSE_SIGNUP.equals(pending.purpose())
				|| !pending.isVerified()
				|| pending.ciHash() == null) {
			throw new BusinessException(ErrorCode.VERIFICATION_NOT_COMPLETED);
		}
		return new SignupVerification(new ProtectedCi(pending.ciHash()), pending.verifiedAt());
	}

	/**
	 * 가입이 쓸 CI. {@code ci} 는 이미 보호된 값이라 pepper 로 다시 만들지 않는다 —
	 * DB {@code identity_hash} 와 같은 값이다.
	 */
	public record SignupVerification(ProtectedCi ci, Instant verifiedAt) {
	}

	/** 한 번의 가입 전 본인인증은 한 번만 쓴다 (AUTH-10·12 와 같은 규칙). */
	public void consumeSignupVerification(String identityVerificationId) {
		pendingStore.delete(identityVerificationId);
	}

	/**
	 * AUTH-09. PortOne 에 직접 조회해 {@code VERIFIED} 와 CI 를 확인한다.
	 *
	 * <p>이미 {@code VERIFIED} 인 기록이면 PortOne 을 다시 묻지 않고 저장된 결과를 준다 —
	 * 결과는 바뀌지 않고, 재호출마다 외부를 부를 이유가 없다.
	 *
	 * @param requestId 추적용. 저장하는 CI 행에 남긴다 (NFR-024)
	 */
	public VerificationOutcome verify(
			long userId, String identityVerificationId, String requestId) {

		PendingVerificationStore.Pending pending = requirePendingOf(userId, identityVerificationId);
		if (pending.isVerified()) {
			return VerificationOutcome.verified(
					identityVerificationId,
					pending.verifiedAt(),
					userIdentityService.candidateOf(pending.candidateUserId()),
					pending.expiresAt());
		}

		PortOneClient.Verification verification = portOneClient.fetch(identityVerificationId);
		if (!verification.completed()) {
			// 사용자가 아직 인증 창을 마치지 않았다. 다시 물어보면 된다.
			throw new BusinessException(ErrorCode.VERIFICATION_NOT_COMPLETED);
		}
		if (!verification.verified() || verification.ci() == null || verification.ci().isBlank()) {
			// 실패·취소·만료, 그리고 VERIFIED 인데 CI 가 없는 경우.
			// CI 없이는 누구인지 확정할 수 없고, 빈 값을 저장하면 서로 다른 사람이 묶인다.
			log.info("본인인증이 성립하지 않았다 identityVerificationId={} verified={}",
					identityVerificationId, verification.verified());
			throw new BusinessException(ErrorCode.VERIFICATION_FAILED);
		}

		ProtectedCi ci = protect(verification.ci(), String.valueOf(userId));
		Instant verifiedAt = verification.verifiedAt() == null
				? clock.instant() : verification.verifiedAt();

		// 기록하기 전에 본다. 기록은 "이 사용자의 다른 CI" 를 새 값으로 덮어쓰므로, 그 뒤에는
		// "원래 내 CI 였는가" 를 알 수 없다. 이 값이 AUTH-12 재인증의 근거다 — 탈취한
		// 세션으로 남의 계정에 자기 CI 를 인증해 넣고 재인증을 통과하는 길을 막는다.
		boolean ownCiConfirmed = userIdentityService.isOwnCi(userId, ci);
		VerificationOutcome.LinkCandidate candidate =
				recordOrJoinRace(userId, ci, identityVerificationId, verifiedAt, requestId);

		Instant linkExpiresAt = clock.instant().plus(VALIDITY);
		pendingStore.save(pending.verified(
				verifiedAt, candidate == null ? null : candidate.userId(), linkExpiresAt,
				ownCiConfirmed));

		return VerificationOutcome.verified(
				identityVerificationId, verifiedAt, candidate, linkExpiresAt);
	}

	/**
	 * 같은 CI 로 동시에 두 요청이 들어오면 둘 다 "없음"을 보고 만들려 하고
	 * {@code UNIQUE (identity_type, identity_hash)} 가 하나를 거절한다. 거절된 쪽은
	 * <b>오류가 아니라</b> 한 번 다시 읽는다 — 그때는 결정적으로 "내 것"(더블클릭) 또는
	 * "남의 것"(연결 후보) 분기에 떨어진다. {@code SocialAuthService.createOrJoinRace}
	 * 와 같은 판단이다.
	 *
	 * <p>트랜잭션 밖에서 잡아야 한다. 안에서 잡으면 rollback-only 라 재조회가 안 된다.
	 */
	private VerificationOutcome.LinkCandidate recordOrJoinRace(
			long userId,
			ProtectedCi ci,
			String identityVerificationId,
			Instant verifiedAt,
			String requestId) {
		try {
			return userIdentityService.recordAndFindCandidate(
					userId, ci, identityVerificationId, verifiedAt, requestId);
		} catch (DataIntegrityViolationException race) {
			log.info("CI 저장 경합 — 다시 읽는다 identityVerificationId={}", identityVerificationId);
			return userIdentityService.recordAndFindCandidate(
					userId, ci, identityVerificationId, verifiedAt, requestId);
		}
	}

	/**
	 * 없는·만료된·<b>남의</b> 식별자를 하나로 합쳐 {@code 404} 다.
	 *
	 * <p>소유자가 다를 때 {@code 403} 을 주면 그 식별자가 존재한다는 것을 알려준다
	 * (공통규약 §2).
	 */
	private PendingVerificationStore.Pending requirePendingOf(
			long userId, String identityVerificationId) {
		return pendingStore.find(identityVerificationId)
				.filter(pending -> pending.userId() == userId)
				.orElseThrow(() -> new BusinessException(ErrorCode.VERIFICATION_NOT_FOUND));
	}

	/**
	 * CI 보호값을 만든다.
	 *
	 * <p>{@code scope} 는 <b>테스트 모드에서만</b> 쓰인다. 한 사람이 같은 휴대폰으로
	 * 테스트 계정을 여러 개 만들면 두 번째 가입이 {@code CI_ALREADY_REGISTERED} 에 걸리는데
	 * (FR-AUTH-009 의 정상 동작), 테스트 모드에서는 원문에 scope 를 섞어 "매 가입이 서로
	 * 다른 사람"이 되게 한다. 테스트 채널이 다른 사람에게도 같은 CI 를 주는지는 미검증이다
	 * (OI-041).
	 *
	 * <p>scope 는 경로마다 다르다 — 로그인 상태의 검증(AUTH-09·12)은 {@code userId} 라
	 * 같은 사용자의 재인증이 계속 같은 값이 되고, 가입 전 검증(AUTH-16)은
	 * {@code identityVerificationId} 라 가입할 때마다 새 값이 된다.
	 *
	 * @param scope 테스트 모드에서 CI 를 갈라낼 값. 운영 모드에서는 쓰이지 않는다
	 */
	// ponytail: 테스트 모드에서 CI 는 계정 통합 키로 동작하지 않는다 — AUTH-10 연결 후보가
	// 잡히지 않고, 플래그를 끄면 그때 만든 계정의 CI 는 재인증에 쓸 수 없다. 실채널 전환 시
	// 플래그를 끄고 테스트 계정을 버리는 것이 전제다.
	private ProtectedCi protect(String rawCi, String scope) {
		try {
			return ProtectedCi.of(
					sharedCiTestMode ? rawCi + ' ' + scope : rawCi, ciPepper);
		} catch (IllegalStateException notConfigured) {
			// pepper 가 없거나 짧다. 보호 없이 CI 를 저장하느니 기능을 멈춘다 (NFR-032).
			// 사용자가 할 수 있는 일이 없으므로 소셜 제공자 미설정과 같이 502 다.
			log.error("CI_HASH_SECRET 이 없거나 짧아 CI 를 저장할 수 없다");
			throw new BusinessException(ErrorCode.PORTONE_UNAVAILABLE);
		}
	}

	private static void requireSupported(String purpose) {
		if (purpose == null || !PURPOSES.contains(purpose)) {
			throw new BusinessException(
					ErrorCode.VALIDATION_ERROR,
					List.of(ErrorResponse.FieldError.of("purpose", "지원하지 않는 값입니다.")));
		}
	}
}
