package com.ssafy.apseogage.financial.datasource.application;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.datasource.domain.AttemptQuota;
import com.ssafy.apseogage.financial.datasource.domain.ChallengeHint;
import com.ssafy.apseogage.financial.datasource.domain.VerificationDecision;
import com.ssafy.apseogage.financial.datasource.domain.VerificationMethod;
import com.ssafy.apseogage.financial.datasource.domain.VerificationPolicy;
import com.ssafy.apseogage.financial.datasource.domain.VerificationState;
import com.ssafy.apseogage.financial.datasource.infrastructure.AccountVerificationEntity;
import com.ssafy.apseogage.financial.datasource.infrastructure.AccountVerificationRepository;
import com.ssafy.apseogage.financial.integration.domain.Direction;
import com.ssafy.apseogage.financial.integration.domain.FinancialAccountPort;
import com.ssafy.apseogage.financial.integration.domain.IntegrationException;
import com.ssafy.apseogage.financial.integration.domain.NormalizedTransaction;
import com.ssafy.apseogage.financial.integration.domain.OwnershipAuthText;
import com.ssafy.apseogage.financial.integration.domain.OwnershipVerification;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.ssafy.apseogage.financial.integration.domain.ProviderCredential;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * DS-07 계좌 소유 확인 시작.
 *
 * <h2>이 클래스는 트랜잭션을 열지 않는다</h2>
 * 열면 제공자 호출이 트랜잭션 안에 들어가고, 그 호출이 60초(read timeout)까지 걸릴 수
 * 있어 커넥션을 그만큼 붙잡는다. 더 나쁜 것은 <b>쓰기가 호출 뒤로 밀린다</b>는 점이다 —
 * 1원이 나간 뒤에 커밋하게 되므로 그 사이에 죽으면 기록이 사라진다.
 * 쓰기는 {@link VerificationStartWriter} 가 {@code REQUIRES_NEW} 로 <b>먼저</b> 커밋한다.
 *
 * <h2>순서가 계약이다</h2>
 * <pre>
 *   1. 멱등 키 선점            같은 키 재요청이면 기존 결과 200
 *   2. 제공자 목록 조회         계좌 확인 + bankName + fingerprint (읽기 전용)
 *   3. 사업장 시작 상한         429. <b>제공자 호출 전에</b> 막는다
 *   4. 계좌 단위 락            409. 같은 계좌 동시 시작 차단
 *   5. 유효한 PENDING 복원      있으면 200. 1원을 또 보내지 않는다
 *   6. PENDING 행 커밋          1원이 나가기 전에 기록
 *   7. openAccountAuth         실제 1원 입금 — 되돌릴 수 없다
 *   8. 참조값 기록 / 실패 시 행 닫기
 * </pre>
 * 3이 7보다 앞인 것이 중요하다. 부르고 나서 막으면 1원은 이미 나가 있다.
 */
@Service
public class AccountVerificationStartService {

	private static final Logger log = LoggerFactory.getLogger(AccountVerificationStartService.class);

	/** 멱등 키 네임스페이스. DS-02({@code ds-connect})·DS-04 와 섞이지 않게 한다. */
	static final String OPERATION = "av-start";

	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	/**
	 * 1원 입금이 거래내역에 나타나기를 기다리는 한도.
	 *
	 * <p>ponytail: 짧은 폴링이다. 입금 반영이 이보다 늦으면 코드 없이 응답하고 사용자가
	 * 직접 입력한다 — 응답을 더 붙잡느니 빈칸이 낫다.
	 */
	private static final int CODE_LOOKUP_ATTEMPTS = 3;
	private static final Duration CODE_LOOKUP_INTERVAL = Duration.ofMillis(700);

	private final ProviderAccountLocator locator;
	private final AccountVerificationRepository verifications;
	private final VerificationStartWriter writer;
	private final VerificationQuotaReader quota;
	private final VerificationStartLock startLock;
	private final IdempotencyGuard idempotency;
	private final VerificationPolicy policy;
	private final OwnershipAuthText authText;
	private final Clock clock;

	public AccountVerificationStartService(ProviderAccountLocator locator,
			AccountVerificationRepository verifications, VerificationStartWriter writer,
			VerificationQuotaReader quota, VerificationStartLock startLock,
			IdempotencyGuard idempotency, VerificationPolicy policy,
			OwnershipAuthText authText, Clock clock) {

		this.locator = locator;
		this.verifications = verifications;
		this.writer = writer;
		this.quota = quota;
		this.startLock = startLock;
		this.idempotency = idempotency;
		this.policy = policy;
		this.authText = authText;
		this.clock = clock;
	}

