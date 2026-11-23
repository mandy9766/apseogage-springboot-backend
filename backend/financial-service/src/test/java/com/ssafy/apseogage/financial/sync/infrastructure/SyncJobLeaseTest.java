package com.ssafy.apseogage.financial.sync.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.common.api.PublicId;
import com.ssafy.apseogage.financial.sync.domain.CollectionRange;
import com.ssafy.apseogage.financial.sync.domain.OperationScope;
import com.ssafy.apseogage.financial.sync.domain.SyncJobStatus;
import com.ssafy.apseogage.financial.sync.domain.SyncRequestHash;
import com.ssafy.apseogage.financial.sync.domain.SyncTrigger;
import com.ssafy.apseogage.financial.sync.domain.SyncType;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 워커 선점·리스 회수를 <b>DB 가 심판한다</b>는 것을 확인한다.
 *
 * <p>여기서 보는 것은 전부 {@code WHERE} 절의 성질이다. 워커 코드가 옳게 호출한다는 가정이
 * 아니라, <b>잘못 호출해도 DB 가 막는지</b>를 본다 — 그게 이 설계의 요점이다.
 *
 * <p>제공자 어댑터를 타지 않는다. 선점·회수는 외부 호출과 무관하고, 어댑터를 끼우면
 * 검증하려는 경합이 아니라 Mock 동작을 보게 된다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class})
class SyncJobLeaseTest {

	private static final long BUSINESS = 9100L;

	@Autowired
	private SyncJobWriteRepository jobs;

	@Autowired
	private TransactionTemplate transaction;

	@Autowired
	private JdbcTemplate jdbc;

	private long dataSourceId;

	@BeforeEach
	void setUp() {
		jdbc.update("DELETE FROM financial.sync_job WHERE business_id = ?", BUSINESS);
		jdbc.update("DELETE FROM financial.data_source WHERE business_id = ?", BUSINESS);
		dataSourceId = insertDataSource();
	}

	// ─────────────────────────────────────────────────────────
	// 동시 선점
	// ─────────────────────────────────────────────────────────

	@Test
	@DisplayName("같은 Job 을 둘이 동시에 잡으면 하나만 성공한다")
	void onlyOneWorkerClaimsTheSameJob() throws Exception {
		String jobId = insertQueued(dataSourceId);
		Instant now = Instant.now();

		List<Integer> results = inParallel(
				() -> claim(jobId, "worker-A", now),
				() -> claim(jobId, "worker-B", now));

		assertThat(results).as("둘 다 1 이면 두 워커가 같은 Job 을 수집한다")
				.containsExactlyInAnyOrder(1, 0);
	}

	@Test
	@DisplayName("같은 소스의 다른 Job 을 동시에 잡으면 하나만 RUNNING 이 된다")
	void onlyOneRunningPerSource() throws Exception {
		String first = insertQueued(dataSourceId);
		String second = insertQueued(dataSourceId);
		Instant now = Instant.now();

		// NOT EXISTS 는 둘 다 통과할 수 있다. 최종 심판은 부분 UNIQUE 이고,
		// 진 쪽은 제약 위반을 받는다 — 호출자는 그것을 "선점 실패" 로 다룬다.
		List<Integer> results = inParallel(
				() -> claimAllowingConstraintViolation(first, "worker-A", now),
				() -> claimAllowingConstraintViolation(second, "worker-B", now));

		assertThat(results).containsExactlyInAnyOrder(1, 0);
		assertThat(runningCount(dataSourceId)).isEqualTo(1);
	}

	// ─────────────────────────────────────────────────────────
	// 리스 만료 회수
	// ─────────────────────────────────────────────────────────

	@Test
	@DisplayName("회수하면 attempt_no 가 보존되고, 다음 선점이 올린다")
	void recoveryPreservesAttemptAndNextClaimRaisesIt() {
		String jobId = insertQueued(dataSourceId);
		Instant now = Instant.now();

		assertThat(claim(jobId, "worker-A", now)).isEqualTo(1);
		assertThat(attemptNo(jobId)).as("선점이 attempt 를 올린다").isEqualTo(1);

		expireLease(jobId);
		int requeued = transaction.execute(status ->
				jobs.requeueExpired(jobId, 1, Instant.now()));

		assertThat(requeued).isEqualTo(1);
		assertThat(attemptNo(jobId)).as("회수는 attempt 를 올리지 않는다 — 다음 선점이 올린다")
				.isEqualTo(1);
		assertThat(status(jobId)).isEqualTo("QUEUED");

		assertThat(claim(jobId, "worker-B", Instant.now())).isEqualTo(1);
		assertThat(attemptNo(jobId)).isEqualTo(2);
	}

