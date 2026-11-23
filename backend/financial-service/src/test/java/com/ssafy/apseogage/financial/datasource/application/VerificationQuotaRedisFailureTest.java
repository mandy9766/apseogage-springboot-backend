package com.ssafy.apseogage.financial.datasource.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.datasource.domain.AttemptQuota;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * Redis 가 죽었을 때 <b>세 곳이 서로 다르게 행동한다</b> — 그것이 의도임을 고정한다.
 *
 * <table>
 *   <caption>같은 장애, 다른 답</caption>
 *   <tr><th>대상</th><th>답</th><th>이유</th></tr>
 *   <tr><td>{@code IdempotencyGuard}</td><td>{@code 503}</td>
 *       <td>멱등성이 사라지면 중복 자원이 생기고 되돌릴 수 없다. Redis 말고 근거가 없다</td></tr>
 *   <tr><td>{@code VerificationStartLock}</td><td>{@code 503}</td>
 *       <td>1원 입금이 중복되면 되돌릴 수 없다. 역시 Redis 말고 근거가 없다</td></tr>
 *   <tr><td>{@code VerificationQuotaReader}</td><td><b>DB 로 폴백</b></td>
 *       <td>DB 집계라는 더 강한 근거가 남는다. 막아야 할 것은 이미 막혀 있다</td></tr>
 * </table>
 *
 * <p><b>세 곳을 같은 규칙으로 맞추면 한 곳이 틀리게 된다.</b> 카운터까지 503 을 주면
 * Redis 장애가 소유 확인 전체를 멈추는데, 그렇게 막아서 얻는 것이 없다.
 * 반대로 락이 DB 로 폴백하면 막을 방법이 아예 없다.
 *
 * <p>세 대상을 <b>한 컨텍스트에서</b> 확인하는 것이 이 테스트의 핵심이다. 따로 두면
 * 나중에 한쪽 정책만 바꿔도 테스트가 통과한다.
 *
 * <h2>mock 으로 확인하지 않는다</h2>
 * 실제로 Redis 가 없을 때 Spring 이 어떤 예외를 어느 계층으로 던지는지는 우리가 상상한
 * 것과 다르고, 그 차이가 곧 <b>500 과 503 의 차이</b>다. 닿을 수 없는 포트를 주입해
 * 진짜 연결 실패를 만든다 ({@code IdempotencyGuardRedisFailureTest} 와 같은 방식).
 */
@SpringBootTest(properties = {
		// 아무도 듣지 않는 포트. localhost 라 방화벽을 기다리지 않고 즉시 거부된다.
		"spring.data.redis.host=127.0.0.1",
		"spring.data.redis.port=6399",
		"spring.data.redis.timeout=300ms",
		"spring.data.redis.connect-timeout=300ms"
})
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class VerificationQuotaRedisFailureTest {

	private static final long BUSINESS = 8801L;
	private static final long USER = 77L;
	private static final Instant NOW = Instant.parse("2026-09-11T08:00:00Z");
	private static final Instant INSIDE = Instant.parse("2026-09-11T07:30:00Z");

	@Autowired
	private VerificationQuotaReader quota;

	@Autowired
	private IdempotencyGuard guard;

	@Autowired
	private VerificationStartLock startLock;

	@Autowired
	private JdbcTemplate jdbc;

	@BeforeEach
	void setUp() {
		jdbc.execute("TRUNCATE financial.account_verification RESTART IDENTITY CASCADE");
	}

	@Test
	@DisplayName("카운터는 Redis 없이도 답한다 — DB 집계가 판정 근거다")
	void quotaFallsBackToTheDatabase() {
		insert("FAILED", 3);
		insert("FAILED", 4);

		AttemptQuota result = quota.read(BUSINESS, NOW);

		assertThat(result.starts()).isEqualTo(2);
		assertThat(result.failedAttempts()).isEqualTo(7);
	}

	@Test
	@DisplayName("카운터 읽기는 예외를 던지지 않는다 — 장애가 소유 확인 전체를 멈추지 않는다")
	void quotaNeverThrows() {
		assertThatCode(() -> quota.read(BUSINESS, NOW)).doesNotThrowAnyException();
		assertThatCode(() -> quota.invalidate(BUSINESS)).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("폴백해도 제한은 풀리지 않는다 — 상한을 넘긴 사업장은 그대로 걸린다")
	void fallbackStillEnforcesTheCap() {
		// 승인값: 사업장 실패 상한 20회.
		for (int i = 0; i < 5; i++) {
			insert("FAILED", 5);
		}

		assertThat(quota.read(BUSINESS, NOW).attemptAllowed(
				com.ssafy.apseogage.financial.datasource.domain.VerificationPolicy.defaults()))
				.as("Redis 가 죽었다고 상한이 풀리면 그 자체가 우회 경로가 된다")
				.isFalse();
	}

	@Test
	@DisplayName("같은 장애에서 멱등 키는 503 으로 거부한다 — 정책이 다른 것이 의도다")
	void idempotencyStillRejects() {
		assertThatThrownBy(() -> guard.reserve(BUSINESS, "av-start", "key-1"))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.SERVICE_UNAVAILABLE);
	}

	@Test
	@DisplayName("같은 장애에서 시작 락도 503 으로 거부한다 — 1원 중복은 되돌릴 수 없다")
	void startLockStillRejects() {
		assertThatThrownBy(() -> startLock.acquire(BUSINESS, "hash-account-A"))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.SERVICE_UNAVAILABLE);
	}

	private void insert(String status, int attemptCount) {
		jdbc.update("""
				INSERT INTO financial.account_verification (
				    business_id, public_id, requested_by_user_id, verification_status,
				    verification_method, provider, adapter_mode, account_number_masked,
				    account_identity_hash, attempt_count, max_attempts,
				    requested_at, expires_at, created_at, updated_at)
				VALUES (?, ?, ?, ?, 'ONE_WON', 'SSAFY_FINANCE', 'REAL', '110-***-****89',
				        ?, ?, 5, ?, ?, ?, ?)
				""", BUSINESS, "av_" + java.util.UUID.randomUUID().toString().replace("-", ""),
				USER, status, "hash-" + System.nanoTime(), attemptCount,
				ts(INSIDE), ts(INSIDE.plusSeconds(600)), ts(INSIDE), ts(INSIDE));
	}

	private static OffsetDateTime ts(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}
}
