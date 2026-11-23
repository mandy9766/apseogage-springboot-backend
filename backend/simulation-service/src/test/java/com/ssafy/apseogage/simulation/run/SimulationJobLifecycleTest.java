package com.ssafy.apseogage.simulation.run;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.PostgresTestSupport;
import com.ssafy.apseogage.simulation.common.api.PublicId;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.outbox.infrastructure.OutboxEventRepository;
import com.ssafy.apseogage.simulation.run.application.SimulationJobCancel;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.IntakeCommand;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.IntakeResult;
import com.ssafy.apseogage.simulation.run.application.SimulationJobLeaseRecovery;
import com.ssafy.apseogage.simulation.run.application.SimulationJobQuery;
import com.ssafy.apseogage.simulation.run.application.SimulationJobRetry;
import com.ssafy.apseogage.simulation.run.domain.JobStatus;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationJobRepository;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Job 생명주기 상세 (FR-JOB-004/005/007/008, 계약: simulation-job-contract.md).
 *
 * <p>확인하는 것:
 * <ul>
 *   <li>사용자 재시도는 FAILED+retryable 에서만, 새 Job + {@code retryOfJobId},
 *       원본 입력·Twin 버전 복사, 중복 클릭은 같은 새 Job (§JOB-03)
 *   <li>취소: QUEUED 즉시 확정 / RUNNING 접수(202) / 완료 후 409 / 취소 vs 완료의 원자 중재 (§JOB-04)
 *   <li>lease 만료 복구: 같은 Job 재큐 + 재발행, 이전 워커의 결과·heartbeat 거부 (승인 설계)
 *   <li>진행 정보: QUEUED 는 stage null, totalCount 는 모르면 null (§JOB-01)
 * </ul>
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class SimulationJobLifecycleTest {

	private static final long BUSINESS_ID = 77L;
	private static final long STORE_ID = 42L;
	private static final Instant T = Instant.parse("2026-03-02T00:00:00Z");
	private static final String SCENARIO_ID = "scn_01JAV8Q3M7XKPZ9WY2RTBCDEF";
	private static final long SCENARIO_VERSION = 7L;
	private static final long TWIN_VERSION = 18L;

	@Autowired
	private SimulationJobIntake intake;

	@Autowired
	private SimulationJobRetry retry;

	@Autowired
	private SimulationJobCancel cancel;

	@Autowired
	private SimulationJobQuery query;

	@Autowired
	private SimulationJobLeaseRecovery recovery;

	@Autowired
	private SimulationJobRepository jobs;

	@Autowired
	private OutboxEventRepository outbox;

	@Autowired
	private TransactionTemplate tx;

	@Autowired
	private org.springframework.jdbc.core.JdbcTemplate jdbc;

	@BeforeEach
	void reset() {
		jobs.deleteAll();
		outbox.deleteAll();
		// BR-020 — 접수가 이제 (business, store, scenarioPublicId, versionNo) 를 실제로 resolve 한다.
		ScenarioVersionFixture.ensure(jdbc, BUSINESS_ID, STORE_ID, SCENARIO_ID, SCENARIO_VERSION);
	}

	private String accepted(String key) {
		return intake.accept(new IntakeCommand(BUSINESS_ID, STORE_ID, SCENARIO_ID,
				SimulationJobIntake.JobType.SIMULATION, SCENARIO_VERSION, TWIN_VERSION,
				Map.of("months", 12), key, "req-" + key, null)).jobId();
	}

	/** 워커가 실행 자격을 얻은 상태를 만든다. attempt 1, lease 는 {@code leaseUntil} 까지. */
	private void claimedBy(String jobId, String worker, Instant leaseUntil) {
		Integer updated = tx.execute(s -> jobs.claimForRun(jobId, worker, leaseUntil, T));
		assertThat(updated).isEqualTo(1);
	}

	private void failedRetryable(String jobId, String worker, int attemptNo) {
		Integer updated = tx.execute(s -> jobs.completeFailure(
				jobId, worker, attemptNo, "ENGINE_ERROR", "계산에 실패했습니다.", true, T));
		assertThat(updated).isEqualTo(1);
	}

	@Nested
	@DisplayName("FR-JOB-005 — 사용자 재시도 (§JOB-03)")
	class Retry {
		@Test
		void mergedRetryKeyStillReplaysAfterCanonicalJobCompletes() {
			String original = accepted("alias-original");
			claimedBy(original, "w1", T.plusSeconds(60));
			failedRetryable(original, "w1", 1);
			var first = retry.retry(BUSINESS_ID, original, "retry-k1", "req-k1");
			assertThat(retry.retry(BUSINESS_ID, original, "retry-k2", "req-k2").jobId())
					.isEqualTo(first.jobId());
			claimedBy(first.jobId(), "w2", T.plusSeconds(60));
			tx.executeWithoutResult(s -> jobs.completeSuccess(first.jobId(), "w2", 1, T));

			var replay = retry.retry(BUSINESS_ID, original, "retry-k2", "req-replay");
			assertThat(replay.jobId()).isEqualTo(first.jobId());
			assertThat(replay.status()).isEqualTo(JobStatus.SUCCEEDED);
			assertThat(replay.reused()).isTrue();
			assertThat(jobs.count()).isEqualTo(2);
			assertThat(outbox.count()).isEqualTo(2);
			String other = accepted("other-original");
			claimedBy(other, "w3", T.plusSeconds(60));
			failedRetryable(other, "w3", 1);
			assertThatThrownBy(() -> retry.retry(BUSINESS_ID, other, "retry-k2", "req-conflict"))
					.isInstanceOfSatisfying(BusinessException.class,
							e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED));
		}

        @Test
        void reevaluationRetryPreservesBasisAndBecomesReusableWithoutDuplicateResults() {
            var command=new IntakeCommand(BUSINESS_ID, STORE_ID, SCENARIO_ID,
                    SimulationJobIntake.JobType.REEVALUATION, SCENARIO_VERSION, TWIN_VERSION,
                    Map.of("months",12), "reeval-original", "req-355", "USER_REQUESTED");
            String original=intake.accept(command).jobId();
            claimedBy(original,"dead-worker",T.plusSeconds(60));
            failedRetryable(original,"dead-worker",1);
            var retried=retry.retry(BUSINESS_ID,original,"reeval-retry","req-retry355");
            assertThat(retried.jobId()).isNotEqualTo(original);
            assertThat(retry.retry(BUSINESS_ID,original,"reeval-retry","req-replay").jobId()).isEqualTo(retried.jobId());
            var first=jobs.findByPublicId(original).orElseThrow();
            var next=jobs.findByPublicId(retried.jobId()).orElseThrow();
            assertThat(next.getInput()).isEqualTo(first.getInput());
            assertThat(next.getScenarioVersionId()).isEqualTo(first.getScenarioVersionId());
            assertThat(next.getTwinVersionNo()).isEqualTo(first.getTwinVersionNo());
            assertThat(next.getRetryOfJobId()).isEqualTo(original);
            assertThat(intake.accept(new IntakeCommand(BUSINESS_ID, STORE_ID, SCENARIO_ID,
                    SimulationJobIntake.JobType.REEVALUATION, SCENARIO_VERSION, TWIN_VERSION,
                    Map.of("months",12), "reeval-next-request", "req-next", "USER_REQUESTED")).jobId()).isEqualTo(retried.jobId());
            assertThat(jobs.count()).isEqualTo(2);
            assertThat(outbox.count()).isEqualTo(2);
        }

		@Test
		@DisplayName("FAILED+retryable 은 새 Job 을 만들고 retryOfJobId·원본 입력·Twin 버전을 잇는다")
		void retryCreatesLinkedJobPreservingInput() {
			String original = accepted("key-r1");
			claimedBy(original, "w1", T.plusSeconds(60));
			failedRetryable(original, "w1", 1);

			IntakeResult result = retry.retry(BUSINESS_ID, original, "retry-key-1", "req-retry");

			assertThat(result.reused()).isFalse();
			assertThat(result.jobId()).isNotEqualTo(original);

			var retryJob = jobs.findByPublicId(result.jobId()).orElseThrow();
			var originalJob = jobs.findByPublicId(original).orElseThrow();
			assertThat(retryJob.getRetryOfJobId()).isEqualTo(original);
			assertThat(retryJob.getStatus()).isEqualTo(JobStatus.QUEUED);
			assertThat(retryJob.getInput())
					.as("원본 실행 입력을 유지한다 — 최신 데이터 계산은 새 실행 요청이다")
					.isEqualTo(originalJob.getInput());
			assertThat(retryJob.getTwinVersionNo())
					.as("BR-020 — 원본의 고정 Twin 버전을 유지한다. 최신 데이터 계산은 새 실행 요청이다")
					.isEqualTo(originalJob.getTwinVersionNo())
					.isEqualTo(TWIN_VERSION);
			assertThat(retryJob.getScenarioVersionNo()).isEqualTo(SCENARIO_VERSION);
			assertThat(retryJob.getScenarioPublicId()).isEqualTo(SCENARIO_ID);
			assertThat(outbox.count())
					.as("재시도 Job 과 Outbox 도 같은 트랜잭션이다 — 접수 1건 + 재시도 1건")
					.isEqualTo(2);
		}

		@Test
		@DisplayName("중복 클릭(같은 재시도 키)은 같은 새 Job 으로 수렴한다")
		void duplicateRetryConvergesToOneNewJob() {
			String original = accepted("key-r2");
			claimedBy(original, "w1", T.plusSeconds(60));
			failedRetryable(original, "w1", 1);

			IntakeResult first = retry.retry(BUSINESS_ID, original, "retry-key-2", "req-a");
			IntakeResult second = retry.retry(BUSINESS_ID, original, "retry-key-2", "req-b");

			assertThat(second.reused()).isTrue();
			assertThat(second.jobId()).isEqualTo(first.jobId());
			assertThat(jobs.count()).as("원본 1 + 재시도 1").isEqualTo(2);
		}

		@Test
		@DisplayName("FAILED 가 아니거나 retryable=false 면 409 JOB_NOT_RETRYABLE 다")
		void nonRetryableIsRejected() {
			String queued = accepted("key-r3");
			assertRetryRejected(queued);

			String notRetryable = accepted("key-r4");
			claimedBy(notRetryable, "w1", T.plusSeconds(60));
			tx.execute(s -> jobs.completeFailure(
					notRetryable, "w1", 1, "INVALID_INPUT", "다시 시도할 수 없습니다.", false, T));
			assertRetryRejected(notRetryable);
		}

		private void assertRetryRejected(String jobId) {
			assertThatThrownBy(() -> retry.retry(BUSINESS_ID, jobId, "rk-" + jobId, "req"))
					.isInstanceOfSatisfying(BusinessException.class, e ->
							assertThat(e.errorCode()).isEqualTo(ErrorCode.JOB_NOT_RETRYABLE));
		}

		@Test
		@DisplayName("타 사업장 원본은 404 다 — 존재 여부를 숨긴다 (NFR-007)")
		void foreignOriginalIsNotFound() {
			String original = accepted("key-r5");

			assertThatThrownBy(() -> retry.retry(88L, original, "rk", "req"))
					.isInstanceOfSatisfying(BusinessException.class, e ->
							assertThat(e.errorCode()).isEqualTo(ErrorCode.JOB_NOT_FOUND));
		}
	}

	@Nested
	@DisplayName("FR-JOB-008 — 취소 (§JOB-04)")
	class Cancel {

		@Test
		@DisplayName("QUEUED 는 즉시 CANCELLED 확정이다 (200)")
		void queuedIsCancelledImmediately() {
			String jobId = accepted("key-c1");

			var result = cancel.cancel(BUSINESS_ID, jobId);

			assertThat(result.pending()).isFalse();
			assertThat(result.status()).isEqualTo(JobStatus.CANCELLED);
			assertThat(result.cancelledAt()).isNotNull();
			assertThat(jobs.findByPublicId(jobId).orElseThrow().getStatus())
					.isEqualTo(JobStatus.CANCELLED);
		}

		@Test
		@DisplayName("RUNNING 은 취소 접수(202)이고, 반복 요청도 202 다")
		void runningCancelIsAccepted() {
			String jobId = accepted("key-c2");
			claimedBy(jobId, "w1", T.plusSeconds(60));

			var first = cancel.cancel(BUSINESS_ID, jobId);
			var repeat = cancel.cancel(BUSINESS_ID, jobId);

			assertThat(first.pending()).isTrue();
			assertThat(first.status()).isEqualTo(JobStatus.RUNNING);
			assertThat(first.cancelledAt()).as("아직 확정 전이다").isNull();
			assertThat(repeat.pending()).isTrue();

			// 워커가 확인 지점에서 중단 → CANCELLED 확정.
			Integer confirmed = tx.execute(s -> jobs.confirmCancelled(jobId, T.plusSeconds(5)));
			assertThat(confirmed).isEqualTo(1);
			assertThat(cancel.cancel(BUSINESS_ID, jobId).pending())
					.as("이미 CANCELLED 인 요청은 200 으로 현재 상태를 반환한다")
					.isFalse();
		}

		@Test
		@DisplayName("취소 요청이 먼저 확정되면 성공 결과를 공개하지 않는다 — DB 원자 중재")
		void cancelWinsOverLateSuccess() {
			String jobId = accepted("key-c3");
			claimedBy(jobId, "w1", T.plusSeconds(60));

			cancel.cancel(BUSINESS_ID, jobId);

			Integer completed = tx.execute(s -> jobs.completeSuccess(jobId, "w1", 1, T));
			assertThat(completed)
					.as("cancelRequestedAt IS NULL 조건이 심판이다 — 성공 확정이 거부된다")
					.isZero();
			assertThat(jobs.findByPublicId(jobId).orElseThrow().getStatus())
					.isNotEqualTo(JobStatus.SUCCEEDED);
		}

		@Test
		@DisplayName("성공이 먼저 확정되면 취소는 409 JOB_ALREADY_FINISHED 다")
		void successWinsOverLateCancel() {
			String jobId = accepted("key-c4");
			claimedBy(jobId, "w1", T.plusSeconds(60));
			tx.execute(s -> jobs.completeSuccess(jobId, "w1", 1, T));

			assertThatThrownBy(() -> cancel.cancel(BUSINESS_ID, jobId))
					.isInstanceOfSatisfying(BusinessException.class, e ->
							assertThat(e.errorCode()).isEqualTo(ErrorCode.JOB_ALREADY_FINISHED));
		}

		@Test
		@DisplayName("타 사업장·미등록 Job 은 404 다")
		void foreignOrUnknownIsNotFound() {
			String jobId = accepted("key-c5");

			assertThatThrownBy(() -> cancel.cancel(88L, jobId))
					.isInstanceOfSatisfying(BusinessException.class, e ->
							assertThat(e.errorCode()).isEqualTo(ErrorCode.JOB_NOT_FOUND));
			assertThatThrownBy(() -> cancel.cancel(BUSINESS_ID, PublicId.generate(PublicId.Prefix.JOB).value()))
					.isInstanceOfSatisfying(BusinessException.class, e ->
							assertThat(e.errorCode()).isEqualTo(ErrorCode.JOB_NOT_FOUND));
		}
	}

	@Nested
	@DisplayName("승인 설계 — 워커 lease 복구")
	class LeaseRecovery {

		@Test
		@DisplayName("만료된 실행은 같은 Job 으로 재큐되고 실행 요청이 재발행된다")
		void expiredLeaseIsRequeuedWithSameJob() {
			String jobId = accepted("key-l1");
			// lease 를 과거로 잡는다 — 죽은 워커를 흉내낸다.
			claimedBy(jobId, "dead-worker", Instant.now().minusSeconds(10));
			long outboxBefore = outbox.count();

			int recovered = recovery.recoverExpired();

			assertThat(recovered).isEqualTo(1);
			var job = jobs.findByPublicId(jobId).orElseThrow();
			assertThat(job.getStatus()).as("시스템 복구는 같은 Job 을 유지한다").isEqualTo(JobStatus.QUEUED);
			assertThat(outbox.count())
					.as("재큐만 하고 이벤트가 없으면 아무 워커도 다시 잡지 않는다")
					.isEqualTo(outboxBefore + 1);
		}

		@Test
		@DisplayName("복구 뒤 이전 워커의 결과 저장·heartbeat 는 거부된다")
		void staleWorkerWritesAreRejected() {
			String jobId = accepted("key-l2");
			claimedBy(jobId, "dead-worker", Instant.now().minusSeconds(10)); // attempt 1
			recovery.recoverExpired();
			// 새 워커가 다시 잡는다 → attempt 2.
			Integer reclaimed = tx.execute(s ->
					jobs.claimForRun(jobId, "w2", Instant.now().plusSeconds(60), T));
			assertThat(reclaimed).isEqualTo(1);

			// 죽었던 워커(attempt 1)가 살아 돌아와 쓰려 한다 — 전부 0 이어야 한다.
			Integer staleComplete = tx.execute(s ->
					jobs.completeSuccess(jobId, "dead-worker", 1, T));
			Integer staleHeartbeat = tx.execute(s -> jobs.heartbeat(
					jobId, "dead-worker", 1, Instant.now().plusSeconds(60), T));
			Integer staleProgress = tx.execute(s -> jobs.updateProgress(
					jobId, "dead-worker", 1, "CALCULATING", "PERIOD", 10, null, T));
			assertThat(staleComplete).isZero();
			assertThat(staleHeartbeat).isZero();
			assertThat(staleProgress).isZero();

			// 현재 워커(attempt 2)는 통과한다 — 최종 결과 확정은 한 번만 허용된다.
			Integer complete = tx.execute(s -> jobs.completeSuccess(jobId, "w2", 2, T));
			Integer completeAgain = tx.execute(s -> jobs.completeSuccess(jobId, "w2", 2, T));
			assertThat(complete).isEqualTo(1);
			assertThat(completeAgain).as("이미 확정된 결과를 다시 확정할 수 없다").isZero();
		}

		@Test
		@DisplayName("취소가 요청된 만료 실행은 되살리지 않고 CANCELLED 로 확정한다")
		void expiredWithCancelRequestIsCancelled() {
			String jobId = accepted("key-l3");
			claimedBy(jobId, "dead-worker", Instant.now().minusSeconds(10));
			cancel.cancel(BUSINESS_ID, jobId); // RUNNING → 취소 접수

			recovery.recoverExpired();

			assertThat(jobs.findByPublicId(jobId).orElseThrow().getStatus())
					.isEqualTo(JobStatus.CANCELLED);
		}
	}

	@Nested
	@DisplayName("FR-JOB-004 — 진행 정보 (§JOB-01)")
	class Progress {

		@Test
		@DisplayName("QUEUED 는 progress 가 null 이고, RUNNING 은 stage·건수·updatedAt 을 제공한다")
		void progressContract() {
			String jobId = accepted("key-p1");

			var queued = query.findFor(BUSINESS_ID, jobId).orElseThrow();
			assertThat(queued.progress()).as("QUEUED 의 stage 는 null 이다").isNull();

			claimedBy(jobId, "w1", T.plusSeconds(60));
			tx.execute(s -> jobs.updateProgress(jobId, "w1", 1, "CALCULATING", "PERIOD", 30, null, T));

			var running = query.findFor(BUSINESS_ID, jobId).orElseThrow();
			assertThat(running.progress().stage()).isEqualTo("CALCULATING");
			assertThat(running.progress().processedCount()).isEqualTo(30);
			assertThat(running.progress().totalCount())
					.as("모르면 null — 추정 백분율을 만들지 않는다")
					.isNull();
			assertThat(running.progress().updatedAt()).isNotNull();
			assertThat(running.error()).isNull();
		}

		@Test
		@DisplayName("REDUCING·ROUND 가 실제 DB 제약을 통과해 저장·조회된다 (AI-012)")
		void reducingRoundProgressIsPersistable() {
			// simulation_job_unit_ck 는 V6 에서 PERIOD/CANDIDATE/RESULT 만 허용했다 — V19 가
			// ROUND 를 더한다. 이 단언이 없어서 "Job 은 성공하는데 REDUCING 이 한 번도 안 뜨는"
			// 상태가 테스트 1185건을 그대로 통과했다(REVIEW CRITICAL-1). 진행 갱신 실패는
			// 호출자가 삼키도록 돼 있어 Job 성공만 봐서는 잡히지 않는다 — 여기서 직접 쓴다.
			String jobId = accepted("key-reducing");
			claimedBy(jobId, "w1", T.plusSeconds(60));

			tx.execute(s -> jobs.updateProgress(jobId, "w1", 1, "REDUCING", "ROUND", 1, 3, T));

			var running = query.findFor(BUSINESS_ID, jobId).orElseThrow();
			assertThat(running.progress().stage()).isEqualTo("REDUCING");
			assertThat(running.progress().unit()).isEqualTo("ROUND");
			assertThat(running.progress().processedCount()).isEqualTo(1);
			assertThat(running.progress().totalCount()).isEqualTo(3);
		}

		@Test
		@DisplayName("FAILED 는 error.code / 사용자용 message / retryable 을 제공한다")
		void failureIsExposedSafely() {
			String jobId = accepted("key-p2");
			claimedBy(jobId, "w1", T.plusSeconds(60));
			failedRetryable(jobId, "w1", 1);

			var failed = query.findFor(BUSINESS_ID, jobId).orElseThrow();
			assertThat(failed.status()).isEqualTo(JobStatus.FAILED);
			assertThat(failed.error().code()).isEqualTo("ENGINE_ERROR");
			assertThat(failed.error().message()).isEqualTo("계산에 실패했습니다.");
			assertThat(failed.error().retryable()).isTrue();
			assertThat(failed.progress().stage())
					.as("실패해도 마지막 단계를 남긴다 — 어디서 멈췄는지 보여야 한다")
					.isNotNull();
		}

		@Test
		@DisplayName("타 사업장 조회는 empty — 호출자가 404 로 처리한다 (NFR-007)")
		void foreignQueryIsEmpty() {
			String jobId = accepted("key-p3");

			assertThat(query.findFor(88L, jobId)).isEmpty();
		}
	}
}
