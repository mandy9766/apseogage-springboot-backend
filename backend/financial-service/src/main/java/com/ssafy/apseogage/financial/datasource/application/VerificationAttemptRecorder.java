package com.ssafy.apseogage.financial.datasource.application;

import com.ssafy.apseogage.financial.datasource.infrastructure.AccountVerificationRepository;
import java.time.Instant;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * DS-08 검증 국면의 쓰기 — <b>바깥 트랜잭션과 생사를 같이하지 않는다</b>.
 *
 * <h2>OI-017 이 "조용히 새기 쉽다" 고 지목한 곳</h2>
 * 인증 실패를 예외로 던져 트랜잭션을 되돌리면 {@code attempt_count} 증가도 함께 사라진다.
 * 그러면 <b>틀린 코드를 무한히 시도할 수 있다</b> — 제한이 있는 것처럼 보이지만 실제로는
 * 없다. 4자리 숫자 10,000개를 다 돌리는 데 필요한 것은 반복 호출뿐이다.
 *
 * <p>그래서 이 빈의 모든 메서드가 {@link Propagation#REQUIRES_NEW} 다. 바깥이 무엇을 하든
 * 여기서 쓴 것은 <b>돌아오기 전에 커밋된다.</b> 호출부는 이 메서드가 끝난 <b>뒤에</b>
 * 제공자를 부른다.
 *
 * <h2>왜 별도 빈인가 — 같은 클래스 안의 메서드로 두면 동작하지 않는다</h2>
 * Spring 의 트랜잭션은 프록시로 건다. 같은 클래스 안에서 부르면 프록시를 거치지 않아
 * {@code @Transactional} 이 <b>통째로 무시된다.</b> BE-003 에서 실제로 겪은 일이고
 * ({@code DataSourceCreator} 클래스 주석), 그때는 {@code No active transaction} 예외로
 * 드러났지만 여기서는 <b>아무 예외 없이 전파 설정만 사라진다</b> — 훨씬 조용하다.
 *
 * <p>{@code VerificationAttemptRollbackTest} 가 바깥 트랜잭션을 실제로 되돌려
 * 이 성질을 고정한다. 프록시가 빠지면 그 테스트가 깨진다.
 */
@Component
public class VerificationAttemptRecorder {

	private final AccountVerificationRepository verifications;

	public VerificationAttemptRecorder(AccountVerificationRepository verifications) {
		this.verifications = verifications;
	}

	/**
	 * 시도 1회를 기록한다. <b>제공자를 부르기 전에</b> 부른다.
	 *
	 * @return 기록했으면 1. 상한에 닿았거나 만료돼 기록하지 못했으면 0 — 호출부가
	 *         {@code 429}·{@code 410} 으로 번역한다. 예외가 아니다
	 */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public int recordAttempt(long businessId, long userId, String publicId, Instant now) {
		return verifications.recordAttempt(businessId, userId, publicId, now);
	}

	/**
	 * 검증 성공. 만료를 연결 완료 시한으로 다시 쓴다.
	 *
	 * @return 전이했으면 1. 0 이면 그 사이 다른 요청이 먼저 끝낸 것이다
	 */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public int markVerified(long businessId, long userId, String publicId,
			Instant verifiedAt, Instant connectionDeadline) {

		return verifications.markVerified(businessId, userId, publicId, verifiedAt, connectionDeadline);
	}

	/**
	 * 상한을 다 쓴 검증을 닫는다.
	 *
	 * <p>닫지 않아도 다음 요청이 상한 검사에 걸려 {@code 429} 를 받지만, 닫아 두면
	 * 상태만 보고도 "이 검증은 끝났다" 를 알 수 있다 — 운영에서 원인을 가려낼 때 쓴다.
	 */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public int markAttemptsExhausted(long businessId, long userId, String publicId,
			String reason, Instant now) {

		return verifications.markAttemptsExhausted(businessId, userId, publicId, reason, now);
	}

	/**
	 * 시한이 지난 {@code PENDING} 을 닫는다.
	 *
	 * <p>별도 스윕 배치를 두지 않고 <b>그 검증을 다시 만졌을 때</b> 닫는다. 만료 판정
	 * 자체는 {@code expiresAt} 비교로 이미 정확하므로, 닫는 것은 복원 후보에서 빼기
	 * 위한 정리다.
	 */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public int markExpired(long businessId, String publicId, Instant now) {
		return verifications.markExpired(businessId, publicId, now);
	}
}
