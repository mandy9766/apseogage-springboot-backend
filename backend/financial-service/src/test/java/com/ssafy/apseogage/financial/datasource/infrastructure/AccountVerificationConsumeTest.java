package com.ssafy.apseogage.financial.datasource.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@code account_verification} 일회 소비 — <b>동시 요청에서 하나만 이긴다</b>.
 *
 * <p>DDL 의 {@code account_verification_consumption_ck} 가 불변조건을 강제한다는 것과,
 * <b>우리 코드가 진 쪽을 제대로 구분해 내는 것</b>은 다른 문제다. 제약이 막아 준다고
 * 믿고 두면 진 쪽이 예외로 터져 {@code 500} 이 되고, 사용자는 "다시 시도하세요" 대신
 * "서버 오류" 를 본다. 그래서 실제로 두 스레드를 돌려 <b>반환값으로</b> 구분되는지 본다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class AccountVerificationConsumeTest {

	private static final long BUSINESS = 3003L;
	private static final long OTHER_BUSINESS = 4004L;
	private static final long USER = 77L;
	private static final long OTHER_USER = 88L;
	private static final String HASH = "hash-account-A";
	private static final Instant NOW = Instant.parse("2026-09-01T10:00:00Z");
	private static final Instant FUTURE = Instant.parse("2026-09-01T10:05:00Z");
	private static final Instant PAST = Instant.parse("2026-09-01T09:00:00Z");

	@Autowired
	private AccountVerificationRepository verifications;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private TransactionTemplate transactionTemplate;

	private DataSourceFixtures fixtures;
	private long dataSourceId;

	@BeforeEach
	void setUp() {
		fixtures = new DataSourceFixtures(jdbc);
		fixtures.clean();
		dataSourceId = fixtures.insertDataSource(BUSINESS, "ds_bank", "BANK_ACCOUNT", "FAILED",
				"SSAFY_FINANCE", false);
	}

	// ── 동시성 ───────────────────────────────────────────────────

	@Test
	@DisplayName("같은 검증 ID 로 동시 소비 2건 → 하나만 성공하고 하나는 0 을 받는다")
	void concurrentConsumeLetsExactlyOneWin() throws Exception {
		String publicId = "av_concurrent";
		fixtures.insertVerification(BUSINESS, USER, publicId, "SSAFY_FINANCE", HASH, FUTURE);

		// 두 스레드가 같은 순간에 UPDATE 를 치도록 출발선을 맞춘다.
		// 순차 실행이면 두 번째가 usedAt IS NULL 에 걸려 어차피 0 이므로,
		// 진짜 경합을 만들지 않으면 이 테스트는 아무것도 증명하지 못한다.
		CyclicBarrier startLine = new CyclicBarrier(2);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			Callable<Integer> attempt = () -> {
				startLine.await(5, TimeUnit.SECONDS);
				return transactionTemplate.execute(status ->
						verifications.consume(BUSINESS, USER, publicId, dataSourceId, NOW));
			};

			List<Future<Integer>> results = pool.invokeAll(List.of(attempt, attempt));
			int winners = 0;
			int losers = 0;
			for (Future<Integer> result : results) {
				if (result.get(10, TimeUnit.SECONDS) == 1) {
					winners++;
				} else {
					losers++;
				}
			}

			assertThat(winners).as("정확히 하나만 소비해야 한다").isEqualTo(1);
			assertThat(losers).as("나머지는 예외가 아니라 0 을 받아야 한다 — 409 로 번역할 수 있게").isEqualTo(1);
		}
		finally {
			pool.shutdownNow();
		}

		// DB 에도 소비 기록이 한 번만 남는다.
		assertThat(fixtures.countConsumed(publicId)).isEqualTo(1);
		assertThat(fixtures.usedAtOf(publicId)).isEqualTo(NOW);
	}

	@Test
	@DisplayName("이미 소비된 검증을 다시 소비하면 0 이다")
	void secondConsumeReturnsZero() {
		String publicId = "av_twice";
		fixtures.insertVerification(BUSINESS, USER, publicId, "SSAFY_FINANCE", HASH, FUTURE);

		assertThat(consume(publicId)).isEqualTo(1);
		assertThat(consume(publicId)).isZero();
	}

	// ── 조건별 거절 ──────────────────────────────────────────────

	@Test
	@DisplayName("만료된 검증은 소비되지 않는다")
	void expiredVerificationIsNotConsumed() {
		String publicId = "av_expired";
		fixtures.insertVerification(BUSINESS, USER, publicId, "SSAFY_FINANCE", HASH, PAST);

		assertThat(consume(publicId)).isZero();
	}

	@Test
	@DisplayName("VERIFIED 가 아닌 검증은 소비되지 않는다")
	void pendingVerificationIsNotConsumed() {
		String publicId = "av_pending";
		fixtures.insertVerification(BUSINESS, USER, publicId, "SSAFY_FINANCE", HASH, FUTURE);
		jdbc.update("""
				UPDATE financial.account_verification
				   SET verification_status = 'PENDING', verified_at = NULL
				 WHERE public_id = ?
				""", publicId);

		assertThat(consume(publicId)).isZero();
	}

	@Test
	@DisplayName("타 사업장 검증은 소비되지 않는다")
	void otherBusinessVerificationIsNotConsumed() {
		String publicId = "av_other_biz";
		fixtures.insertVerification(OTHER_BUSINESS, USER, publicId, "SSAFY_FINANCE", HASH, FUTURE);

		assertThat(consume(publicId)).isZero();
	}

	@Test
	@DisplayName("타 사용자 검증은 소비되지 않는다 — 같은 사업장이어도 막는다")
	void otherUserVerificationIsNotConsumed() {
		String publicId = "av_other_user";
		fixtures.insertVerification(BUSINESS, OTHER_USER, publicId, "SSAFY_FINANCE", HASH, FUTURE);

		assertThat(consume(publicId)).isZero();
	}

	// ── 조회 ────────────────────────────────────────────────────

	@Test
	@DisplayName("조회도 businessId·userId 를 함께 건다")
	void lookupIsScopedByBusinessAndUser() {
		String publicId = "av_lookup";
		fixtures.insertVerification(BUSINESS, USER, publicId, "SSAFY_FINANCE", HASH, FUTURE);

		assertThat(verifications.findByBusinessIdAndRequestedByUserIdAndPublicId(BUSINESS, USER, publicId))
				.isPresent();
		assertThat(verifications.findByBusinessIdAndRequestedByUserIdAndPublicId(
				OTHER_BUSINESS, USER, publicId)).isEmpty();
		assertThat(verifications.findByBusinessIdAndRequestedByUserIdAndPublicId(
				BUSINESS, OTHER_USER, publicId)).isEmpty();
	}

	@Test
	@DisplayName("조회 결과에 계좌번호 원문이 없다 — 마스킹과 해시만 있다")
	void lookupExposesNoRawAccountNumber() {
		String publicId = "av_masked";
		fixtures.insertVerification(BUSINESS, USER, publicId, "SSAFY_FINANCE", HASH, FUTURE);

		AccountVerificationEntity entity = verifications
				.findByBusinessIdAndRequestedByUserIdAndPublicId(BUSINESS, USER, publicId)
				.orElseThrow();

		assertThat(entity.accountNumberMasked()).contains("*");
		assertThat(entity.accountIdentityHash()).isEqualTo(HASH);
		// 엔티티에 원문 필드 자체가 없다는 것을 구조로 확인한다.
		assertThat(AccountVerificationEntity.class.getDeclaredFields())
				.extracting(java.lang.reflect.Field::getName)
				.doesNotContain("accountNumber", "accountNo", "rawAccountNumber");
	}

	private int consume(String publicId) {
		Integer updated = transactionTemplate.execute(status ->
				verifications.consume(BUSINESS, USER, publicId, dataSourceId, NOW));
		return updated == null ? 0 : updated;
	}
}