	@Test
	@DisplayName("회수 뒤 돌아온 옛 워커의 쓰기는 전부 거부된다")
	void lateWritesFromTheDeadWorkerAreRejected() {
		String jobId = insertQueued(dataSourceId);
		claim(jobId, "worker-A", Instant.now());
		expireLease(jobId);
		transaction.execute(status -> jobs.requeueExpired(jobId, 1, Instant.now()));
		claim(jobId, "worker-B", Instant.now());

		Instant now = Instant.now();
		// worker-A 는 자기가 attempt 1 이라고 믿고 있다. 셋 다 0 이어야 한다.
		int heartbeat = transaction.execute(status ->
				jobs.heartbeat(jobId, "worker-A", 1, now.plusSeconds(60), now));
		int progress = transaction.execute(status ->
				jobs.updateProgress(jobId, "worker-A", 1, null, "{}", 10, null, now));
		int completed = transaction.execute(status ->
				jobs.completeSuccess(jobId, "worker-A", 1, "{}", 10, 10, 0, 0, now));

		assertThat(heartbeat).as("heartbeat").isZero();
		assertThat(progress).as("진행률").isZero();
		assertThat(completed).as("완료").isZero();

		assertThat(status(jobId)).as("옛 워커가 완료시키지 못했다").isEqualTo("RUNNING");
	}

	@Test
	@DisplayName("부분 수집 상태로 회수되면 stage_progress 가 지워진다 — 재개 지점은 없다")
	void recoveryClearsStageProgressBecauseThereIsNoResumePoint() {
		String jobId = insertQueued(dataSourceId);
		claim(jobId, "worker-A", Instant.now());

		Instant now = Instant.now();
		transaction.execute(status -> jobs.updateProgress(jobId, "worker-A", 1, null,
				"{\"stage\":\"ACCOUNT_FETCH\",\"slices\":[]}", 120, null, now));
		assertThat(stageProgress(jobId)).as("진행 기록이 남아 있다").isNotNull();

		expireLease(jobId);
		transaction.execute(status -> jobs.requeueExpired(jobId, 1, Instant.now()));

		// 죽은 워커의 기록을 남겨두면 다음 시도가 시작되기 전까지 그것이 현재 상태로 보인다.
		// 재개하지 않기로 했으므로 지우는 것이 맞다 (2단계 결정).
		assertThat(stageProgress(jobId)).isNull();
	}

	@Test
	@DisplayName("시도를 다 쓴 만료 lease 는 되살아나지 않고 실패로 확정된다")
	void exhaustedAttemptsFailInsteadOfRequeue() {
		String jobId = insertQueued(dataSourceId);
		jdbc.update("UPDATE financial.sync_job SET attempt_no = max_retries, status = 'RUNNING',"
				+ " lease_expires_at = now() - interval '1 minute' WHERE public_id = ?", jobId);
		int attempt = attemptNo(jobId);

		int requeued = transaction.execute(status ->
				jobs.requeueExpired(jobId, attempt, Instant.now()));
		int failed = transaction.execute(status -> jobs.failExpiredExhausted(jobId, attempt,
				"SYNC_LEASE_EXPIRED", "반복 중단", Instant.now()));

		assertThat(requeued).as("상한에 닿았으면 재큐되지 않는다").isZero();
		assertThat(failed).isEqualTo(1);
		assertThat(status(jobId)).isEqualTo("FAILED");
	}

	@Test
	@DisplayName("종료된 Job 은 회수 대상에 들어오지 않는다")
	void terminatedJobsAreNeverRecovered() {
		String jobId = insertQueued(dataSourceId);
		claim(jobId, "worker-A", Instant.now());
		transaction.execute(status -> jobs.completeFailure(jobId, "worker-A", 1, null,
				"EXTERNAL_AUTH_FAILED", "재연결 필요", Instant.now()));

		// 종료 경로가 lease_expires_at 을 null 로 만든다. 상태 조건과 NULL 비교가 각각 막는다.
		assertThat(jdbc.queryForObject(
				"SELECT lease_expires_at FROM financial.sync_job WHERE public_id = ?",
				Instant.class, jobId)).isNull();
		assertThat(jobs.findExpiredLeases(Instant.now().plus(Duration.ofDays(1)),
				org.springframework.data.domain.Limit.of(50)))
				.noneMatch(job -> job.publicId().equals(jobId));
	}

