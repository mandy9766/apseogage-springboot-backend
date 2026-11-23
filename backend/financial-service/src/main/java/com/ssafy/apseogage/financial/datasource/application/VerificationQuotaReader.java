package com.ssafy.apseogage.financial.datasource.application;

import com.ssafy.apseogage.financial.datasource.domain.AttemptQuota;
import com.ssafy.apseogage.financial.datasource.domain.VerificationPolicy;
import com.ssafy.apseogage.financial.datasource.infrastructure.AccountVerificationRepository;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * 사업장 단위 카운터를 읽는다 — <b>판정은 DB, 빠른 거절은 Redis</b> (OI-017 권장안 A + C).
 *
 * <h2>Redis 가 죽어도 요청을 막지 않는다 — {@code IdempotencyGuard} 와 정책이 다르다</h2>
 * <table>
 *   <caption>두 곳의 Redis 장애 정책</caption>
 *   <tr><th></th><th>Redis 장애 시</th><th>이유</th></tr>
 *   <tr><td>{@code IdempotencyGuard}</td><td><b>503 거부</b></td>
 *       <td>멱등성이 사라지면 중복 자원이 생기고 되돌릴 수 없다. Redis 말고 근거가 없다</td></tr>
 *   <tr><td>{@code VerificationStartLock}</td><td><b>503 거부</b></td>
 *       <td>같은 이유. 1원 입금이 중복되면 되돌릴 수 없다</td></tr>
 *   <tr><td>여기</td><td><b>DB 로 폴백</b></td>
 *       <td>캐시가 비어도 DB 집계라는 <b>더 강한 근거</b>가 그대로 남는다. 제한이 풀리지 않는다</td></tr>
 * </table>
 *
 * <p>세 곳을 같은 규칙으로 맞추면 한 곳이 틀리게 된다. 여기서 503 을 주면 Redis 장애가
 * 소유 확인 전체를 멈추는데, 막아야 할 것(제한 우회)은 이미 DB 가 막고 있다.
 *
 * <h2>캐시는 판정을 대신하지 않는다</h2>
 * 값이 있으면 그대로 쓰고, 없으면 DB 에서 세어 짧은 TTL 로 넣는다. 쓰기(시작·시도)가
 * 있을 때마다 {@link #invalidate} 로 지운다. 그래서 캐시가 흡수하는 것은 <b>같은 순간의
 * 동시 요청</b>뿐이고, 그 사이에 상한을 넘을 수 있는 양은 동시성 정도로 제한된다.
 *
 * <p>창이 시간에 따라 밀리므로 캐시된 값은 금방 실제보다 <b>느슨해진다</b>(오래된 기록이
 * 창 밖으로 빠지는 것은 반영되지만, 반대로 새 기록은 무효화로 반영된다). TTL 을 짧게 두는
 * 이유가 그것이다.
 */
public class VerificationQuotaReader {

	private static final Logger log = LoggerFactory.getLogger(VerificationQuotaReader.class);

	private final AccountVerificationRepository verifications;
	private final StringRedisTemplate redis;
	private final VerificationPolicy policy;
	private final Duration cacheTtl;

	public VerificationQuotaReader(AccountVerificationRepository verifications, StringRedisTemplate redis,
			VerificationPolicy policy, Duration cacheTtl) {

		this.verifications = verifications;
		this.redis = redis;
		this.policy = policy;
		this.cacheTtl = cacheTtl;
	}

	/**
	 * 지금 시각 기준 창 안의 카운터.
	 *
	 * <p>예외를 던지지 않는다 — Redis 가 죽어도 DB 로 답한다.
	 */
	public AttemptQuota read(long businessId, Instant now) {
		AttemptQuota cached = fromCache(businessId);
		if (cached != null) {
			return cached;
		}
		AttemptQuota counted = fromDatabase(businessId, now);
		toCache(businessId, counted);
		return counted;
	}

	/**
	 * 캐시를 버린다. <b>시작·시도를 기록한 직후에 부른다.</b>
	 *
	 * <p>부르지 않으면 TTL 동안 옛 값으로 판정해서, 그 사이 들어온 시도가 상한을 넘겨도
	 * 통과한다.
	 */
	public void invalidate(long businessId) {
		try {
			redis.delete(key(businessId));
		}
		catch (DataAccessException e) {
			// TTL 이 짧아 곧 사라진다. 그때까지는 DB 보다 느슨한 값으로 판정할 수 있다.
			log.warn("소유 확인 카운터 캐시 무효화 실패 — TTL({}초)까지 옛 값이 남는다",
					cacheTtl.toSeconds());
		}
	}

	private AttemptQuota fromDatabase(long businessId, Instant now) {
		Instant windowStart = policy.businessWindowStart(now);
		return new AttemptQuota(
				verifications.sumAttemptsSince(businessId, windowStart),
				verifications.countStartsSince(businessId, windowStart));
	}

	private AttemptQuota fromCache(long businessId) {
		if (cacheTtl.isZero()) {
			return null;
		}
		try {
			String raw = redis.opsForValue().get(key(businessId));
			if (raw == null) {
				return null;
			}
			String[] parts = raw.split(":", 2);
			return new AttemptQuota(Long.parseLong(parts[0]), Long.parseLong(parts[1]));
		}
		catch (DataAccessException e) {
			// 여기가 IdempotencyGuard 와 갈리는 지점이다. 503 을 던지지 않는다.
			log.warn("소유 확인 카운터 캐시를 읽지 못해 DB 로 판정한다. cause={}",
					e.getClass().getSimpleName());
			return null;
		}
		catch (RuntimeException e) {
			// 형식이 깨진 값. 무시하고 DB 로 간다 — 캐시 때문에 요청이 실패하면 안 된다.
			log.warn("소유 확인 카운터 캐시 값이 손상됐다. DB 로 판정한다");
			return null;
		}
	}

	private void toCache(long businessId, AttemptQuota quota) {
		if (cacheTtl.isZero()) {
			return;
		}
		try {
			redis.opsForValue().set(key(businessId),
					quota.failedAttempts() + ":" + quota.starts(), cacheTtl);
		}
		catch (DataAccessException e) {
			// 캐시에 못 넣어도 판정은 이미 DB 로 끝났다. 조용히 넘어간다.
			log.debug("소유 확인 카운터 캐시 기록 실패");
		}
	}

	/** 사업장별로 나눈다. 계좌 단위가 아니다 — 이 카운터의 목적이 계좌를 가로지르는 것이다. */
	private static String key(long businessId) {
		return "av:quota:" + businessId;
	}
}
