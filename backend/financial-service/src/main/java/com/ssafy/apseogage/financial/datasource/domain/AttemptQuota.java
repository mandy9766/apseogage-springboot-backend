package com.ssafy.apseogage.financial.datasource.domain;

/**
 * 사업장 단위 소유 확인 카운터의 <b>한 시점 스냅샷</b> (OI-017).
 *
 * <h2>왜 사업장 단위가 따로 필요한가</h2>
 * {@code account_verification.attempt_count} 는 <b>검증행 하나</b> 단위다. 계좌를 바꿔가며
 * 시도하면 매번 새 행이 생기고 카운터도 0부터 다시 센다 — 계좌 단위 상한만으로는
 * 그 경로를 막지 못한다. 사업장 단위로 여러 행을 가로질러 세는 것이 이것이다.
 *
 * <h2>판정 근거는 DB, 캐시는 Redis (A + C)</h2>
 * 이 값은 {@code account_verification} 집계에서 나오고 Redis 는 같은 값을 <b>빠른 거절용</b>
 * 으로 들고 있을 뿐이다. Redis 가 비어도 DB 집계로 다시 막힌다.
 *
 * <p><b>{@code IdempotencyGuard} 와 정책이 다른 것은 의도다.</b> 그쪽은 Redis 장애에
 * {@code 503} 으로 거부한다 — 멱등성이 사라지면 중복 자원이 생기고, 그 손해를 되돌릴 수
 * 없기 때문이다. 시도 제한은 Redis 가 죽어도 <b>DB 라는 더 강한 근거가 그대로 남으므로</b>
 * 요청을 거부할 이유가 없다. 두 곳을 같은 규칙으로 맞추면 한쪽이 틀리게 된다.
 *
 * @param failedAttempts 창 안에서 실패로 끝난 시도 수
 * @param starts 창 안에서 시작한 소유 확인 수. 시작 자체가 실제 1원 입금을 만든다
 */
public record AttemptQuota(long failedAttempts, long starts) {

	public AttemptQuota {
		if (failedAttempts < 0 || starts < 0) {
			// 집계 쿼리가 음수를 낼 수 없다. 음수가 왔다면 계산 버그이고,
			// 그대로 두면 "상한 미만" 으로 통과해 제한이 사라진다.
			throw new IllegalArgumentException(
					"카운터는 음수가 될 수 없다: failedAttempts=%d starts=%d".formatted(failedAttempts, starts));
		}
	}

	/** 아직 아무 기록이 없는 사업장. */
	public static AttemptQuota empty() {
		return new AttemptQuota(0, 0);
	}

	/** DS-07 시작을 허용하는가. */
	public boolean startAllowed(VerificationPolicy policy) {
		return starts < policy.maxStartsPerBusiness();
	}

	/** DS-08 검증 시도를 허용하는가. */
	public boolean attemptAllowed(VerificationPolicy policy) {
		return failedAttempts < policy.maxFailedAttemptsPerBusiness();
	}
}
