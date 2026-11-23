package com.ssafy.apseogage.financial.datasource.application;

import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.datasource.domain.VerificationMethod;
import com.ssafy.apseogage.financial.datasource.domain.VerificationPolicy;
import com.ssafy.apseogage.financial.datasource.infrastructure.AccountVerificationEntity;
import com.ssafy.apseogage.financial.datasource.infrastructure.AccountVerificationRepository;
import java.time.Instant;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * DS-07 발급 국면의 쓰기 — <b>1원이 나가기 전에 커밋된다</b>.
 *
 * <h2>순서가 이 클래스의 존재 이유다</h2>
 * <pre>
 *   ① {@link #start} 커밋  →  ② openAccountAuth (1원 입금)  →  ③ 참조값 기록 / 실패 기록
 * </pre>
 * ①②를 뒤집으면 1원이 나간 직후 프로세스가 죽었을 때 <b>그 사실을 아는 행이 없다.</b>
 * {@code openAccountAuth} 에 취소 API 가 없어 그 1원은 사용자 계좌에 영구히 남고,
 * 사용자는 인증코드를 넣을 리소스조차 갖지 못한다.
 *
 * <p>반대 순서의 손해는 가볍다 — 행만 남고 1원이 안 나가면 코드 입력 시한이 지나
 * 만료된다. <b>손해가 비대칭이라 안전한 쪽을 순서로 고정한다.</b>
 *
 * <p>{@link Propagation#REQUIRES_NEW} 를 쓰는 이유는 {@code VerificationAttemptRecorder} 와
 * 같다 — 나중에 호출부가 트랜잭션 안으로 들어가도 이 순서가 깨지지 않아야 한다.
 * 별도 빈인 것도 같은 이유다(같은 클래스 안에서 부르면 프록시를 거치지 않아 전파 설정이
 * 조용히 사라진다).
 */
@Component
public class VerificationStartWriter {

	private final AccountVerificationRepository verifications;
	private final VerificationPolicy policy;

	public VerificationStartWriter(AccountVerificationRepository verifications, VerificationPolicy policy) {
		this.verifications = verifications;
		this.policy = policy;
	}

	/**
	 * {@code PENDING} 검증행을 만들고 커밋한다.
	 *
	 * <p>{@code max_attempts} 를 <b>행에 박아 저장한다.</b> 정책이 나중에 바뀌어도 진행
	 * 중이던 검증의 약속(응답에 이미 내보낸 {@code attemptsRemaining})이 흔들리지 않는다.
	 *
	 * <p>{@code verification_code_hash} 를 채우지 않는다 — 인증코드는 제공자가 만들어
	 * 사용자 거래내역에만 적는다. 우리가 알면 소유 확인의 의미가 사라진다 (NFR-008).
	 */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public AccountVerificationEntity start(long businessId, Long storeId, long userId,
			String provider, String adapterMode, ResolvedProviderAccount account, Instant requestedAt) {

		return verifications.save(AccountVerificationEntity.start(
				businessId,
				storeId,
				PublicId.generate(PublicId.Prefix.ACCOUNT_VERIFICATION).value(),
				userId,
				provider,
				adapterMode,
				VerificationMethod.ONE_WON,
				account.bankCode(),
				account.account().accountNumberMasked(),
				account.accountIdentityHash(),
				policy.maxAttemptsPerVerification(),
				requestedAt,
				policy.codeEntryDeadline(requestedAt)));
	}

	/**
	 * 제공자 참조값({@code transactionUniqueNo})을 붙인다.
	 *
	 * <p>실패해도(0행) 요청 자체는 성공으로 본다. 이 값은 감사용이고 검증 흐름이 여기에
	 * 의존하지 않는다 — 의존하게 만들면 부가 정보 기록 실패가 사용자 흐름을 막는다.
	 */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void recordProviderReference(long businessId, Long id, String providerReference, Instant now) {
		verifications.recordProviderReference(businessId, id, providerReference, now);
	}

	/**
	 * 제공자 호출이 실패했다 — 시작하지 못한 검증을 닫는다.
	 *
	 * <p><b>닫지 않으면 그 행이 복원 후보로 남는다.</b> 사용자가 다시 시도하면
	 * "이미 진행 중" 으로 그 행을 돌려받고, 오지 않을 1원 입금을 코드 입력 시한 내내
	 * 기다린다.
	 */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void markStartFailed(long businessId, Long id, String reason, Instant now) {
		verifications.markStartFailed(businessId, id, reason, now);
	}
}
