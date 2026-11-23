package com.ssafy.apseogage.financial.datasource.application;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.datasource.domain.VerificationContext;
import com.ssafy.apseogage.financial.datasource.domain.VerificationDecision;
import com.ssafy.apseogage.financial.datasource.domain.VerificationPolicy;
import com.ssafy.apseogage.financial.datasource.domain.VerificationState;
import com.ssafy.apseogage.financial.datasource.infrastructure.AccountVerificationEntity;
import com.ssafy.apseogage.financial.datasource.infrastructure.AccountVerificationRepository;
import com.ssafy.apseogage.financial.integration.domain.IntegrationException;
import com.ssafy.apseogage.financial.integration.domain.OwnershipAuthText;
import com.ssafy.apseogage.financial.integration.domain.OwnershipVerificationResult;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * DS-08 계좌 소유 확인 검증.
 *
 * <h2>이 클래스는 트랜잭션을 열지 않는다 — 열면 시도 카운터가 사라진다</h2>
 * 인증값이 틀리면 {@code 422} 로 예외를 던지는데, 이 메서드가 트랜잭션 안이면 그 예외가
 * <b>{@code attempt_count} 증가까지 되돌린다.</b> 제한이 있는 것처럼 보이지만 실제로는
 * 없고, 4자리 숫자 10,000개를 다 돌리는 데 필요한 것은 반복 호출뿐이다 (OI-017).
 *
 * <p>그래서 쓰기는 전부 {@link VerificationAttemptRecorder}({@code REQUIRES_NEW})가 하고,
 * <b>제공자를 부르기 전에 커밋된다.</b> {@code VerificationAttemptRollbackTest} 가
 * 바깥 트랜잭션을 실제로 되돌려 이 성질을 고정한다.
 *
 * <h2>순서</h2>
 * <pre>
 *   1. 검증행 조회             businessId + userId + publicId — 없으면 404
 *   2. 사업장 카운터 읽기        DB 집계 (Redis 는 빠른 거절 캐시)
 *   3. 판정                    VerificationDecision — 404·410·429 / Replay / Proceed
 *   4. 시도 기록 (커밋)         제공자 호출 전. 여기가 새면 제한이 사라진다
 *   5. 제공자 계좌 목록 재조회    원문을 저장하지 않으므로 (Q3-A)
 *   6. checkAuthCode
 *   7. 성공 → VERIFIED + 만료 재기록 / 실패 → 422, 상한 도달이면 FAILED 로 닫기
 * </pre>
 * 3이 5보다 앞이라, 이미 거절될 요청은 제공자를 부르지 않는다.
 */
@Service
public class AccountVerificationConfirmService {

	private static final Logger log = LoggerFactory.getLogger(AccountVerificationConfirmService.class);

	private final ProviderAccountLocator locator;
	private final AccountVerificationRepository verifications;
	private final VerificationAttemptRecorder recorder;
	private final VerificationQuotaReader quota;
	private final VerificationPolicy policy;
	private final OwnershipAuthText authText;
	private final Clock clock;
	private final com.ssafy.apseogage.financial.datasource.infrastructure.ProviderBusinessBinding bindings;

	public AccountVerificationConfirmService(ProviderAccountLocator locator,
			AccountVerificationRepository verifications, VerificationAttemptRecorder recorder,
			VerificationQuotaReader quota, VerificationPolicy policy,
			OwnershipAuthText authText, Clock clock,
			com.ssafy.apseogage.financial.datasource.infrastructure.ProviderBusinessBinding bindings) {

		this.locator = locator;
		this.verifications = verifications;
		this.recorder = recorder;
		this.quota = quota;
		this.policy = policy;
		this.authText = authText;
		this.clock = clock;
		this.bindings = bindings;
	}

