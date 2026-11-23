package com.ssafy.apseogage.simulation.run;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.common.api.PublicId;
import com.ssafy.apseogage.simulation.PostgresTestSupport;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.common.event.Topics;
import com.ssafy.apseogage.simulation.outbox.domain.OutboxEvent;
import com.ssafy.apseogage.simulation.outbox.infrastructure.OutboxEventRepository;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.IntakeCommand;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.IntakeResult;
import com.ssafy.apseogage.simulation.run.application.SimulationJobQuery;
import com.ssafy.apseogage.simulation.run.domain.JobStatus;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationJobRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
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
 * Simulation Job 영속 접수 (FR-JOB-003, FR-JOB-006, OQ-012).
 *
 * <p>확인하는 것:
 * <ul>
 *   <li>접수 성공 = Job 과 {@code SIMULATION_JOB_REQUESTED} Outbox 가 <b>같은 commit</b> 에 각 1건
 *   <li>같은 키·같은 본문 재요청은 기존 canonical {@code jobId} — 새 Job·Outbox 없음
 *   <li>같은 키·다른 본문은 {@code 409 IDEMPOTENCY_KEY_REUSED}
 *   <li>동시 접수 경합에서도 Job 은 하나 — DB UNIQUE 가 최종 방어선이다 (BR-022)
 *   <li>사업자가 다르면 같은 키여도 별개 Job 이다 (NFR-007)
 * </ul>
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class SimulationJobIntakeTest {

	private static final long BUSINESS_ID = 77L;
	private static final long STORE_ID = 42L;

	@Autowired
	private SimulationJobIntake intake;

	@Autowired
	private SimulationJobQuery query;

	@Autowired
	private SimulationJobRepository jobs;

	@Autowired
	private OutboxEventRepository outbox;

	@Autowired
	private TransactionTemplate transaction;

	@Autowired
	private org.springframework.jdbc.core.JdbcTemplate jdbc;

	@BeforeEach
	void reset() {
		cleanFixtures();
		ScenarioVersionFixture.ensure(jdbc, BUSINESS_ID, STORE_ID, SCENARIO_ID, SCENARIO_VERSION);
		ScenarioVersionFixture.ensure(jdbc, OTHER_BUSINESS_ID, STORE_ID, SCENARIO_ID_OTHER_BUSINESS, SCENARIO_VERSION);
	}

	@org.junit.jupiter.api.AfterEach
	void cleanFixtures() {
		jobs.deleteAll();
		outbox.deleteAll();
		// BE-034 — CardInputRejection 이 scenario_card 에 넣은 카드가 다른 테스트로 새지 않게 한다.
		// FK 자식(효과·실행월·허용월)부터 지운다 — scenario_card 단독 삭제는 FK 위반이다.
		jdbc.update("DELETE FROM simulation.scenario_card_effect");
		jdbc.update("DELETE FROM simulation.scenario_card_execution_month");
		jdbc.update("DELETE FROM simulation.scenario_card_allowed_month");
		jdbc.update("DELETE FROM simulation.scenario_card");
	}

	private static final String SCENARIO_ID = "scn_01JAV8Q3M7XKPZ9WY2RTBCDEF";
	private static final long SCENARIO_VERSION = 7L;
	private static final long TWIN_VERSION = 18L;
	private static final long OTHER_BUSINESS_ID = 88L;
	// scenario.public_id 는 사업장 무관 전역 UNIQUE 다 — 다른 사업자 시나리오는 별도 public_id 가 필요하다.
	private static final String SCENARIO_ID_OTHER_BUSINESS = "scn_other_business_fixture_0001";

	private static IntakeCommand command(String key) {
		return new IntakeCommand(BUSINESS_ID, STORE_ID, SCENARIO_ID,
				SimulationJobIntake.JobType.SIMULATION, SCENARIO_VERSION, TWIN_VERSION, Map.of(), key, "req-" + key, null, 953L);
	}

    @Autowired private com.ssafy.apseogage.simulation.run.application.SimulationJobRetry publicRetry;
    @Test void retryOperationKeyCannotBeReplayedAsPublicSimulationIntake(){
        var cmd=new IntakeCommand(BUSINESS_ID,STORE_ID,SCENARIO_ID,SimulationJobIntake.JobType.SIMULATION,
            SCENARIO_VERSION,TWIN_VERSION,Map.of("horizonMonths",12,"minimumReserve",100L,"publicOperation","SIM01"),"original-public","trace",null,953L);
        var original=intake.accept(cmd);
        jdbc.update("UPDATE simulation.simulation_job SET status='FAILED',retryable=true,error_code='TWIN_SERVICE_UNAVAILABLE' WHERE public_id=?",original.jobId());
        var retried=publicRetry.retry(BUSINESS_ID,original.jobId(),"public-retry-operation","trace");
        assertThat(retried.jobId()).isNotEqualTo(original.jobId());
        assertThatThrownBy(()->intake.replayPublicSimulation(953L,BUSINESS_ID,STORE_ID,SCENARIO_ID,SCENARIO_VERSION,TWIN_VERSION,12,"public-retry-operation"))
            .isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.errorCode()).isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED));
    }
    @Test void publicReplayKeepsCapturedReserveAndSurvivesSavedStatus(){
        var cmd=new IntakeCommand(BUSINESS_ID,STORE_ID,SCENARIO_ID,SimulationJobIntake.JobType.SIMULATION,
            SCENARIO_VERSION,TWIN_VERSION,Map.of("horizonMonths",12,"minimumReserve",100L,"publicOperation","SIM01"),"public-replay","trace",null,953L);
        var first=intake.accept(cmd);jdbc.update("UPDATE simulation.scenario SET status='SAVED' WHERE public_id=?",SCENARIO_ID);
        try {
            assertThat(intake.replayPublicSimulation(953L,BUSINESS_ID,STORE_ID,SCENARIO_ID,SCENARIO_VERSION,TWIN_VERSION,12,"public-replay").orElseThrow().jobId()).isEqualTo(first.jobId());
            assertThatThrownBy(()->intake.replayPublicSimulation(954L,BUSINESS_ID,STORE_ID,SCENARIO_ID,SCENARIO_VERSION,TWIN_VERSION,12,"public-replay")).isInstanceOf(BusinessException.class);
            assertThatThrownBy(()->intake.replayPublicSimulation(953L,BUSINESS_ID,STORE_ID,SCENARIO_ID,SCENARIO_VERSION+1,TWIN_VERSION,12,"public-replay")).isInstanceOf(BusinessException.class);
            assertThat(jobs.findByPublicId(first.jobId()).orElseThrow().getInput()).contains("100");
        } finally {jdbc.update("UPDATE simulation.scenario SET status='DRAFT' WHERE public_id=?",SCENARIO_ID);}
    }
    @Test void canonicalReevaluationIsSharedOnlyWithItsPersistedSavedScenarioScope(){
        jdbc.update("UPDATE simulation.scenario SET status='SAVED' WHERE public_id=?",SCENARIO_ID);
        try {
            var command=new IntakeCommand(BUSINESS_ID,STORE_ID,SCENARIO_ID,SimulationJobIntake.JobType.REEVALUATION,
                SCENARIO_VERSION,TWIN_VERSION,Map.of("minimumReserve",100L),"shared-reevaluation","trace","USER_REQUESTED",953L);
            var result=intake.accept(command);
            assertThat(query.findOwned(954L,BUSINESS_ID,result.jobId())).isPresent();
            assertThat(query.findOwned(954L,OTHER_BUSINESS_ID,result.jobId())).isEmpty();
            jdbc.update("UPDATE simulation.scenario SET store_id=99 WHERE public_id=?",SCENARIO_ID);
            assertThat(query.findOwned(954L,BUSINESS_ID,result.jobId())).isEmpty();
        } finally {jdbc.update("UPDATE simulation.scenario SET status='DRAFT',store_id=? WHERE public_id=?",STORE_ID,SCENARIO_ID);}
    }
    @Test void publicPrerequisiteGuardRunsOnlyBeforeNewDurableWork(){
        var calls=new AtomicInteger();var first=intake.accept(command("guard-key"),calls::incrementAndGet);
        var replay=intake.accept(command("guard-key"),()->{throw new AssertionError("Replay must not call Financial");});
        assertThat(replay.jobId()).isEqualTo(first.jobId());assertThat(calls.get()).isEqualTo(1);
        assertThat(query.findOwned(953L,BUSINESS_ID,first.jobId())).isPresent();
        assertThat(query.findOwned(954L,BUSINESS_ID,first.jobId())).isEmpty();
        assertThat(query.findOwned(953L,OTHER_BUSINESS_ID,first.jobId())).isEmpty();
    }
    @Test void failedPublicPrerequisiteCreatesNeitherJobNorOutbox(){
        assertThatThrownBy(()->intake.accept(command("guard-fail"),()->{throw new BusinessException(ErrorCode.TWIN_NOT_READY);}))
            .isInstanceOf(BusinessException.class);
        assertThat(jobs.count()).isZero();assertThat(outbox.count()).isZero();
    }
	@Nested
	@DisplayName("FR-JOB-003 — 영속 접수와 Outbox 는 같은 트랜잭션이다")
	class Intake {

		@Test
		@DisplayName("접수하면 QUEUED Job 과 PENDING Outbox 가 각각 한 건 생긴다")
		void createsJobAndOutboxTogether() {
			IntakeResult result = intake.accept(command("key-1"));

			assertThat(result.reused()).isFalse();
			assertThat(result.status()).isEqualTo(JobStatus.QUEUED);

			var job = jobs.findByPublicId(result.jobId()).orElseThrow();
			assertThat(job.getStatus()).isEqualTo(JobStatus.QUEUED);
			assertThat(job.getBusinessId()).isEqualTo(BUSINESS_ID);
			assertThat(job.getStoreId()).isEqualTo(STORE_ID);
			assertThat(job.getRequestedByUserId()).isEqualTo(953L);
			assertThat(jdbc.queryForObject("SELECT requested_by_user_id FROM simulation.simulation_job WHERE public_id = ?",
					Long.class, result.jobId())).isEqualTo(953L);
			assertThat(job.getRequestHash()).as("같은 키·다른 본문 판정 근거").isNotBlank();
			assertThat(job.getScenarioPublicId()).isEqualTo(SCENARIO_ID);
			assertThat(job.getScenarioVersionNo())
					.as("버전 번호는 scenario_version_id(FK) 가 아니라 전용 컬럼에 저장된다")
					.isEqualTo(SCENARIO_VERSION);
			assertThat(job.getScenarioVersionId())
					.as("BR-020 — 접수 시점에 (business, store, scenarioPublicId, versionNo) 를 FK 로 고정한다")
					.isNotNull();
			assertThat(job.getTwinVersionNo())
					.as("BR-020 — 접수 시 고정한다")
					.isEqualTo(TWIN_VERSION);

			assertThat(result.type()).isEqualTo("SIMULATION");
			assertThat(result.scenarioVersion()).isEqualTo(SCENARIO_VERSION);
			assertThat(result.twinVersion()).isEqualTo(TWIN_VERSION);
			assertThat(result.acceptedAt()).as("SIM-01 202 Body 의 acceptedAt").isNotNull();

			List<OutboxEvent> pending = outbox.findByStatusOrderByOccurredAtAsc(
					OutboxEvent.Status.PENDING, org.springframework.data.domain.Limit.of(10));
			assertThat(pending).hasSize(1);
			assertThat(pending.get(0).getEventType()).isEqualTo(Topics.SIMULATION_JOB_REQUESTED);
			assertThat(pending.get(0).getBusinessId()).isEqualTo(BUSINESS_ID);
			assertThat(pending.get(0).getPayload())
					.as("Consumer 는 payload 의 jobId 로 영속 Job 을 찾는다")
					.contains(result.jobId().toString());
		}

		@Test
		@DisplayName("jobId 는 접수 commit 뒤에만 존재한다 — 조회가 즉시 실제 상태를 돌려준다")
		void jobIdOnlyExistsAfterCommit() {
			IntakeResult result = intake.accept(command("key-2"));

			assertThat(query.findFor(BUSINESS_ID, result.jobId()))
					.map(SimulationJobQuery.JobDetail::status)
					.contains(JobStatus.QUEUED);
		}

		@Test
		@DisplayName("접수된 적 없는 jobId 는 QUEUED 로 추정하지 않는다 (FR-JOB-004)")
		void unknownJobIdIsNotAssumedQueued() {
			assertThat(query.findFor(BUSINESS_ID, PublicId.generate(PublicId.Prefix.JOB).value()))
					.as("영속 접수 뒤에는 '레코드보다 먼저 나간 ID' 가 없다. 미등록 = 404 다")
					.isEmpty();
		}
	}

	@Nested
	@DisplayName("FR-JOB-006 — 멱등 접수")
	class Deduplication {

		@Test
		@DisplayName("같은 키·같은 본문은 기존 canonical jobId 를 돌려주고 Outbox 가 늘지 않는다")
		void sameKeySameBodyReturnsCanonicalJob() {
			IntakeResult first = intake.accept(command("key-3"));
			IntakeResult second = intake.accept(command("key-3"));

			assertThat(second.reused()).isTrue();
			assertThat(second.jobId()).isEqualTo(first.jobId());
			assertThat(jobs.count()).isEqualTo(1);
			assertThat(outbox.count())
					.as("재요청으로 이벤트가 또 나가면 Consumer 가 두 번 실행을 시도한다")
					.isEqualTo(1);
		}

		@Test
		@DisplayName("같은 키·다른 본문은 409 IDEMPOTENCY_KEY_REUSED 다")
		void sameKeyDifferentBodyIsRejected() {
			intake.accept(command("key-4"));

			IntakeCommand differentBody = new IntakeCommand(
					BUSINESS_ID, STORE_ID, SCENARIO_ID, SimulationJobIntake.JobType.SIMULATION,
					SCENARIO_VERSION, TWIN_VERSION + 1, Map.of(), "key-4", "req-key-4b", null);

			// 같은 키인데 twinVersion 이 다르다 — 다른 계산이다.
			assertThatThrownBy(() -> intake.accept(differentBody))
					.isInstanceOfSatisfying(BusinessException.class, e ->
							assertThat(e.errorCode()).isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED));
			assertThat(jobs.count()).as("거부된 요청은 Job 을 만들지 않는다").isEqualTo(1);
			assertThat(outbox.count()).isEqualTo(1);
		}

		@Test
		@DisplayName("사업자가 다르면 같은 키여도 별개다 (NFR-007)")
		void keyIsScopedByBusiness() {
			IntakeResult mine = intake.accept(command("same-key"));
			// scenario.public_id 는 전역 UNIQUE 다 — 다른 사업자는 같은 public_id 를 가질 수 없으므로
			// 이 테스트 전용 fixture(OTHER_BUSINESS_ID)를 쓴다. 검증 대상(멱등 키의 사업장 분리)은 그대로다.
			IntakeResult other = intake.accept(new IntakeCommand(
					OTHER_BUSINESS_ID, STORE_ID, SCENARIO_ID_OTHER_BUSINESS, SimulationJobIntake.JobType.SIMULATION,
					SCENARIO_VERSION, TWIN_VERSION, Map.of(), "same-key", "req-other", null));

			assertThat(other.jobId()).isNotEqualTo(mine.jobId());
			assertThat(other.reused()).isFalse();
		}

		@Test
		@DisplayName("동시에 같은 키로 들어와도 Job 은 하나다 — UNIQUE 충돌이 기존 Job 으로 수렴한다")
		void concurrentSameKeyProducesOneJob() throws Exception {
			int threads = 8;
			ExecutorService pool = Executors.newFixedThreadPool(threads);
			try {
				AtomicInteger accepted = new AtomicInteger();
				List<Callable<String>> tasks = new ArrayList<>();
				for (int i = 0; i < threads; i++) {
					tasks.add(() -> {
						IntakeResult r = intake.accept(command("race-key"));
						if (!r.reused()) {
							accepted.incrementAndGet();
						}
						return r.jobId();
					});
				}

				List<String> ids = new ArrayList<>();
				for (Future<String> f : pool.invokeAll(tasks)) {
					ids.add(f.get());
				}

				assertThat(accepted.get())
						.as("'조회하고 없으면 저장' 은 동시 요청에서 둘 다 통과한다. DB UNIQUE 가 심판이다")
						.isEqualTo(1);
				assertThat(ids).as("모두 같은 canonical jobId 를 받아야 한다").containsOnly(ids.get(0));
				assertThat(jobs.count()).isEqualTo(1);
				assertThat(outbox.count()).isEqualTo(1);
			} finally {
				pool.shutdownNow();
			}
		}
	}

	/**
	 * 계약 §키가 다른 실행 중 중복 요청.
	 *
	 * <p>실제 중복은 키가 다른 쪽에서 온다 — 응답이 늦어 다시 누르거나, 탭이 두 개거나,
	 * 프론트가 재시도하며 새 UUID 를 만들 때다. 키만 보면 같은 계산이 두 번 돈다.
	 */
	@Nested
	@DisplayName("FR-JOB-006 — 키가 달라도 같은 계산이면 실행 중 Job 으로 병합한다")
	class MergeDifferentKey {

		@Test
		@DisplayName("다른 키·같은 본문이 실행 중이면 새 Job 없이 기존 jobId 를 돌려준다")
		void differentKeySameBodyMergesIntoActiveJob() {
			IntakeResult first = intake.accept(command("key-a"));
			IntakeResult second = intake.accept(command("key-b"));

			assertThat(second.jobId()).isEqualTo(first.jobId());
			assertThat(second.reused()).isTrue();
			assertThat(jobs.count()).as("키가 달라도 같은 계산은 Job 하나다").isEqualTo(1);
			assertThat(outbox.count())
					.as("병합된 요청이 이벤트를 또 내면 Consumer 가 두 번 실행을 시도한다")
					.isEqualTo(1);
		}

		@Test
		@DisplayName("병합된 두 번째 키로 다시 물어봐도 같은 jobId 가 복원된다")
		void mergedKeyResolvesToSameJob() {
			IntakeResult first = intake.accept(command("key-c"));
			intake.accept(command("key-d"));

			// 응답이 유실돼 클라이언트가 key-d 로 재요청하는 상황.
			// Job 행에는 key-c 만 남아 있으므로 매핑 테이블이 없으면 여기서 새 Job 이 생긴다.
			IntakeResult again = intake.accept(command("key-d"));

			assertThat(again.jobId()).isEqualTo(first.jobId());
			assertThat(again.reused()).isTrue();
			assertThat(jobs.count()).isEqualTo(1);
		}

		@Test
		@DisplayName("끝난 Job 과 같은 본문이어도 새 키면 새 실행이다")
		void finishedJobIsNotMerged() {
			IntakeResult first = intake.accept(command("key-e"));
			// @Modifying 쿼리는 트랜잭션 안에서만 실행된다.
			transaction.executeWithoutResult(status ->
					jobs.cancelQueued(first.jobId(), BUSINESS_ID, Instant.now()));

			IntakeResult rerun = intake.accept(command("key-f"));

			assertThat(rerun.jobId())
					.as("같은 계획을 다시 돌리는 것은 정상적인 재실행이다")
					.isNotEqualTo(first.jobId());
			assertThat(rerun.reused()).isFalse();
			assertThat(jobs.count()).isEqualTo(2);
		}

		@Test
		@DisplayName("본문이 다르면 키가 달라도 별개 Job 이다")
		void differentBodyIsNotMerged() {
			IntakeResult first = intake.accept(command("key-g"));
			IntakeResult other = intake.accept(new IntakeCommand(
					BUSINESS_ID, STORE_ID, SCENARIO_ID, SimulationJobIntake.JobType.SIMULATION,
					SCENARIO_VERSION, TWIN_VERSION + 1, Map.of(), "key-h", "req-key-h", null));

			assertThat(other.jobId()).isNotEqualTo(first.jobId());
			assertThat(other.reused()).isFalse();
			assertThat(jobs.count()).isEqualTo(2);
		}

		@Test
		@DisplayName("서로 다른 키가 동시에 들어와도 Job 은 하나다 — 활성 부분 UNIQUE 가 심판이다")
		void concurrentDifferentKeysProduceOneJob() throws Exception {
			int threads = 8;
			ExecutorService pool = Executors.newFixedThreadPool(threads);
			try {
				AtomicInteger accepted = new AtomicInteger();
				List<Callable<String>> tasks = new ArrayList<>();
				for (int i = 0; i < threads; i++) {
					String key = "concurrent-key-" + i;
					tasks.add(() -> {
						IntakeResult r = intake.accept(command(key));
						if (!r.reused()) {
							accepted.incrementAndGet();
						}
						return r.jobId();
					});
				}

				List<String> ids = new ArrayList<>();
				for (Future<String> f : pool.invokeAll(tasks)) {
					ids.add(f.get());
				}

				assertThat(accepted.get())
						.as("조회로는 못 막는다 — 부분 UNIQUE 위반을 받은 쪽이 이긴 Job 에 수렴해야 한다")
						.isEqualTo(1);
				assertThat(ids).containsOnly(ids.get(0));
				assertThat(jobs.count()).isEqualTo(1);
				assertThat(outbox.count()).isEqualTo(1);
			} finally {
				pool.shutdownNow();
			}
		}
	}

	/**
	 * BE-039 §핵심설계 5·6 (리뷰 H-1, M-2 기준 14·15·16) — REEVALUATION 은 basis
	 * {@code (scenarioVersion, twinVersion, engineVersion)} 로 완료·진행 Job 을 재사용한다.
	 * {@code tryAccept}·{@code resolveExisting} 두 경로 모두 이 basis 를 봐야 한다 — 하나만
	 * 보면 동시 접수의 진 쪽이 {@link IllegalStateException}으로 떨어진다(리뷰 H-1).
	 */
	@Nested
	@DisplayName("BE-039 §핵심설계 5·6 — REEVALUATION 완료 Job·결과 재사용")
	class ReevaluationBasisReuse {

		private IntakeCommand reevalCommand(String key, Map<String, Object> input) {
			return new IntakeCommand(BUSINESS_ID, STORE_ID, SCENARIO_ID, SimulationJobIntake.JobType.REEVALUATION,
					SCENARIO_VERSION, TWIN_VERSION, input, key, "req-" + key, "USER_REQUESTED");
		}

		@Test
		@DisplayName("리뷰 H-1 — 같은 basis 로 서로 다른 요청 본문이 동시에 들어와도 Job 은 하나다")
		void concurrentDifferentInputsSameBasisProduceOneReevaluationJob() throws Exception {
			int threads = 8;
			ExecutorService pool = Executors.newFixedThreadPool(threads);
			try {
				List<Callable<String>> tasks = new ArrayList<>();
				for (int i = 0; i < threads; i++) {
					int nonce = i;
					// input 을 스레드마다 다르게 해 requestHash 를 모두 다르게 만든다 — basis 만
					// 같다. requestHash 가 같으면 findActiveByRequestHash(기존 경로)만으로도
					// 수렴해 H-1 결함을 가리지 못한다.
					tasks.add(() -> intake.accept(
							reevalCommand("basis-key-" + nonce, Map.of("nonce", nonce))).jobId());
				}

				List<String> ids = new ArrayList<>();
				for (Future<String> f : pool.invokeAll(tasks)) {
					ids.add(f.get());
				}

				assertThat(ids)
						.as("진 쪽이 resolveExisting 에서 basis 로 이긴 쪽을 찾지 못하면 여기서 예외가 난다")
						.containsOnly(ids.get(0));
				assertThat(jobs.count()).isEqualTo(1);
			} finally {
				pool.shutdownNow();
			}
		}

		@Test
		@DisplayName("리뷰 M-2 기준 16 — 완료·진행 Job 재사용은 Outbox 를 추가로 만들지 않는다")
		void reuseDoesNotAppendAdditionalOutboxEvent() {
			IntakeResult first = intake.accept(reevalCommand("reuse-a", Map.of("nonce", 1)));
			// 다른 키·다른 본문(=다른 requestHash)이지만 같은 basis 다.
			IntakeResult second = intake.accept(reevalCommand("reuse-b", Map.of("nonce", 2)));

			assertThat(second.jobId()).isEqualTo(first.jobId());
			assertThat(second.reused()).isTrue();
			assertThat(outbox.count()).as("basis 재사용은 Outbox 를 추가로 만들지 않는다").isEqualTo(1);
		}

		@Test
		@DisplayName("리뷰 M-2 기준 14 — twinVersion 이 다르면 basis 가 달라 새 Job 을 만든다")
		void differentTwinVersionIsNotReused() {
			IntakeResult first = intake.accept(reevalCommand("twin-a", Map.of()));
			IntakeResult other = intake.accept(new IntakeCommand(
					BUSINESS_ID, STORE_ID, SCENARIO_ID, SimulationJobIntake.JobType.REEVALUATION,
					SCENARIO_VERSION, TWIN_VERSION + 1, Map.of(), "twin-b", "req-twin-b", "USER_REQUESTED"));

			assertThat(other.jobId()).isNotEqualTo(first.jobId());
			assertThat(other.reused()).isFalse();
			assertThat(jobs.count()).isEqualTo(2);
		}
	}

	@Nested
	@DisplayName("BR-020 — scenario_version_id 해석 실패는 접수를 거부한다 (NFR-007)")
	class ScenarioVersionResolution {

		@Test
		@DisplayName("존재하지 않는 scenarioId 로 접수하면 404 RESOURCE_NOT_FOUND — Job·Outbox 를 만들지 않는다")
		void unknownScenarioIsRejected() {
			IntakeCommand unknownScenario = new IntakeCommand(BUSINESS_ID, STORE_ID,
					"scn_does_not_exist_00000000000", SimulationJobIntake.JobType.SIMULATION,
					SCENARIO_VERSION, TWIN_VERSION, Map.of(), "key-unknown-scenario", "req-unknown-scenario", null);

			assertThatThrownBy(() -> intake.accept(unknownScenario))
					.isInstanceOfSatisfying(BusinessException.class, e ->
							assertThat(e.errorCode()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));
			assertThat(jobs.count()).as("거부된 요청은 Job 을 만들지 않는다").isZero();
			assertThat(outbox.count()).isZero();
		}

		@Test
		@DisplayName("타 사업장 소유의 scenarioId 로 접수하면 404 — 존재를 알려주지 않는다 (NFR-007)")
		void otherBusinessScenarioIsRejected() {
			// SCENARIO_ID_OTHER_BUSINESS 는 OTHER_BUSINESS_ID 소유다. 내 businessId 로 그 scenario 를 부른다.
			IntakeCommand crossBusiness = new IntakeCommand(BUSINESS_ID, STORE_ID,
					SCENARIO_ID_OTHER_BUSINESS, SimulationJobIntake.JobType.SIMULATION,
					SCENARIO_VERSION, TWIN_VERSION, Map.of(), "key-cross-business", "req-cross-business", null);

			assertThatThrownBy(() -> intake.accept(crossBusiness))
					.isInstanceOfSatisfying(BusinessException.class, e ->
							assertThat(e.errorCode()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));
			assertThat(jobs.count()).isZero();
			assertThat(outbox.count()).isZero();
		}

		@Test
		@DisplayName("존재하지 않는 versionNo 로 접수하면 404 — Job·Outbox 를 만들지 않는다")
		void unknownVersionNoIsRejected() {
			IntakeCommand unknownVersion = new IntakeCommand(BUSINESS_ID, STORE_ID, SCENARIO_ID,
					SimulationJobIntake.JobType.SIMULATION, SCENARIO_VERSION + 999, TWIN_VERSION,
					Map.of(), "key-unknown-version", "req-unknown-version", null);

			assertThatThrownBy(() -> intake.accept(unknownVersion))
					.isInstanceOfSatisfying(BusinessException.class, e ->
							assertThat(e.errorCode()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));
			assertThat(jobs.count()).isZero();
			assertThat(outbox.count()).isZero();
		}

		@Test
		@DisplayName("다른 매장(storeId)으로 접수하면 404 — 같은 사업장이어도 매장이 다르면 격리된다")
		void otherStoreIsRejected() {
			long otherStoreId = STORE_ID + 1;
			IntakeCommand otherStore = new IntakeCommand(BUSINESS_ID, otherStoreId, SCENARIO_ID,
					SimulationJobIntake.JobType.SIMULATION, SCENARIO_VERSION, TWIN_VERSION,
					Map.of(), "key-other-store", "req-other-store", null);

			assertThatThrownBy(() -> intake.accept(otherStore))
					.isInstanceOfSatisfying(BusinessException.class, e ->
							assertThat(e.errorCode()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));
			assertThat(jobs.count()).isZero();
			assertThat(outbox.count()).isZero();
		}
	}

	@Nested
	@DisplayName("BE-034 §구현범위 1 — 카드 실행 조건 위반은 Job 을 만들지 않고 거부한다")
	class CardInputRejection {

		@Autowired
		private com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardSnapshotRepository cardRepository;

		private long scenarioVersionId() {
			return jdbc.queryForObject("""
					SELECT v.scenario_version_id FROM simulation.scenario_version v
					JOIN simulation.scenario s ON s.scenario_id = v.scenario_id
					WHERE s.business_id = ? AND s.store_id = ? AND s.public_id = ? AND v.version_no = ?
					""", Long.class, BUSINESS_ID, STORE_ID, SCENARIO_ID, SCENARIO_VERSION);
		}

		private com.ssafy.apseogage.simulation.card.domain.CardSnapshot cardWithExecutionMonths(
				String cardId, java.util.List<java.time.YearMonth> executionMonths) {
			var now = java.time.OffsetDateTime.now();
			var effect = com.ssafy.apseogage.simulation.card.domain.CardEffectSnapshot.builder()
					.effectId(PublicId.generate(PublicId.Prefix.CARD_EFFECT).value())
					.name("effect").direction("OUT").effectType("ONE_TIME").inputMode("DIRECT")
					.valueType("AMOUNT").unit("AMOUNT").amount(100_000L).recurrence("NONE")
					.paymentTerms("{\"mode\":\"LUMP_SUM\",\"installmentMonths\":1,\"upfrontRate\":0}")
					.startOffsetMonth(0).durationMonths(1).displayOrder(0).effectSource("USER").userConfirmed(true)
					.periodAnchor("EACH_EXECUTION").effectRole("DIRECT").enabled(true)
					.valueDirection("INCREASE").valueOperation("DELTA").scopeType("STORE")
					.changeCause("USER_ESTIMATE").createdAt(now).build();
			var execs = new java.util.ArrayList<com.ssafy.apseogage.simulation.card.domain.CardSnapshot.ExecutionMonth>();
			for (int i = 0; i < executionMonths.size(); i++) {
				execs.add(new com.ssafy.apseogage.simulation.card.domain.CardSnapshot.ExecutionMonth(
						executionMonths.get(i), "USER_SELECTED", true, now, null, i, now));
			}
			return com.ssafy.apseogage.simulation.card.domain.CardSnapshot.builder()
					.cardId(cardId).kind("DECISION").actionType("ADVERTISING")
					.title("Test card").status("INCOMPLETE").source("USER_INPUT").locked(false).enabled(true)
					.userConfirmed(true).scheduleMode("USER_SELECTED").creationMethod("DIRECT")
					.aiSummaryStatus("NONE")
					.runDurationMonths(1).effects(List.of(effect)).executionMonths(execs).allowedMonths(List.of())
					.createdAt(now).updatedAt(now).build();
		}

		@Test
		@DisplayName("실행 월을 하나도 안 고른 카드가 있으면 422 INCOMPLETE_CARD_EXISTS 이고 Job 이 생성되지 않는다")
		void rejectsIntakeWhenCardHasNoExecutionMonth() {
			cardRepository.insert(scenarioVersionId(),
					cardWithExecutionMonths("card_no_month_0001", List.of()), java.time.OffsetDateTime.now());

			assertThatThrownBy(() -> intake.accept(command("no-month-key")))
					.isInstanceOfSatisfying(BusinessException.class, ex -> {
						assertThat(ex.errorCode()).isEqualTo(ErrorCode.INCOMPLETE_CARD_EXISTS);
						assertThat(ex.details()).anyMatch(d -> d.field().contains("executionMonths"));
					});
			assertThat(jobs.count()).as("실행 월 미선택은 오류이지 Job 생성 대상이 아니다").isZero();
			assertThat(outbox.count()).isZero();
		}

		@Test
		@DisplayName("실행 월이 기준월보다 12개월 이상 과거면 422 INVALID_EXECUTION_MONTHS 이고 Job 이 생성되지 않는다")
		void rejectsIntakeWhenExecutionMonthIsOutOfRange() {
			// scenario_card_execution_month 는 UNIQUE(scenario_card_id, execution_month)라
			// 중복 월 자체를 저장할 수 없다 — 저장 가능한 위반(범위 밖)으로 검증한다.
			var outOfRange = List.of(java.time.YearMonth.of(2000, 1));
			cardRepository.insert(scenarioVersionId(),
					cardWithExecutionMonths("card_out_of_range_0001", outOfRange), java.time.OffsetDateTime.now());

			assertThatThrownBy(() -> intake.accept(command("out-of-range-key")))
					.isInstanceOfSatisfying(BusinessException.class,
							ex -> assertThat(ex.errorCode()).isEqualTo(ErrorCode.INVALID_EXECUTION_MONTHS));
			assertThat(jobs.count()).isZero();
		}

		@Test
		@DisplayName("실행 월이 정상이면 접수를 막지 않는다")
		void acceptsWhenExecutionMonthsAreValid() {
			cardRepository.insert(scenarioVersionId(),
					cardWithExecutionMonths("card_valid_month_0001", List.of(java.time.YearMonth.of(2026, 11))),
					java.time.OffsetDateTime.now());

			IntakeResult result = intake.accept(command("valid-month-key"));

			assertThat(result.status()).isEqualTo(JobStatus.QUEUED);
			assertThat(jobs.count()).isEqualTo(1);
		}

		@Test
		@DisplayName("효과가 12개월 계산 기간 밖에서 시작해도 422 없이 접수한다 — 그 부분은 계산에서만 빠진다 (BR-047 · OQ-062)")
		void acceptsWhenEffectStartsPastTheWindow() {
			var card = cardWithExecutionMonths("card_effect_outside_0001", List.of(java.time.YearMonth.of(2026, 11)));
			card = card.toBuilder()
					.effects(List.of(card.effects().getFirst().toBuilder().startOffsetMonth(12).build())).build();
			cardRepository.insert(scenarioVersionId(), card, java.time.OffsetDateTime.now());

			IntakeResult result = intake.accept(command("effect-outside-key"));

			assertThat(result.status()).isEqualTo(JobStatus.QUEUED);
			assertThat(jobs.count()).isEqualTo(1);
		}
	}
}
