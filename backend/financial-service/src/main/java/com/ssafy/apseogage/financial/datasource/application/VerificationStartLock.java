package com.ssafy.apseogage.financial.datasource.application;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;

/**
 * DS-07 의 <b>계좌 단위</b> 동시 시작 차단 (BE-004 Q11).
 *
 * <h2>Idempotency-Key 로는 막히지 않는다</h2>
 * 사용자가 새로고침하고 다시 누르면 키가 새로 만들어진다. 키가 다르면
 * {@link IdempotencyGuard} 는 <b>서로 다른 요청</b>으로 보고 둘 다 통과시킨다.
 * 순차 요청이면 뒤엣것이 "유효한 {@code PENDING} 복원" 경로에 걸려 안전하지만,
 * <b>동시</b>면 둘 다 조회에서 못 찾고 둘 다 {@code openAccountAuth} 를 부른다.
 *
 * <p>그 결과는 되돌릴 수 없다 — 사용자 계좌에 1원이 2건 남고 코드도 2개가 되어,
 * 어느 것을 넣어야 하는지 알 수 없게 된다. {@code openAccountAuth} 에 취소 API 가 없다
 * ({@code capability-matrix} §2.9).
 *
 * <h2>새 SPOF 가 아니다</h2>
 * DS-07 은 {@code Idempotency-Key} 가 필수라 {@link IdempotencyGuard} 를 반드시 거치고,
 * 그쪽이 이미 Redis 장애에 {@code 503} 으로 거절한다 (Q-4 확정). 여기서 같은 정책을
 * 쓰는 것은 새 의존성을 더하는 것이 아니라 이미 있는 의존성을 한 번 더 쓰는 것이다.
 *
 * <p><b>{@code AttemptQuota} 와는 정책이 다르다</b> — 그쪽은 Redis 가 죽어도 DB 집계라는
 * 더 강한 근거가 남아 요청을 막지 않는다. 여기는 Redis 말고 근거가 없다.
 *
 * <h2>TTL 은 30초다 — 코드 입력 창(10분)이 아니다</h2>
 * 락이 덮어야 하는 구간은 {@code openAccountAuth} 호출이 <b>겹치는 틈</b>뿐이다.
 * 호출이 끝나고 {@code PENDING} 행이 커밋되면 그다음부터는 복원 경로가 막아 준다.
 * TTL 을 10분으로 잡으면 <b>첫 호출이 제공자 오류로 실패했을 때 10분간 재시도가 막힌다</b> —
 * 사용자는 고칠 것이 없는데 기다려야 한다.
 *
 * <h2>왜 {@code infrastructure} 가 아니라 {@code application} 에 있는가</h2>
 * 계층으로만 보면 Redis 어댑터라 {@code infrastructure} 가 맞다. 그런데 성격이 똑같은
 * {@link IdempotencyGuard} 가 이미 {@code application} 에 있다 (BE-003). 둘을 다른 패키지로
 * 흩으면 "요청 전에 거는 Redis 기반 방어" 를 찾을 때 두 곳을 봐야 한다.
 *
 * <p>나중에 계층을 정리한다면 <b>둘을 함께</b> 옮긴다. 하나만 옮기면 지금보다 나빠진다.
 *
 * <p>빈 생성은 {@code VerificationConfig} 가 한다 — TTL 이 설정값이라 {@code @Component} 로
 * 두면 {@code Duration} 을 주입할 방법이 없다.
 *
 * <p>성공·실패와 무관하게 {@link #release} 로 즉시 푼다. 푸는 도중에 프로세스가 죽으면
 * TTL 이 정리한다. 즉 TTL 은 정상 경로의 장치가 아니라 <b>사고 정리 장치</b>다.
 */
public class VerificationStartLock {

	private static final Logger log = LoggerFactory.getLogger(VerificationStartLock.class);

	/**
	 * 내가 잡은 락만 푼다.
	 *
	 * <p>단순 {@code DEL} 을 쓰면 이런 일이 생긴다 — 내 호출이 TTL 보다 오래 걸려 락이
	 * 먼저 만료되고, 그 사이 다른 요청이 같은 키를 잡고, 내가 돌아와 <b>남의 락을 지운다.</b>
	 * 제공자 read timeout 이 60초라 TTL 30초를 넘길 수 있는 실제 경로다.
	 *
	 * <p>값 비교와 삭제를 원자적으로 하려면 서버 쪽 스크립트가 필요하다.
	 * 클라이언트에서 GET 후 DEL 하면 그 사이가 다시 비어 같은 문제가 남는다.
	 */
	private static final RedisScript<Long> RELEASE_IF_MINE = new DefaultRedisScript<>("""
			if redis.call('get', KEYS[1]) == ARGV[1] then
			  return redis.call('del', KEYS[1])
			else
			  return 0
			end
			""", Long.class);