	public VerificationConfirmView confirm(ConfirmCommand command) {
		Instant now = clock.instant();
		Optional<AccountVerificationEntity> found = verifications
				.findByBusinessIdAndRequestedByUserIdAndPublicId(
						command.businessId(), command.userId(), command.verificationId());

		VerificationDecision.Outcome outcome = VerificationDecision.evaluateVerify(
				context(found, command.businessId(), now));

		if (outcome instanceof VerificationDecision.Outcome.Reject reject) {
			closeIfExpired(command, found, reject, now);
			log.info("소유 확인 검증을 거절했다. businessId={} step={} why={}",
					command.businessId(), reject.step(), reject.why());
			throw new BusinessException(reject.errorCode());
		}

		AccountVerificationEntity verification = found.orElseThrow();
		// provider 는 요청이 아니라 <b>검증행에 저장된 값</b>을 쓴다. 요청에서 받으면
		// 클라이언트가 다른 provider 를 보내 엉뚱한 Adapter 로 조회하게 만들 수 있다.
		ProviderCode provider = ProviderCode.valueOf(verification.provider());
		if (provider == ProviderCode.SSAFY_FINANCE && verification.requestedAt().isBefore(
				bindings.require(command.businessId()).createdAt())) {
			throw new BusinessException(ErrorCode.BANK_ACCOUNT_VERIFICATION_EXPIRED);
		}

		if (outcome instanceof VerificationDecision.Outcome.Replay) {
			// 이미 성공한 검증의 재요청. 시도를 차감하지 않고 checkAuthCode 도 부르지 않는다.
			return view(verification, provider);
		}

		return attempt(command, verification, provider, now);
	}

	private VerificationConfirmView attempt(ConfirmCommand command,
			AccountVerificationEntity verification, ProviderCode provider, Instant now) {

		// 제공자를 부르기 전에 커밋한다. 순서를 바꾸면 틀린 코드를 무한히 넣을 수 있다.
		if (recorder.recordAttempt(command.businessId(), command.userId(),
				command.verificationId(), now) != 1) {
			// 판정과 기록 사이에 다른 요청이 상한을 채웠거나 시한이 지났다.
			// 판정을 다시 하지 않고 더 보수적인 쪽(429)으로 답한다.
			throw new BusinessException(ErrorCode.BANK_ACCOUNT_VERIFICATION_ATTEMPTS_EXCEEDED);
		}
		quota.invalidate(command.businessId());

		ResolvedProviderAccount account = locator.byIdentityHash(
				command.businessId(), provider, verification.accountIdentityHash());

		OwnershipVerificationResult result;
		try {
			result = locator.portFor(command.businessId(), provider).confirmOwnershipVerification(
					command.businessId(),
					locator.credentialFor(command.businessId(), provider),
					account.account(),
					authText.value(),
					command.verificationCode());
		}
		catch (IntegrationException e) {
			// 제공자가 만료·기록없음으로 거절했다. 시도는 이미 세어져 있다 — 되돌리지 않는다.
			closeIfExhausted(command, now);
			BusinessException translated = VerificationExceptionTranslator.translate(e);
			if (translated.errorCode() == ErrorCode.BANK_ACCOUNT_VERIFICATION_FAILED) {
				throw mismatch(command, now);
			}
			throw translated;
		}

		if (!result.verified()) {
			closeIfExhausted(command, now);
			throw mismatch(command, now);
		}

		// 만료를 연결 완료 시한으로 다시 쓴다. 안 하면 인증을 마치자마자 DS-02 가 410 이다.
		Instant usableUntil = policy.connectionDeadline(now);
		recorder.markVerified(command.businessId(), command.userId(), command.verificationId(),
				now, usableUntil);

		return new VerificationConfirmView(verification.publicId(), VerificationState.VERIFIED,
				account.bankName(), verification.accountNumberMasked(), now, usableUntil);
	}