	public VerificationStartView start(StartCommand command) {
		Optional<String> existing =
				idempotency.reserve(command.businessId(), OPERATION, command.idempotencyKey());
		if (existing.isPresent()) {
			// 같은 키의 완료된 요청. 새 1원 인증을 만들지 않고 기존 것을 돌려준다.
			return reread(command, existing.get());
		}

		try {
			VerificationStartView result = execute(command);
			idempotency.complete(command.businessId(), OPERATION, command.idempotencyKey(),
					result.verificationId());
			return result;
		}
		catch (RuntimeException e) {
			// 실패한 요청의 키를 풀어 준다. 안 풀면 사용자가 원인을 고치고 다시 눌러도
			// TTL 이 끝날 때까지 409 만 돌아온다.
			idempotency.release(command.businessId(), OPERATION, command.idempotencyKey());
			throw e;
		}
	}

	private VerificationStartView execute(StartCommand command) {
		FinancialAccountPort port = locator.portFor(command.businessId(), command.provider());
		ResolvedProviderAccount account =
				locator.byExternalAccountId(command.businessId(), command.provider(), command.accountId());

		Instant now = clock.instant();
		requireStartAllowed(command.businessId(), now);

		String lockToken = startLock.acquire(command.businessId(), account.accountIdentityHash());
		try {
			Optional<AccountVerificationEntity> restorable = verifications.findRestorable(
					command.businessId(), command.userId(), command.provider().name(),
					account.accountIdentityHash(), now);
			if (restorable.isPresent()) {
				// 계약: 같은 범위의 유효한 PENDING 은 새 1원 인증을 만들지 않는다.
				return view(restorable.get(), command.provider(), account, false, null);
			}

			// Redis/member lookup can fail without any deposit. Resolve before committing PENDING.
			ProviderCredential credential = locator.credentialFor(command.businessId(), command.provider());
			AccountVerificationEntity saved = writer.start(command.businessId(), command.storeId(),
					command.userId(), command.provider().name(), command.adapterMode(), account, now);

			callProvider(command, port, credential, account, saved, now);

			// 시작을 하나 더 썼다. 캐시를 버려 다음 판정이 DB 를 다시 세게 한다.
			quota.invalidate(command.businessId());
			return view(saved, command.provider(), account, true,
					readChallengeCode(port, command, credential, account));
		}
		finally {
			startLock.release(command.businessId(), account.accountIdentityHash(), lockToken);
		}
	}

	/**
	 * 실제 1원 입금. <b>여기서부터는 되돌릴 수 없다.</b>
	 *
	 * <p>실패하면 방금 만든 행을 닫는다. 닫지 않으면 복원 후보로 남아서, 사용자가 다시
	 * 시도할 때 "이미 진행 중" 으로 그 행을 돌려받고 <b>오지 않을 입금을 기다린다.</b>
	 */
	private void callProvider(StartCommand command, FinancialAccountPort port, ProviderCredential credential,
			ResolvedProviderAccount account, AccountVerificationEntity saved, Instant now) {

		try {
			// PENDING 기록 전에 확보한 사업장 자격증명을 사용한다.
			OwnershipVerification started = port.startOwnershipVerification(
					command.businessId(),
					credential,
					account.account(),
					authText.value());

			writer.recordProviderReference(command.businessId(), saved.accountVerificationId(),
					started.externalTransactionId(), now);
		}
		catch (IntegrationException e) {
			BusinessException translated = VerificationExceptionTranslator.translate(e);
			writer.markStartFailed(command.businessId(), saved.accountVerificationId(),
					translated.errorCode().name(), now);
			throw translated;
		}
	}