	private final StringRedisTemplate redis;
	private final Duration ttl;

	public VerificationStartLock(StringRedisTemplate redis, Duration verificationStartLockTtl) {
		this.redis = redis;
		this.ttl = verificationStartLockTtl;
	}

	/**
	 * 이 계좌의 소유 확인 시작을 선점한다.
	 *
	 * @return 푸는 데 쓸 토큰. 반드시 {@code finally} 에서 {@link #release} 에 넘긴다
	 * @throws BusinessException {@code 409} — 같은 계좌의 시작이 이미 진행 중 /
	 *         {@code 503} — Redis 를 쓸 수 없다
	 */
	public String acquire(long businessId, String accountIdentityHash) {
		String token = UUID.randomUUID().toString();
		String key = key(businessId, accountIdentityHash);

		Boolean claimed = call(() -> redis.opsForValue().setIfAbsent(key, token, ttl));
		if (!Boolean.TRUE.equals(claimed)) {
			// 409 다. IDEMPOTENCY_KEY_REUSED 를 재사용하지 않는다 — 원인이 반대다.
			// 그쪽은 "같은 키로 다른 내용", 여기는 "다른 키로 같은 계좌" 다.
			throw new BusinessException(ErrorCode.BANK_ACCOUNT_VERIFICATION_IN_PROGRESS);
		}
		return token;
	}

	/**
	 * 선점을 푼다. <b>예외를 던지지 않는다.</b>
	 *
	 * <p>이 메서드는 {@code finally} 에서 불린다. 정리에 실패했다고 예외를 던지면 원래
	 * 실패(제공자 오류 등)를 Redis 오류가 덮어써 원인이 가려진다.
	 * {@link IdempotencyGuard#release} 와 같은 이유·같은 형태다.
	 */
	public void release(long businessId, String accountIdentityHash, String token) {
		if (token == null) {
			return;
		}
		try {
			redis.execute(RELEASE_IF_MINE, List.of(key(businessId, accountIdentityHash)), token);
		}
		catch (DataAccessException e) {
			// 최대 TTL 만큼 남는다. 그 사이 같은 계좌 재시도는 409 를 본다.
			log.warn("소유 확인 시작 락 해제 실패 — TTL({}초) 만료까지 남는다. cause={}",
					ttl.toSeconds(), e.getClass().getSimpleName());
		}
	}

	/**
	 * Redis 호출을 감싸 장애를 {@code 503} 으로 바꾼다.
	 *
	 * <p>{@link DataAccessException} 하나로 잡는다 — Spring 이 커넥션 실패·타임아웃·
	 * 직렬화 오류를 전부 이 계층으로 번역해 준다. 하위 타입을 나열하면 새 유형이
	 * 생겼을 때 조용히 {@code 500} 으로 샌다.
	 */
	private <T> T call(RedisCall<T> action) {
		try {
			return action.execute();
		}
		catch (DataAccessException e) {
			// 원인 예외를 메시지에 담지 않는다 — 호스트·포트가 응답에 드러난다.
			log.error("소유 확인 시작 락을 잡을 수 없어 요청을 거부한다. cause={}",
					e.getClass().getSimpleName());
			throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE,
					"계좌 확인 요청을 처리할 수 없습니다. 잠시 후 다시 시도해 주세요.");
		}
	}

	/**
	 * 사업장과 계좌를 모두 키에 넣는다.
	 *
	 * <p>계좌만 넣으면 서로 다른 사업장이 같은 계좌를 확인할 때 서로를 막는다 —
	 * 그리고 막혔다는 사실 자체가 "다른 사업장이 이 계좌를 쓰고 있다" 를 알려준다 (규약 §2).
	 *
	 * <p>{@code accountIdentityHash} 는 Base64URL 이라 Redis 키에 그대로 쓸 수 있고,
	 * 계좌번호 원문이 아니다 (NFR-006) — 키가 로그·모니터링에 보여도 문제없다.
	 */
	private static String key(long businessId, String accountIdentityHash) {
		return "av:start:%d:%s".formatted(businessId, accountIdentityHash);
	}

	@FunctionalInterface
	private interface RedisCall<T> {
		T execute();
	}
}