	/**
	 * 인증값 불일치 — 남은 횟수만 알려준다.
	 *
	 * <p>기대 인증값은 어디에도 싣지 않는다 (ds.md DS-08 §3). 애초에 우리가 그 값을
	 * 알지도 못한다 — 제공자가 만들어 사용자 거래내역에만 적는다.
	 */
	private BusinessException mismatch(ConfirmCommand command, Instant now) {
		int remaining = verifications
				.findByBusinessIdAndRequestedByUserIdAndPublicId(
						command.businessId(), command.userId(), command.verificationId())
				.map(AccountVerificationEntity::attemptsRemaining)
				.orElse(0);

		return new BusinessException(ErrorCode.BANK_ACCOUNT_VERIFICATION_FAILED,
				"인증번호가 일치하지 않습니다. %d회 더 시도할 수 있습니다.".formatted(remaining),
				java.util.List.of(com.ssafy.apseogage.financial.common.error.ErrorResponse.FieldError.of(
						"attemptsRemaining", Integer.toString(remaining))));
	}

	/** 상한을 다 썼으면 행을 닫는다. 남아 있으면 아무것도 하지 않는다 (UPDATE 가 조건부다). */
	private void closeIfExhausted(ConfirmCommand command, Instant now) {
		recorder.markAttemptsExhausted(command.businessId(), command.userId(),
				command.verificationId(), "시도 횟수 초과", now);
	}

	/**
	 * 만료로 거절한 경우 {@code PENDING} 행을 {@code EXPIRED} 로 닫는다.
	 *
	 * <p>닫지 않으면 그 행이 DS-07 의 복원 후보로 남아, 사용자가 다시 시작해도 이미 지난
	 * 검증을 돌려받는다. 판정 함수는 아무것도 쓰지 않으므로 여기서 닫는다.
	 */
	private void closeIfExpired(ConfirmCommand command, Optional<AccountVerificationEntity> found,
			VerificationDecision.Outcome.Reject reject, Instant now) {

		boolean expiredPending = reject.errorCode() == ErrorCode.BANK_ACCOUNT_VERIFICATION_EXPIRED
				&& found.isPresent()
				&& VerificationState.PENDING.name().equals(found.get().verificationStatus());
		if (expiredPending) {
			recorder.markExpired(command.businessId(), command.verificationId(), now);
		}
	}

	private VerificationContext context(Optional<AccountVerificationEntity> found,
			long businessId, Instant now) {

		return found
				.map(v -> new VerificationContext(true,
						VerificationState.valueOf(v.verificationStatus()),
						v.expiresAt(), v.attemptCount(), v.maxAttempts(),
						quota.read(businessId, now), policy, now))
				// 없는 검증에는 카운터를 읽지 않는다 — 존재하지 않는 자원 때문에 DB 를
				// 한 번 더 때릴 이유가 없고, 1단계에서 어차피 404 로 끝난다.
				.orElseGet(() -> new VerificationContext(false, null, null, 0, 1,
						com.ssafy.apseogage.financial.datasource.domain.AttemptQuota.empty(), policy, now));
	}

	private VerificationConfirmView view(AccountVerificationEntity verification, ProviderCode provider) {
		ResolvedProviderAccount account = locator.byIdentityHash(
				verification.businessId(), provider, verification.accountIdentityHash());

		return new VerificationConfirmView(
				verification.publicId(),
				VerificationState.valueOf(verification.verificationStatus()),
				account.bankName(),
				verification.accountNumberMasked(),
				verification.verifiedAt(),
				verification.expiresAt());
	}

	/**
	 * DS-08 요청.
	 *
	 * <p><b>{@code provider} 를 받지 않는다.</b> 검증행에 이미 저장돼 있고, 요청에서 받으면
	 * 클라이언트가 다른 provider 를 보내 엉뚱한 Adapter 로 계좌를 조회하게 만들 수 있다.
	 * 계약({@code ds.md} DS-08)도 본문에 {@code verificationCode} 하나만 정의한다.
	 */
	public record ConfirmCommand(
			long businessId,
			long userId,
			String verificationId,
			String verificationCode) {
	}
}
