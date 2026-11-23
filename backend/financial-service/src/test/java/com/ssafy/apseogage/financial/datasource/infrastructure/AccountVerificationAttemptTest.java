package com.ssafy.apseogage.financial.datasource.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * DS-08 시도 기록과 상태 전이 — <b>DDL 제약이 터져 500 이 되는 경로가 없어야 한다</b>.
 *
 * <p>{@code account_verification_attempts_ck (attempt_count <= max_attempts)} 는 마지막
 * 방어선이지, 사용자에게 보여줄 답이 아니다. 상한에 닿았을 때 제약이 터지면 사용자는
 * "인증 시도를 초과했습니다"(429) 대신 "서버 오류"(500)를 본다.
 *
 * <p>그래서 여기서 보는 것은 두 가지다 — 조건부 UPDATE 가 <b>0행</b>을 돌려주는가,
 * 그리고 그 지점에서 <b>예외가 나지 않는가</b>.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class AccountVerificationAttemptTest {

	private static final long BUSINESS = 5005L;
	private static final long OTHER_BUSINESS = 6006L;
	private static final long USER = 77L;
	private static final long OTHER_USER = 88L;
	private static final String PROVIDER = "SSAFY_FINANCE";
	private static final String HASH = "hash-account-A";

	private static final Instant REQUESTED = Instant.parse("2026-09-11T07:10:00Z");
	private static final Instant NOW = Instant.parse("2026-09-11T07:15:00Z");
	private static final Instant DEADLINE = Instant.parse("2026-09-11T07:20:00Z");
	private static final Instant PAST_DEADLINE = Instant.parse("2026-09-11T07:12:00Z");

	@Autowired
	private AccountVerificationRepository verifications;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private TransactionTemplate transactionTemplate;

	private DataSourceFixtures fixtures;

	@BeforeEach
	void setUp() {
		fixtures = new DataSourceFixtures(jdbc);
		fixtures.clean();
	}

	// ── 조건부 시도 증가 ────────────────────────────────────────

	@Test
	@DisplayName("여유가 있으면 1행을 바꾸고 카운터가 1 오른다")
	void attemptIsRecordedWhenRoomRemains() {
		String id = pending(2, 5);

		assertThat(recordAttempt(id)).isEqualTo(1);
		assertThat(fixtures.attemptCountOf(id)).isEqualTo(3);
	}

	@Test
	@DisplayName("상한에 닿으면 0행이다 — 제약 위반 예외가 아니다")
	void reachingTheCapReturnsZeroRowsInsteadOfThrowing() {
		String id = pending(5, 5);

		// 예외가 나면 GlobalExceptionHandler 가 500 을 만든다. 우리는 429 를 줘야 한다.
		assertThatCode(() -> assertThat(recordAttempt(id)).isZero())
				.doesNotThrowAnyException();
		assertThat(fixtures.attemptCountOf(id)).isEqualTo(5);
	}

	@Test
	@DisplayName("마지막 한 번은 통과하고 그다음이 0행이다 — 경계에서 한 번 덜 세지 않는다")
	void theLastAttemptStillCounts() {
		String id = pending(4, 5);

		assertThat(recordAttempt(id)).isEqualTo(1);
		assertThat(fixtures.attemptCountOf(id)).isEqualTo(5);
		assertThat(recordAttempt(id)).isZero();
	}

	@Test
	@DisplayName("만료된 PENDING 은 시도를 세지 않는다 — 만료가 상한보다 앞선 판정이다")
	void expiredVerificationRecordsNoAttempt() {
		String id = pending(0, 5, PAST_DEADLINE);

		assertThat(recordAttempt(id)).isZero();
		assertThat(fixtures.attemptCountOf(id)).isZero();
	}

	@Test
	@DisplayName("타 사업장·타 사용자의 검증은 건드리지 못한다")
	void otherTenantCannotRecordAttempt() {
		String id = pending(0, 5);

		assertThat(tx(status ->
				verifications.recordAttempt(OTHER_BUSINESS, USER, id, NOW))).isZero();
		assertThat(tx(status ->
				verifications.recordAttempt(BUSINESS, OTHER_USER, id, NOW))).isZero();
		assertThat(fixtures.attemptCountOf(id)).isZero();
	}

	@Test
	@DisplayName("동시 시도 2건 — 둘 다 세진다. 증가가 유실되지 않는다")
	void concurrentAttemptsBothCount() throws Exception {
		String id = pending(0, 5);

		// 읽고 나서 쓰는 구현이었다면 둘 다 0 을 읽고 1 을 써서 카운터가 1 이 된다.
		// 즉 2회 시도가 1회로 기록되고, 상한 5회가 실제로는 10회가 된다.
		runConcurrently(() -> transactionTemplate.execute(s -> verifications.recordAttempt(BUSINESS, USER, id, NOW)));

		assertThat(fixtures.attemptCountOf(id)).isEqualTo(2);
	}

	@Test
	@DisplayName("상한 직전 동시 시도 2건 — 하나만 통과하고 제약을 넘지 않는다")
	void concurrentAttemptsAtTheCapLetExactlyOneWin() throws Exception {
		String id = pending(4, 5);

		List<Integer> results = runConcurrently(
				() -> transactionTemplate.execute(s -> verifications.recordAttempt(BUSINESS, USER, id, NOW)));

		assertThat(results).containsExactlyInAnyOrder(1, 0);
		assertThat(fixtures.attemptCountOf(id)).isEqualTo(5);
	}

	// ── 상태 전이 ───────────────────────────────────────────────

	@Nested
	@DisplayName("상태 전이")
	class Transitions {

		@Test
		@DisplayName("검증 성공은 만료를 연결 완료 시한으로 다시 쓴다")
		void verifyingRewritesTheDeadline() {
			String id = pending(1, 5);
			Instant connectionDeadline = Instant.parse("2026-09-11T07:25:00Z");

			assertThat(tx(s ->
					verifications.markVerified(BUSINESS, USER, id, NOW, connectionDeadline))).isEqualTo(1);

			assertThat(fixtures.statusOf(id)).isEqualTo("VERIFIED");
			// 다시 쓰지 않으면 usableUntil 이 코드 입력 시한(07:20)이 되어,
			// 인증을 마치자마자 DS-02 연결이 만료로 거절된다.
			assertThat(fixtures.expiresAtOf(id)).isEqualTo(connectionDeadline);
		}

		@Test
		@DisplayName("이미 VERIFIED 면 다시 성공 처리되지 않는다 — 만료가 계속 밀리지 않는다")
		void verifyingTwiceDoesNothing() {
			String id = pending(1, 5);
			tx(s -> verifications.markVerified(
					BUSINESS, USER, id, NOW, Instant.parse("2026-09-11T07:25:00Z")));

			assertThat(tx(s -> verifications.markVerified(
					BUSINESS, USER, id, NOW, Instant.parse("2026-09-11T07:40:00Z")))).isZero();
			assertThat(fixtures.expiresAtOf(id)).isEqualTo(Instant.parse("2026-09-11T07:25:00Z"));
		}

		@Test
		@DisplayName("시도가 남아 있으면 FAILED 로 닫지 않는다")
		void exhaustedOnlyClosesWhenTheCapIsReached() {
			String id = pending(4, 5);

			assertThat(tx(s -> verifications.markAttemptsExhausted(
					BUSINESS, USER, id, "시도 초과", NOW))).isZero();
			assertThat(fixtures.statusOf(id)).isEqualTo("PENDING");
		}

		@Test
		@DisplayName("상한을 다 쓰면 FAILED 로 닫힌다")
		void exhaustedClosesAtTheCap() {
			String id = pending(5, 5);

			assertThat(tx(s -> verifications.markAttemptsExhausted(
					BUSINESS, USER, id, "시도 초과", NOW))).isEqualTo(1);
			assertThat(fixtures.statusOf(id)).isEqualTo("FAILED");
		}

		@Test
		@DisplayName("시한이 지난 PENDING 만 EXPIRED 로 닫힌다")
		void expiryClosesOnlyPastDeadlineRows() {
			String live = pending(0, 5);
			String dead = pending(0, 5, PAST_DEADLINE);

			assertThat(tx(s -> verifications.markExpired(BUSINESS, live, NOW))).isZero();
			assertThat(tx(s -> verifications.markExpired(BUSINESS, dead, NOW))).isEqualTo(1);
			assertThat(fixtures.statusOf(live)).isEqualTo("PENDING");
			assertThat(fixtures.statusOf(dead)).isEqualTo("EXPIRED");
		}

		@Test
		@DisplayName("제공자 호출 실패는 PENDING 을 FAILED 로 닫는다 — 오지 않을 1원을 기다리지 않게")
		void startFailureClosesTheRow() {
			String id = pending(0, 5);
			Long rowId = jdbc.queryForObject(
					"SELECT account_verification_id FROM financial.account_verification WHERE public_id = ?",
					Long.class, id);

			assertThat(tx(s ->
					verifications.markStartFailed(BUSINESS, rowId, "EXTERNAL_PROVIDER_UNAVAILABLE", NOW))).isEqualTo(1);
			assertThat(fixtures.statusOf(id)).isEqualTo("FAILED");
			// 사용자가 틀린 것이 아니므로 시도 횟수는 그대로다.
			assertThat(fixtures.attemptCountOf(id)).isZero();
		}
	}

	// ── 복원 대상 조회 ──────────────────────────────────────────

	@Nested
	@DisplayName("DS-07 복원 대상")
	class Restorable {

		@Test
		@DisplayName("유효한 PENDING 을 찾는다")
		void findsLivePending() {
			String id = pending(0, 5);

			assertThat(restore()).isPresent()
					.get().extracting(AccountVerificationEntity::publicId).isEqualTo(id);
		}

		@Test
		@DisplayName("제공자 참조값이 없는 행도 복원한다 — 1원 중복보다 10분 대기가 싸다")
		void findsRowsWithoutProviderReference() {
			fixtures.insertPendingVerification(BUSINESS, USER, "av_noref", PROVIDER, HASH,
					REQUESTED, DEADLINE, 0, 5, null);

			assertThat(restore()).isPresent();
		}

		@Test
		@DisplayName("만료된 PENDING 은 복원하지 않는다")
		void ignoresExpired() {
			pending(0, 5, PAST_DEADLINE);

			assertThat(restore()).isEmpty();
		}

		@Test
		@DisplayName("FAILED 로 닫힌 행은 복원하지 않는다 — 시작에 실패한 검증이다")
		void ignoresFailed() {
			String id = pending(0, 5);
			Long rowId = jdbc.queryForObject(
					"SELECT account_verification_id FROM financial.account_verification WHERE public_id = ?",
					Long.class, id);
			tx(s -> verifications.markStartFailed(BUSINESS, rowId, "provider down", NOW));

			assertThat(restore()).isEmpty();
		}

		@Test
		@DisplayName("타 사용자의 PENDING 은 보이지 않는다 — 존재 자체를 드러내지 않는다")
		void ignoresOtherUsers() {
			fixtures.insertPendingVerification(BUSINESS, OTHER_USER, "av_other", PROVIDER, HASH,
					REQUESTED, DEADLINE, 0, 5, "tx-1");

			assertThat(restore()).isEmpty();
		}

		@Test
		@DisplayName("다른 계좌의 PENDING 은 잡히지 않는다")
		void ignoresOtherAccounts() {
			fixtures.insertPendingVerification(BUSINESS, USER, "av_otheracct", PROVIDER, "hash-account-B",
					REQUESTED, DEADLINE, 0, 5, "tx-1");

			assertThat(restore()).isEmpty();
		}

		@Test
		@DisplayName("여러 건이면 가장 최근 것을 준다 — 사용자가 방금 받은 1원의 코드를 넣는다")
		void prefersTheNewest() {
			fixtures.insertPendingVerification(BUSINESS, USER, "av_old", PROVIDER, HASH,
					REQUESTED, DEADLINE, 0, 5, "tx-old");
			fixtures.insertPendingVerification(BUSINESS, USER, "av_new", PROVIDER, HASH,
					REQUESTED.plusSeconds(60), DEADLINE, 0, 5, "tx-new");

			assertThat(restore()).isPresent()
					.get().extracting(AccountVerificationEntity::publicId).isEqualTo("av_new");
		}

		private Optional<AccountVerificationEntity> restore() {
			return verifications.findRestorable(BUSINESS, USER, PROVIDER, HASH, NOW);
		}
	}

	// ── 도우미 ──────────────────────────────────────────────────

	private String pending(int attemptCount, int maxAttempts) {
		return pending(attemptCount, maxAttempts, DEADLINE);
	}

	private String pending(int attemptCount, int maxAttempts, Instant expiresAt) {
		String publicId = DataSourceFixtures.uniquePublicId("av_");
		fixtures.insertPendingVerification(BUSINESS, USER, publicId, PROVIDER, HASH,
				REQUESTED, expiresAt, attemptCount, maxAttempts, "tx-1");
		return publicId;
	}

	private int recordAttempt(String publicId) {
		return tx(status -> verifications.recordAttempt(BUSINESS, USER, publicId, NOW));
	}

	/**
	 * 트랜잭션 안에서 조건부 UPDATE 를 돌리고 <b>{@code int} 로</b> 돌려준다.
	 *
	 * <p>{@code TransactionTemplate.execute} 의 {@code Integer} 를 AssertJ 에 그대로 넘기면
	 * {@code assertThat(int)} 와 {@code assertThat(IntPredicate)} 사이에서 타입 추론이 갈린다.
	 * 언박싱 지점을 여기 하나로 모은다.
	 */
	private int tx(TransactionCallback<Integer> action) {
		Integer changed = transactionTemplate.execute(action);
		return changed == null ? -1 : changed;
	}

	/**
	 * 두 스레드를 같은 출발선에서 놓는다.
	 *
	 * <p>순차 실행이면 조건부 UPDATE 가 어차피 순서대로 도니까 아무것도 증명하지 못한다.
	 * 진짜 경합을 만들어야 "행 잠금이 순서를 세운다" 를 확인할 수 있다.
	 */
	private static List<Integer> runConcurrently(Callable<Integer> action) throws Exception {
		CyclicBarrier startLine = new CyclicBarrier(2);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			Callable<Integer> synced = () -> {
				startLine.await(5, TimeUnit.SECONDS);
				return action.call();
			};
			List<Future<Integer>> futures = pool.invokeAll(List.of(synced, synced));
			return List.of(futures.get(0).get(10, TimeUnit.SECONDS), futures.get(1).get(10, TimeUnit.SECONDS));
		}
		finally {
			pool.shutdownNow();
		}
	}
}