	// ─────────────────────────────────────────────────────────
	// 스윕 순서
	// ─────────────────────────────────────────────────────────

	@Test
	@DisplayName("스윕 목록은 가장 오래 기다린 Job 의 소스 순이다 — 기아를 막는다")
	void sweepOrdersByOldestWaitingJob() {
		long older = insertDataSource();
		long newer = insertDataSource();
		insertQueuedAt(newer, Instant.now().minusSeconds(10));
		insertQueuedAt(older, Instant.now().minusSeconds(600));

		assertThat(jobs.findDataSourceIdsWithQueued(org.springframework.data.domain.Limit.of(50)))
				.startsWith(older);
	}

	// ─────────────────────────────────────────────────────────
	// 보조
	// ─────────────────────────────────────────────────────────

	private int claim(String jobId, String workerId, Instant now) {
		return transaction.execute(status ->
				jobs.claimForRun(jobId, workerId, now.plusSeconds(300), now));
	}

	/** 부분 UNIQUE 에 걸린 쪽은 제약 위반을 받는다 — 그것이 "선점 실패" 다. */
	private int claimAllowingConstraintViolation(String jobId, String workerId, Instant now) {
		try {
			return claim(jobId, workerId, now);
		} catch (DataIntegrityViolationException lost) {
			return 0;
		}
	}

	private List<Integer> inParallel(Callable<Integer> first, Callable<Integer> second)
			throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			Future<Integer> a = pool.submit(first);
			Future<Integer> b = pool.submit(second);
			return List.of(a.get(), b.get());
		} finally {
			pool.shutdownNow();
		}
	}

	private long insertDataSource() {
		String publicId = PublicId.generate(PublicId.Prefix.DATA_SOURCE).value();
		jdbc.update("""
				INSERT INTO financial.data_source
				  (business_id, source_type, connection_status, is_mock, public_id,
				   provides_item_level_sales, provider, created_at, updated_at)
				VALUES (?, 'BANK_ACCOUNT', 'CONNECTED', true, ?, false, 'MOCK', now(), now())
				""", BUSINESS, publicId);
		return jdbc.queryForObject(
				"SELECT data_source_id FROM financial.data_source WHERE public_id = ?",
				Long.class, publicId);
	}

	private String insertQueued(long sourceId) {
		return insertQueuedAt(sourceId, Instant.now());
	}

	private String insertQueuedAt(long sourceId, Instant requestedAt) {
		SyncJobWriteEntity job = SyncJobWriteEntity.queued(
				PublicId.generate(PublicId.Prefix.JOB).value(), BUSINESS, sourceId, null,
				SyncType.INITIAL, SyncTrigger.USER,
				new OperationScope("INITIAL_SYNC:ds_" + sourceId),
				UUID.randomUUID().toString(),
				SyncRequestHash.of(SyncType.INITIAL,
						List.of(PublicId.generate(PublicId.Prefix.DATA_SOURCE))),
				"req-" + UUID.randomUUID(),
				CollectionRange.initial(LocalDate.now()), requestedAt);
		return transaction.execute(status -> jobs.save(job)).publicId();
	}

	private void expireLease(String jobId) {
		jdbc.update("UPDATE financial.sync_job SET lease_expires_at = now() - interval '1 minute'"
				+ " WHERE public_id = ?", jobId);
	}

	private int attemptNo(String jobId) {
		return jdbc.queryForObject(
				"SELECT attempt_no FROM financial.sync_job WHERE public_id = ?", Integer.class, jobId);
	}

	private String status(String jobId) {
		return jdbc.queryForObject(
				"SELECT status FROM financial.sync_job WHERE public_id = ?", String.class, jobId);
	}

	private String stageProgress(String jobId) {
		return jdbc.queryForObject("SELECT stage_progress::text FROM financial.sync_job"
				+ " WHERE public_id = ?", String.class, jobId);
	}

	private int runningCount(long sourceId) {
		return jdbc.queryForObject("SELECT count(*) FROM financial.sync_job"
				+ " WHERE data_source_id = ? AND status = 'RUNNING'", Integer.class, sourceId);
	}
}