	/**
	 * 방금 보낸 1원의 적요에서 인증 코드를 읽는다.
	 *
	 * <p>SSAFY 명세가 가리키는 바로 그 경로다 — {@code checkAuthCode}(ACCOUNT_AUTH_02) 설명에
	 * "계좌거래내역조회에서 인증코드를 확인할 수 있습니다" 라고 적혀 있다.
	 * {@code openAccountAuth} 응답에는 코드가 없고 {@code transactionUniqueNo} 뿐이다.
	 *
	 * <p><b>이 값은 소유를 증명하지 않는다.</b> 우리가 읽어서 채워 주는 순간, 사용자만 할 수
	 * 있는 일이 아니게 된다. 단계를 남길지 없앨지는 S15P21A308-471 에서 정한다.
	 *
	 * <p>무엇이 잘못돼도 시작을 실패시키지 않는다. 1원은 이미 나갔고, 코드가 없으면
	 * 사용자가 거래내역을 직접 보고 입력하면 된다 — 그것이 원래 절차다.
	 *
	 * <p>코드는 로그에 남기지 않는다.
	 */
	private String readChallengeCode(FinancialAccountPort port, StartCommand command,
			ProviderCredential credential, ResolvedProviderAccount account) {

		LocalDate today = LocalDate.ofInstant(clock.instant(), KST);
		for (int attempt = 1; attempt <= CODE_LOOKUP_ATTEMPTS; attempt++) {
			try {
				// 잘린 슬라이스라도 쓴다. 찾으려는 것은 방금 들어온 1원 한 건뿐이다.
				String found = port
						.fetchTransactions(command.businessId(), credential, account.account(),
								today.minusDays(1), today)
						.transactionsAllowingPartial().stream()
						.filter(t -> t.direction() == Direction.IN && t.amount() == 1L)
						.filter(t -> t.description() != null && t.description().startsWith(authText.value()))
						.max(Comparator.comparing(NormalizedTransaction::occurredAt))
						.map(t -> lastToken(t.description()))
						.filter(code -> code.matches("\\d{4}"))
						.orElse(null);
				if (found != null) {
					return found;
				}
			}
			catch (RuntimeException e) {
				log.info("인증 코드를 읽지 못했다. 사용자가 직접 입력한다. businessId={} why={}",
						command.businessId(), e.getClass().getSimpleName());
				return null;
			}
			if (attempt < CODE_LOOKUP_ATTEMPTS) {
				try {
					Thread.sleep(CODE_LOOKUP_INTERVAL.toMillis());
				}
				catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					return null;
				}
			}
		}
		log.info("인증 코드가 아직 거래내역에 없다. businessId={}", command.businessId());
		return null;
	}

	/** {@code "앞서가게 1234"} 의 마지막 조각. 구분자가 없으면 문자열 전체다. */
	private static String lastToken(String summary) {
		String[] parts = summary.trim().split("\\s+");
		return parts[parts.length - 1];
	}

	/** 사업장 시작 상한. 제공자를 부르기 <b>전에</b> 판정한다. */
	private void requireStartAllowed(long businessId, Instant now) {
		AttemptQuota current = quota.read(businessId, now);
		VerificationDecision.Outcome outcome = VerificationDecision.evaluateStart(current, policy);
		if (outcome instanceof VerificationDecision.Outcome.Reject reject) {
			log.info("소유 확인 시작을 거절했다. businessId={} step={} why={}",
					businessId, reject.step(), reject.why());
			throw new BusinessException(reject.errorCode());
		}
	}

	/**
	 * 멱등 재요청. 상태 값만 조회 시점의 실제 상태다.
	 *
	 * <p>{@code bankName} 을 위해 제공자 목록을 다시 읽는다 —
	 * {@code account_verification} 에 은행 표시명 컬럼이 없다. 읽기 전용이라 1원이
	 * 또 나가지는 않는다.
	 */
	private VerificationStartView reread(StartCommand command, String verificationId) {
		AccountVerificationEntity found = verifications
				.findByBusinessIdAndRequestedByUserIdAndPublicId(
						command.businessId(), command.userId(), verificationId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));

		ResolvedProviderAccount account = locator.byIdentityHash(
				command.businessId(), command.provider(), found.accountIdentityHash());
		return view(found, command.provider(), account, false, null);
	}

	private VerificationStartView view(AccountVerificationEntity entity, ProviderCode provider,
			ResolvedProviderAccount account, boolean created, String challengeCode) {

		return new VerificationStartView(
				entity.publicId(),
				VerificationState.valueOf(entity.verificationStatus()),
				VerificationMethod.valueOf(entity.verificationMethod()),
				account.bankName(),
				entity.accountNumberMasked(),
				ChallengeHint.of(provider, authText),
				entity.attemptsRemaining(),
				entity.expiresAt(),
				entity.createdAt(),
				created,
				challengeCode);
	}

	/**
	 * DS-07 요청.
	 *
	 * <p>직접 입력({@code bankCode + accountNumber})을 받지 않는다 — 근거는
	 * {@link ProviderAccountLocator} 클래스 주석이다. 그래서 여기 {@code accountId} 만 있다.
	 *
	 * @param accountId DS-06 에서 고른 제공자 외부 계좌 식별자
	 */
	public record StartCommand(
			long businessId,
			long userId,
			Long storeId,
			ProviderCode provider,
			String adapterMode,
			String accountId,
			String idempotencyKey) {
	}
}
