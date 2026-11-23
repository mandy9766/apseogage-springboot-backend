package com.ssafy.apseogage.financial.datasource.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * {@link VerificationStartLock} — 같은 계좌의 DS-07 동시 시작을 막는다 (BE-004 Q11).
 *
 * <p>막지 못하면 사용자 계좌에 1원이 2건 남고 <b>되돌릴 수단이 없다.</b>
 * {@code openAccountAuth} 에 취소 API 가 없다.
 *
 * <p>인메모리 대체품을 쓰지 않는다 — 확인하려는 것이 {@code SET NX} 의 원자성과 TTL
 * 만료라서, 그 둘이 미묘하게 다른 구현으로 검증하면 의미가 없다
 * ({@code RedisTestSupport} 의 같은 이유).
 *
 * <p>DB 를 쓰지 않지만 {@link PostgresTestSupport} 를 함께 붙인다 —
 * {@code @SpringBootTest} 가 JPA·Flyway 를 초기화하려 하기 때문이다
 * ({@code RedisSemanticsTest} 와 같은 이유).
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class VerificationStartLockTest {

	private static final long BUSINESS = 4101L;
	private static final long OTHER_BUSINESS = 4102L;
	private static final String HASH = "hash-account-A";
	private static final String OTHER_HASH = "hash-account-B";

	@Autowired
	private StringRedisTemplate redis;

	private VerificationStartLock lock;

	@BeforeEach
	void setUp() {
		redis.getConnectionFactory().getConnection().serverCommands().flushAll();
		lock = new VerificationStartLock(redis, Duration.ofSeconds(30));
	}

	@Test
	@DisplayName("같은 계좌를 동시에 시작하면 두 번째가 409 다")
	void secondStartOnTheSameAccountIsRejected() {
		lock.acquire(BUSINESS, HASH);

		assertThatThrownBy(() -> lock.acquire(BUSINESS, HASH))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.BANK_ACCOUNT_VERIFICATION_IN_PROGRESS);
	}

	@Test
	@DisplayName("IDEMPOTENCY_KEY_REUSED 를 재사용하지 않는다 — 원인이 반대다")
	void doesNotReuseTheIdempotencyCode() {
		lock.acquire(BUSINESS, HASH);

		assertThatThrownBy(() -> lock.acquire(BUSINESS, HASH))
				.extracting(e -> ((BusinessException) e).errorCode())
				.isNotEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED);
	}

	@Test
	@DisplayName("다른 계좌는 서로 막지 않는다 — 복수 계좌를 동시에 연결할 수 있어야 한다")
	void differentAccountsDoNotBlockEachOther() {
		lock.acquire(BUSINESS, HASH);

		assertThat(lock.acquire(BUSINESS, OTHER_HASH)).isNotBlank();
	}

	@Test
	@DisplayName("다른 사업장은 서로 막지 않는다 — 막히면 그 자체가 남의 계좌 사용을 알려준다")
	void differentBusinessesDoNotBlockEachOther() {
		lock.acquire(BUSINESS, HASH);

		assertThat(lock.acquire(OTHER_BUSINESS, HASH)).isNotBlank();
	}

	@Test
	@DisplayName("풀고 나면 즉시 다시 잡을 수 있다 — 제공자 오류 뒤 재시도가 TTL 만큼 막히면 안 된다")
	void releasingAllowsAnImmediateRetry() {
		String token = lock.acquire(BUSINESS, HASH);
		lock.release(BUSINESS, HASH, token);

		assertThat(lock.acquire(BUSINESS, HASH)).isNotBlank();
	}

	@Test
	@DisplayName("남의 락은 풀지 못한다 — TTL 만료 뒤 돌아온 늦은 요청이 남의 것을 지우면 안 된다")
	void releaseOnlyRemovesYourOwnLock() {
		// 시나리오: A 가 잡았는데 호출이 TTL 보다 오래 걸려 락이 만료되고, B 가 같은 키를
		// 새로 잡는다. 그 뒤 A 가 돌아와 release 를 부른다. 단순 DEL 이면 B 의 락이 지워지고
		// 세 번째 요청이 통과해 1원이 또 나간다.
		String staleToken = "token-of-a-request-that-already-expired";
		String liveToken = lock.acquire(BUSINESS, HASH);

		lock.release(BUSINESS, HASH, staleToken);

		assertThatThrownBy(() -> lock.acquire(BUSINESS, HASH))
				.isInstanceOf(BusinessException.class);
		// 진짜 주인은 여전히 풀 수 있다.
		lock.release(BUSINESS, HASH, liveToken);
		assertThat(lock.acquire(BUSINESS, HASH)).isNotBlank();
	}

	@Test
	@DisplayName("토큰이 null 이면 아무것도 하지 않는다 — acquire 가 실패한 finally 경로")
	void releaseWithNullTokenIsANoop() {
		String token = lock.acquire(BUSINESS, HASH);

		lock.release(BUSINESS, HASH, null);

		assertThatThrownBy(() -> lock.acquire(BUSINESS, HASH)).isInstanceOf(BusinessException.class);
		lock.release(BUSINESS, HASH, token);
	}

	@Test
	@DisplayName("TTL 이 지나면 스스로 풀린다 — 해제 전에 죽어도 계좌가 영구히 잠기지 않는다")
	void ttlReleasesAStrandedLock() throws Exception {
		VerificationStartLock shortLived = new VerificationStartLock(redis, Duration.ofMillis(300));
		shortLived.acquire(BUSINESS, HASH);

		// release 를 부르지 않는다 — 프로세스가 죽은 상황을 흉내낸다.
		Thread.sleep(600);

		assertThat(shortLived.acquire(BUSINESS, HASH)).isNotBlank();
	}

	@Test
	@DisplayName("키에 계좌번호 원문이 들어가지 않는다 (NFR-006)")
	void keyCarriesNoRawAccountNumber() {
		lock.acquire(BUSINESS, HASH);

		assertThat(redis.keys("av:start:*"))
				.singleElement()
				.satisfies(key -> {
					assertThat(key).contains(HASH);
					assertThat(key).startsWith("av:start:" + BUSINESS + ":");
				});
	}
}
