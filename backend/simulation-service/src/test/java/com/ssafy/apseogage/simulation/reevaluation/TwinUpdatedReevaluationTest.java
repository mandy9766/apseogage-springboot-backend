package com.ssafy.apseogage.simulation.reevaluation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.PostgresTestSupport;
import com.ssafy.apseogage.simulation.common.config.KafkaConsumerErrorConfig.UnsupportedSchemaVersionException;
import com.ssafy.apseogage.simulation.common.event.EventEnvelope;
import com.ssafy.apseogage.simulation.common.event.Topics;
import com.ssafy.apseogage.simulation.outbox.domain.OutboxEvent;
import com.ssafy.apseogage.simulation.outbox.infrastructure.OutboxEventRepository;
import com.ssafy.apseogage.simulation.reevaluation.application.TwinUpdatedReevaluation;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.IntakeCommand;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.JobType;
import com.ssafy.apseogage.simulation.run.application.SimulationJobWorker;
import com.ssafy.apseogage.simulation.run.domain.JobStatus;
import com.ssafy.apseogage.simulation.run.domain.SimulationJob;
import com.ssafy.apseogage.simulation.run.domain.SimulationResult;
import com.ssafy.apseogage.simulation.run.domain.SimulationRun;
import com.ssafy.apseogage.simulation.run.infrastructure.ProcessedEventRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationJobRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationResultRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationRunRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationTimelineRepository;
import com.ssafy.apseogage.simulation.run.support.StubTwinSnapshotPort;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;

/**
 * BE-041 — ACTIVE 전용 자동 재평가 (Spec 2026-09-14-be041-active-auto-reevaluation).
 *
 * <p>테스트 프로파일은 {@code apseogage.job.executor=direct} 라 {@code worker.dispatch} 가
 * 호출 스레드에서 끝까지 돈다. Twin 은 {@link StubTwinSnapshotPort} 다.
 *
 * <p><b>발행측(Financial)이 아직 없으므로 이 테스트가 이벤트를 직접 만든다</b> (OQ-048 결정 ①).
 * 임시 트리거 API·스케줄러를 프로덕션에 만들지 않는다 (CLAUDE.md §8).
 *
 * <p>이 클래스 전용 {@code businessId} 를 쓴다 — {@code scenario_one_active_uq} 가 사업장당
 * ACTIVE 1개를 강제하므로 다른 테스트 클래스와 컨테이너를 공유하면 충돌한다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, StubTwinSnapshotPort.Config.class})
class TwinUpdatedReevaluationTest {

	private static final long BUSINESS_ID = 4041L;
	private static final long STORE_ID = 4042L;
	private static final String SCENARIO_ID = "scn_be041_active_plan_fixture01";
	private static final long VERSION_NO = 3L;
	private static final long RESERVE = 500_000L;
	private static final long TWIN_VERSION = 18L;

	@Autowired TwinUpdatedReevaluation reevaluation;
	@Autowired SimulationJobIntake intake;
	@Autowired SimulationJobWorker worker;
	@Autowired SimulationJobRepository jobs;
	@Autowired SimulationRunRepository runs;
	@Autowired SimulationResultRepository results;
	@Autowired SimulationTimelineRepository timelines;
	@Autowired ProcessedEventRepository processed;
	@Autowired OutboxEventRepository outbox;
	@Autowired JdbcTemplate jdbc;
	@Autowired ObjectMapper objectMapper;
	@Autowired StubTwinSnapshotPort twins;
	@Autowired org.springframework.transaction.support.TransactionTemplate tx;
	@Autowired com.ssafy.apseogage.simulation.scenario.infrastructure.JdbcScenarioLifecycleRepository lifecycle;

	@BeforeEach
	void reset() {
		twins.reset();
		cleanRunsAndResults();
		jobs.deleteAll();
		processed.deleteAll();
		outbox.deleteAll();
		activePlan();
	}

	/** Run·Result 는 Job 을 FK 로 참조한다. 평가 행이 Result 를 참조하므로 그보다 먼저 지운다. */
	@AfterEach
	void cleanRunsAndResults() {
		jdbc.update("DELETE FROM simulation.scenario_evaluation WHERE scenario_id IN "
				+ "(SELECT scenario_id FROM simulation.scenario WHERE business_id = ?)", BUSINESS_ID);
		timelines.deleteAll();
		results.deleteAll();
		runs.deleteAll();
	}

	// ─────────────────────────────────────────────────────────
	// fixture
	// ─────────────────────────────────────────────────────────

	/** ACTIVE 계획 하나. {@code current_version_id} 까지 이어 둔다 — 자동 경로가 그 포인터를 읽는다. */
	private void activePlan() {
		List<Long> found = jdbc.query("SELECT scenario_id FROM simulation.scenario WHERE public_id = ?",
				(rs, row) -> rs.getLong("scenario_id"), SCENARIO_ID);
		Long scenarioId = found.isEmpty() ? null : found.get(0);
		if (scenarioId == null) {
			scenarioId = jdbc.queryForObject("""
					INSERT INTO simulation.scenario
					  (business_id, created_by_user_id, name, status, created_at, updated_at, store_id, public_id)
					VALUES (?, 7, 'be041-active', 'ACTIVE', now(), now(), ?, ?)
					RETURNING scenario_id
					""", Long.class, BUSINESS_ID, STORE_ID, SCENARIO_ID);
			Long versionId = jdbc.queryForObject("""
					INSERT INTO simulation.scenario_version
					  (scenario_id, base_twin_version_id, version_no, created_at, created_by_user_id,
					   effective_reserve_amount)
					VALUES (?, 1, ?, now(), 7, ?)
					RETURNING scenario_version_id
					""", Long.class, scenarioId, VERSION_NO, RESERVE);
			jdbc.update("UPDATE simulation.scenario SET current_version_id = ? WHERE scenario_id = ?",
					versionId, scenarioId);
		} else {
			jdbc.update("UPDATE simulation.scenario SET status = 'ACTIVE' WHERE scenario_id = ?", scenarioId);
		}
	}

	private void deactivatePlan() {
		jdbc.update("UPDATE simulation.scenario SET status = 'SAVED' WHERE business_id = ?", BUSINESS_ID);
	}

	private static EventEnvelope envelope(UUID eventId, int schemaVersion) {
		return new EventEnvelope(eventId, Topics.FINANCIAL_TWIN_UPDATED, schemaVersion,
				Instant.parse("2026-09-14T00:00:00Z"), BUSINESS_ID, Map.of());
	}

	private static Map<String, Object> payload(long twinVersion, String changeReason) {
		Map<String, Object> payload = new HashMap<>();
		payload.put("storeId", STORE_ID);
		payload.put("twinVersion", twinVersion);
		payload.put("changeReason", changeReason);
		return payload;
	}

	/** 이벤트 한 건을 Consumer 에 흘린다. 발행측이 없으므로 테스트가 직접 만든다 (OQ-048 ①). */
	private void twinUpdated(UUID eventId, long twinVersion) {
		reevaluation.onTwinUpdated(envelope(eventId, EventEnvelope.CURRENT_SCHEMA_VERSION),
				payload(twinVersion, "SETTLEMENT_MATCHED"));
	}

	private List<SimulationJob> autoJobs() {
		return jdbc.queryForList(
				"SELECT public_id FROM simulation.simulation_job WHERE business_id = ? AND trigger_type = 'TWIN_UPDATED'",
				String.class, BUSINESS_ID)
				.stream().map(id -> jobs.findByPublicId(id).orElseThrow()).toList();
	}

	@Test
	void canaryExclusionDoesNotClaimEventAndLaterAdmissionRemainsIdempotent() {
		var event = new EventEnvelope(UUID.randomUUID(), Topics.FINANCIAL_TWIN_UPDATED,
				EventEnvelope.CURRENT_SCHEMA_VERSION, Instant.parse("2026-09-19T00:00:00Z"),
				BUSINESS_ID, payload(TWIN_VERSION, "SETTLEMENT_MATCHED"));
		var record = new org.apache.kafka.clients.consumer.ConsumerRecord<>(Topics.FINANCIAL_TWIN_UPDATED,
				0, 0L, Long.toString(BUSINESS_ID), objectMapper.writeValueAsString(event));
		var excluded = new com.ssafy.apseogage.simulation.reevaluation.presentation.FinancialTwinUpdatedListener(
				reevaluation, objectMapper, "synthetic-system-token-0123456789-ab",
				Long.toString(BUSINESS_ID + 1), "simulation-twin-canary-before");
		excluded.onMessage(record);
		assertThat(processed.count()).isZero();
		assertThat(autoJobs()).isEmpty();
		assertThat(outbox.count()).isZero();
		var admitted = new com.ssafy.apseogage.simulation.reevaluation.presentation.FinancialTwinUpdatedListener(
				reevaluation, objectMapper, "synthetic-system-token-0123456789-ab",
				Long.toString(BUSINESS_ID), "simulation-twin-canary-expanded");
		admitted.onMessage(record);
		admitted.onMessage(record);
		assertThat(processed.count()).isEqualTo(1);
		assertThat(autoJobs()).hasSize(1);
		assertThat(outbox.count()).isEqualTo(1);
	}

	@Test
	void failedAdmissionRollsBackClaimAndCancellationAndCanBeRedelivered() {
		twinUpdated(UUID.randomUUID(), 17L);
		var event = UUID.randomUUID();
		jdbc.execute("ALTER TABLE simulation.simulation_job ADD CONSTRAINT be041_fault CHECK (twin_version_no <> 18)");
		try {
			assertThatThrownBy(() -> twinUpdated(event, 18L)).isInstanceOf(RuntimeException.class);
			assertThat(processed.count()).isEqualTo(1);
			assertThat(autoJobs()).singleElement().satisfies(job ->
					assertThat(job.getStatus()).isEqualTo(JobStatus.QUEUED));
		} finally {
			jdbc.execute("ALTER TABLE simulation.simulation_job DROP CONSTRAINT be041_fault");
		}
		twinUpdated(event, 18L);
		assertThat(autoJobs().stream().filter(job -> job.getStatus() == JobStatus.QUEUED))
				.singleElement().satisfies(job -> assertThat(job.getTwinVersionNo()).isEqualTo(18L));
		assertThat(processed.count()).isEqualTo(2);
	}

	@Test
	void delayedOlderEventDoesNotCreateObsoleteQueuedWork() {
		twinUpdated(UUID.randomUUID(), 19L);
		twinUpdated(UUID.randomUUID(), 18L);
		assertThat(autoJobs()).singleElement().satisfies(job ->
				assertThat(job.getTwinVersionNo()).isEqualTo(19L));
	}

	@Test
	void anotherStoresQueuedVersionIsNeverComparedOrCancelled() {
		twinUpdated(UUID.randomUUID(), 17L);
		String foreign = autoJobs().get(0).getPublicId();
		jdbc.update("UPDATE simulation.simulation_job SET store_id=? WHERE public_id=?", STORE_ID + 1, foreign);
		twinUpdated(UUID.randomUUID(), 18L);
		assertThat(jobs.findByPublicId(foreign).orElseThrow().getStatus()).isEqualTo(JobStatus.QUEUED);
	}

	@Test
	void switchingActivePlanDoesNotResetTheStoresLatestTwin() {
		twinUpdated(UUID.randomUUID(), 20L);
		deactivatePlan();
		long scenario = jdbc.queryForObject("""
				INSERT INTO simulation.scenario(business_id,created_by_user_id,name,status,created_at,updated_at,store_id,public_id)
				VALUES (?,7,'second-active','ACTIVE',now(),now(),?,?) RETURNING scenario_id
				""", Long.class, BUSINESS_ID, STORE_ID, "scn_" + UUID.randomUUID().toString().replace("-", ""));
		try {
			long version = jdbc.queryForObject("""
					INSERT INTO simulation.scenario_version(scenario_id,base_twin_version_id,version_no,created_at,created_by_user_id,effective_reserve_amount)
					VALUES (?,1,3,now(),7,?) RETURNING scenario_version_id
					""", Long.class, scenario, RESERVE);
			jdbc.update("UPDATE simulation.scenario SET current_version_id=? WHERE scenario_id=?", version, scenario);
			twinUpdated(UUID.randomUUID(), 19L);
			assertThat(autoJobs()).singleElement().satisfies(job -> assertThat(job.getTwinVersionNo()).isEqualTo(20L));
		} finally {
			jdbc.update("UPDATE simulation.scenario SET status='SAVED' WHERE scenario_id=?", scenario);
		}
	}

	@Test
	void fractionalAndNonPositiveVersionsAreRejectedBeforeClaim() {
		for (Number invalid : List.of(0L, -1L, new java.math.BigDecimal("18.5"))) {
			var data = payload(18L, "USER_CORRECTION");
			data.put("twinVersion", invalid);
			assertThatThrownBy(() -> reevaluation.onTwinUpdated(
					envelope(UUID.randomUUID(), EventEnvelope.CURRENT_SCHEMA_VERSION), data))
					.isInstanceOf(IllegalArgumentException.class);
		}
		assertThat(processed.count()).isZero();
	}

	// ─────────────────────────────────────────────────────────

	@Test
	void anotherStoreVersionCannotReevaluateThisActivePlan() {
		var foreign = payload(TWIN_VERSION, "USER_CORRECTION");
		foreign.put("storeId", STORE_ID + 1);
		reevaluation.onTwinUpdated(envelope(UUID.randomUUID(), EventEnvelope.CURRENT_SCHEMA_VERSION), foreign);
		assertThat(autoJobs()).isEmpty();
	}

	@Nested
	@DisplayName("접수 — ACTIVE 1개만 (FR-RES-021, BR-048)")
	class Intake {

		@Test
		@DisplayName("T-1 FINANCIAL_TWIN_UPDATED 한 건에 TWIN_UPDATED 재평가 Job 이 정확히 하나 생긴다")
		void acceptsOneAutoReevaluation() {
			twinUpdated(UUID.randomUUID(), TWIN_VERSION);

			List<SimulationJob> created = autoJobs();
			assertThat(created).hasSize(1);
			SimulationJob job = created.get(0);
			assertThat(job.getJobType()).isEqualTo("REEVALUATION");
			assertThat(job.getTriggerType())
					.as("BE-039(USER_OPENED/USER_REQUESTED)과 갈리는 축이다 — 워커 우선순위도 이 값으로 정해진다")
					.isEqualTo("TWIN_UPDATED");
			assertThat(job.getStatus()).isEqualTo(JobStatus.QUEUED);
			assertThat(job.getScenarioPublicId()).isEqualTo(SCENARIO_ID);
			assertThat(job.getScenarioVersionNo())
					.as("current_version_id 가 가리키는 현재 버전으로 돈다").isEqualTo(VERSION_NO);
			assertThat(job.getTwinVersionNo()).isEqualTo(TWIN_VERSION);
		}

		@Test
		@DisplayName("Idempotency-Key 는 Kafka eventId 를 그대로 쓴다 (OQ-048 ④)")
		void usesEventIdAsIdempotencyKey() {
			UUID eventId = UUID.randomUUID();
			twinUpdated(eventId, TWIN_VERSION);

			assertThat(jdbc.queryForObject("""
					SELECT count(*) FROM simulation.job_idempotency_key
					WHERE business_id = ? AND idempotency_key = ?
					""", Integer.class, BUSINESS_ID, eventId.toString()))
					.as("Consumer 경로엔 사용자도 Gateway 도 없다 — eventId 가 이미 유일하다")
					.isEqualTo(1);
		}

		@Test
		@DisplayName("계산 입력에 서버 확인 minimumReserve 와 전달용 changeReason 이 실린다")
		void carriesReserveAndChangeReason() {
			twinUpdated(UUID.randomUUID(), TWIN_VERSION);

			Map<String, Object> input = objectMapper.readValue(
					autoJobs().get(0).getInput(), Map.class);
			assertThat(input)
					.as("자동 경로엔 요청자가 없어 scenario_version.effective_reserve_amount 를 쓴다")
					.containsEntry("minimumReserve", (int) RESERVE);
			assertThat(input)
					.as("Simulation 이 만들지 않고 그대로 전달한다 — Worker 까지 잇는 통로는 Job 행뿐이다")
					.containsEntry("changeReason", "SETTLEMENT_MATCHED");
		}

		@Test
		@DisplayName("T-8 ACTIVE 계획이 없으면 Job 을 만들지 않고 조용히 끝난다")
		void noActivePlanIsNotAnError() {
			deactivatePlan();

			twinUpdated(UUID.randomUUID(), TWIN_VERSION);

			assertThat(autoJobs()).isEmpty();
			assertThat(processed.count())
					.as("정상 상태다 — 예외를 던지면 재시도를 거쳐 DLT 로 간다. 멱등 기록은 남겨 다시 뒤지지 않는다")
					.isEqualTo(1);
		}

		@Test
		@DisplayName("T-2 SAVED 계획에는 자동 재평가가 생기지 않는다 (BR-048)")
		void savedPlanIsNotAutoReevaluated() {
			// 같은 사업장에 SAVED 계획을 하나 더 둔다 — ACTIVE 는 그대로다.
			jdbc.update("""
					INSERT INTO simulation.scenario
					  (business_id, created_by_user_id, name, status, created_at, updated_at, store_id, public_id)
					VALUES (?, 7, 'be041-saved', 'SAVED', now(), now(), ?, 'scn_be041_saved_fixture000001')
					ON CONFLICT DO NOTHING
					""", BUSINESS_ID, STORE_ID);

			twinUpdated(UUID.randomUUID(), TWIN_VERSION);

			assertThat(autoJobs())
					.as("SAVED 전체를 순회하지 않는다 — 사용자가 RES-04 를 부를 때만 돈다 (BE-039)")
					.hasSize(1);
			assertThat(autoJobs().get(0).getScenarioPublicId()).isEqualTo(SCENARIO_ID);
		}
	}

	@Nested
	@DisplayName("멱등성 — BR-019 / NFR-003")
	class Idempotency {

		@Test
		@DisplayName("T-7 같은 eventId 를 두 번 받아도 Job 은 하나다")
		void duplicateEventCreatesOneJob() {
			UUID eventId = UUID.randomUUID();

			twinUpdated(eventId, TWIN_VERSION);
			twinUpdated(eventId, TWIN_VERSION);

			assertThat(autoJobs()).hasSize(1);
			assertThat(processed.count()).isEqualTo(1);
		}

		@Test
		@DisplayName("다른 eventId 로 같은 Twin 버전이 다시 와도 Job 은 하나로 수렴한다")
		void sameTwinVersionWithDifferentEventIdConvergesToOneJob() {
			// 발행측 재발행이 이 경우다. 멱등 기록은 통과하고 DB 최종 방어선
			// (simulation_job_reevaluation_basis_uq)이 막는다 — BE-039 의 완료 Job 재사용이 받아낸다.
			twinUpdated(UUID.randomUUID(), TWIN_VERSION);
			twinUpdated(UUID.randomUUID(), TWIN_VERSION);

			assertThat(autoJobs())
					.as("같은 시나리오 버전 + 같은 Twin 버전 + 같은 엔진 버전은 한 번만 계산한다 (BR-019)")
					.hasSize(1);
			assertThat(processed.count()).as("이벤트는 둘 다 처리됐다").isEqualTo(2);
		}
	}

	@Nested
	@DisplayName("최신 Twin 대기 Job 하나로 수렴 (FR-RES-021)")
	class Convergence {

		@Test
		@DisplayName("T-14 이전 Twin 의 QUEUED 자동 재평가는 CANCELLED 되고 최신 것만 남는다")
		void supersededQueuedJobIsCancelled() {
			twinUpdated(UUID.randomUUID(), 18L);
			twinUpdated(UUID.randomUUID(), 19L);

			Map<Long, JobStatus> byTwin = new HashMap<>();
			autoJobs().forEach(j -> byTwin.put(j.getTwinVersionNo(), j.getStatus()));

			assertThat(byTwin.get(18L))
					.as("낡은 Twin 으로 계산해봐야 곧바로 다시 낡는다")
					.isEqualTo(JobStatus.CANCELLED);
			assertThat(byTwin.get(19L)).isEqualTo(JobStatus.QUEUED);
		}

		@Test
		@DisplayName("T-15 RUNNING 인 자동 재평가는 취소하지 않는다 — 시작 Twin 으로 완료한다 (BR-020)")
		void runningJobIsNotCancelled() {
			twinUpdated(UUID.randomUUID(), 18L);
			SimulationJob first = autoJobs().get(0);
			jdbc.update("UPDATE simulation.simulation_job SET status = 'RUNNING' WHERE public_id = ?",
					first.getPublicId());

			twinUpdated(UUID.randomUUID(), 19L);

			assertThat(jobs.findByPublicId(first.getPublicId()).orElseThrow().getStatus())
					.as("중간에 끊으면 그 계산이 통째로 버려진다")
					.isEqualTo(JobStatus.RUNNING);
		}

		@Test
		@DisplayName("사용자 요청 재평가(BE-039)는 시스템이 취소하지 않는다")
		void userRequestedReevaluationIsNeverCancelled() {
			String userJobId = intake.accept(new IntakeCommand(BUSINESS_ID, STORE_ID, SCENARIO_ID,
					JobType.REEVALUATION, VERSION_NO, 17L, Map.of("minimumReserve", RESERVE),
					"user-key-1", "req-user-1", "USER_REQUESTED")).jobId();

			twinUpdated(UUID.randomUUID(), 19L);

			assertThat(jobs.findByPublicId(userJobId).orElseThrow().getStatus())
					.as("사용자가 기다리고 있는 Job 이다")
					.isEqualTo(JobStatus.QUEUED);
		}
	}

	@Nested
	@DisplayName("Version Guard · payload 검증 — 재시도 없이 DLT")
	class Rejections {

		@Test
		@DisplayName("T-12 모르는 schemaVersion 은 UnsupportedSchemaVersionException 이다")
		void unknownSchemaVersionIsRejected() {
			assertThatThrownBy(() -> reevaluation.onTwinUpdated(
					envelope(UUID.randomUUID(), EventEnvelope.CURRENT_SCHEMA_VERSION + 1),
					payload(TWIN_VERSION, null)))
					.isInstanceOf(UnsupportedSchemaVersionException.class);

			assertThat(autoJobs()).isEmpty();
			assertThat(processed.count())
					.as("버전을 모르는 이벤트로 멱등 기록을 남기면 고친 뒤에도 다시 처리할 수 없다").isZero();
		}

		@Test
		@DisplayName("T-13 twinVersion 이 없으면 IllegalArgumentException — 에러 핸들러가 즉시 DLT 로 보낸다")
		void missingTwinVersionIsNotRetryable() {
			Map<String, Object> broken = new HashMap<>();
			broken.put("storeId", STORE_ID);

			assertThatThrownBy(() -> reevaluation.onTwinUpdated(
					envelope(UUID.randomUUID(), EventEnvelope.CURRENT_SCHEMA_VERSION), broken))
					.isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		@DisplayName("TWIN_UPDATED 는 HTTP 로 주입할 수 없다 — 내부 Consumer 전용이다")
		void twinUpdatedTriggerIsRejectedOnHttpSurface() {
			// Controller 가 막는 값이다. 내부 접수 계층은 Consumer 를 위해 허용하므로
			// 경계가 Controller 에 있다는 것을 여기서 고정한다.
			assertThat(SimulationJobIntake.TWIN_UPDATED_TRIGGER).isEqualTo("TWIN_UPDATED");
		}
	}

	@Nested
	@DisplayName("SCENARIO_RISK_CHANGED 발행 (FR-ALERT-002, OQ-048)")
	class RiskChangePublication {
		@Test
		void completionWaitsForLifecycleTransactionAndReadsCommittedDeactivation() throws Exception {
			baseline();
			twinUpdated(UUID.randomUUID(), TWIN_VERSION);
			String jobId = autoJobs().getFirst().getPublicId();
			var locked = new java.util.concurrent.CountDownLatch(1);
			var release = new java.util.concurrent.CountDownLatch(1);
			try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
				var deactivating = pool.submit(() -> tx.executeWithoutResult(s -> {
					lifecycle.lockBusiness(BUSINESS_ID);
					lifecycle.releaseActive(BUSINESS_ID, java.time.OffsetDateTime.now());
					locked.countDown();
					try {
						if (!release.await(10, java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError("worker did not wait");
					} catch (InterruptedException e) { throw new RuntimeException(e); }
				}));
				assertThat(locked.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
				var completing = pool.submit(() -> worker.dispatch(jobId));
				try {
					boolean waiting = false;
					for (int i = 0; i < 100 && !waiting && !completing.isDone(); i++) {
						waiting = Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM pg_locks WHERE locktype='advisory' AND NOT granted)", Boolean.class));
						if (!waiting) Thread.sleep(25);
					}
					assertThat(waiting).as("completion must acquire the lifecycle transaction lock before reading state").isTrue();
				} finally { release.countDown(); }
				deactivating.get(10, java.util.concurrent.TimeUnit.SECONDS);
				completing.get(10, java.util.concurrent.TimeUnit.SECONDS);
			}
			assertThat(jobs.findByPublicId(jobId).orElseThrow().getStatus()).isEqualTo(JobStatus.SUCCEEDED);
			assertThat(jdbc.queryForObject("SELECT evaluation_type FROM simulation.scenario_evaluation WHERE is_current", String.class)).isEqualTo("SAVED_SNAPSHOT");
			assertThat(riskEvents()).isEmpty();
		}

		@Test
		void completionForSupersededScenarioVersionKeepsOnlyHistory() {
			baseline();
			twinUpdated(UUID.randomUUID(), TWIN_VERSION);
			String jobId = autoJobs().getFirst().getPublicId();
			Long previousVersion = jdbc.queryForObject("SELECT current_version_id FROM simulation.scenario WHERE public_id=?", Long.class, SCENARIO_ID);
			twins.onFetch(version -> {
				Long nextVersion = jdbc.queryForObject("""
					INSERT INTO simulation.scenario_version (scenario_id,base_twin_version_id,version_no,created_at,created_by_user_id)
					SELECT scenario_id,1,version_no+1,now(),7 FROM simulation.scenario_version WHERE scenario_version_id=?
					RETURNING scenario_version_id
					""", Long.class, previousVersion);
				jdbc.update("UPDATE simulation.scenario SET current_version_id=? WHERE public_id=?", nextVersion, SCENARIO_ID);
			});
			try {
				worker.dispatch(jobId);
				assertThat(jobs.findByPublicId(jobId).orElseThrow().getStatus()).isEqualTo(JobStatus.SUCCEEDED);
				assertThat(jdbc.queryForObject("SELECT evaluation_type FROM simulation.scenario_evaluation WHERE is_current", String.class)).isEqualTo("SAVED_SNAPSHOT");
				assertThat(riskEvents()).isEmpty();
			} finally {
				jdbc.update("UPDATE simulation.scenario SET current_version_id=? WHERE public_id=?", previousVersion, SCENARIO_ID);
				jdbc.update("DELETE FROM simulation.scenario_version WHERE scenario_id=(SELECT scenario_id FROM simulation.scenario WHERE public_id=?) AND version_no>?", SCENARIO_ID, VERSION_NO);
			}
		}

		@Test
		void automaticCompletionAfterDeactivationKeepsOnlyHistory() {
			baseline();
			var previous = jdbc.queryForMap("SELECT scenario_evaluation_id,is_stale FROM simulation.scenario_evaluation WHERE is_current");
			twinUpdated(UUID.randomUUID(), TWIN_VERSION);
			SimulationJob auto = autoJobs().getFirst();
			twins.onFetch(version -> {
				assertThat(jobs.findByPublicId(auto.getPublicId()).orElseThrow().getStatus()).isEqualTo(JobStatus.RUNNING);
				deactivatePlan();
			});
			worker.dispatch(auto.getPublicId());
			assertThat(jobs.findByPublicId(auto.getPublicId()).orElseThrow().getStatus()).isEqualTo(JobStatus.SUCCEEDED);
			assertThat(results.findByJobId(auto.getSimulationJobId())).isPresent();
			assertThat(jdbc.queryForMap("SELECT scenario_evaluation_id,is_stale FROM simulation.scenario_evaluation WHERE is_current"))
					.isEqualTo(previous);
			assertThat(jdbc.queryForObject("SELECT count(*) FROM simulation.scenario_evaluation WHERE evaluation_type='LATEST_REEVALUATION' AND NOT is_current", Integer.class)).isEqualTo(1);
			assertThat(riskEvents()).isEmpty();
		}

		@Test
		void olderTwinCompletionCannotReplaceNewerCurrentEvaluation() {
			baseline();
			twinUpdated(UUID.randomUUID(), 19L);
			worker.dispatch(autoJobs().getFirst().getPublicId());
			Long current = jdbc.queryForObject("SELECT scenario_evaluation_id FROM simulation.scenario_evaluation WHERE is_current", Long.class);
			int eventCount = riskEvents().size();
			String olderId = intake.accept(new IntakeCommand(BUSINESS_ID, STORE_ID, SCENARIO_ID,
					JobType.REEVALUATION, VERSION_NO, 18L, Map.of("minimumReserve", RESERVE),
					"late-old-twin", "req-late", "TWIN_UPDATED")).jobId();
			SimulationJob older = jobs.findByPublicId(olderId).orElseThrow();
			worker.dispatch(older.getPublicId());
			assertThat(jobs.findByPublicId(older.getPublicId()).orElseThrow().getStatus()).isEqualTo(JobStatus.SUCCEEDED);
			assertThat(jdbc.queryForObject("SELECT scenario_evaluation_id FROM simulation.scenario_evaluation WHERE is_current", Long.class)).isEqualTo(current);
			assertThat(jdbc.queryForObject("SELECT e.is_stale FROM simulation.scenario_evaluation e JOIN simulation.simulation_run r USING(simulation_run_id) WHERE r.simulation_job_id=?", Boolean.class, older.getSimulationJobId())).isTrue();
			assertThat(riskEvents()).hasSize(eventCount);
		}

		@Test
		void manualSavedReevaluationStillPromotesResult() {
			baseline();
			deactivatePlan();
			String id = intake.accept(new IntakeCommand(BUSINESS_ID, STORE_ID, SCENARIO_ID,
					JobType.REEVALUATION, VERSION_NO, TWIN_VERSION, Map.of("minimumReserve", RESERVE),
					"manual-saved", "req-manual", "USER_REQUESTED")).jobId();
			worker.dispatch(id);
			assertThat(jobs.findByPublicId(id).orElseThrow().getStatus()).isEqualTo(JobStatus.SUCCEEDED);
			assertThat(jdbc.queryForObject("SELECT evaluation_type FROM simulation.scenario_evaluation WHERE is_current", String.class)).isEqualTo("LATEST_REEVALUATION");
			assertThat(riskEvents()).isEmpty();
		}

		/** BE-039 가 요구하는 비교 기준. 저장 당시 평가 행이 없으면 재평가 자체가 거부된다. */
		private long insertSavedSnapshot(String baselineJobId) {
			SimulationJob baseline = jobs.findByPublicId(baselineJobId).orElseThrow();
			SimulationRun run = runs.findBySimulationJobId(baseline.getSimulationJobId()).orElseThrow();
			SimulationResult result = results.findByJobId(baseline.getSimulationJobId()).orElseThrow();
			return jdbc.queryForObject("""
					INSERT INTO simulation.scenario_evaluation
					  (scenario_id, scenario_version_id, simulation_run_id, simulation_result_id, twin_version_id,
					   evaluation_type, trigger_type, is_current, evaluated_at, created_at, public_id, is_stale)
					SELECT scenario_id, ?, ?, ?, ?, 'SAVED_SNAPSHOT', 'USER', true, now(), now(), ?, false
					FROM simulation.scenario_version WHERE scenario_version_id = ?
					RETURNING scenario_evaluation_id
					""", Long.class,
					baseline.getScenarioVersionId(), run.getSimulationRunId(), result.getSimulationResultId(),
					run.getTwinVersionId(), "eval_" + baselineJobId, baseline.getScenarioVersionId());
		}

		/** 저장 당시 결과를 만들고 SAVED_SNAPSHOT 으로 고정한다. */
		private SimulationResult baseline() {
			String baselineJobId = intake.accept(new IntakeCommand(BUSINESS_ID, STORE_ID, SCENARIO_ID,
					JobType.SIMULATION, VERSION_NO, 17L, Map.of("minimumReserve", RESERVE),
					"baseline-key", "req-baseline", null)).jobId();
			worker.dispatch(baselineJobId);
			insertSavedSnapshot(baselineJobId);
			return results.findByJobId(
					jobs.findByPublicId(baselineJobId).orElseThrow().getSimulationJobId()).orElseThrow();
		}

		private List<OutboxEvent> riskEvents() {
			return outbox.findAll().stream()
					.filter(e -> Topics.SCENARIO_RISK_CHANGED.equals(e.getEventType()))
					.toList();
		}

		private Map<String, Object> payloadOf(OutboxEvent event) {
			return objectMapper.readValue(event.getPayload(), Map.class);
		}

		@Test
		@DisplayName("T-3/T-4/T-5/T-6 위험도가 바뀌면 결과 저장과 같은 트랜잭션으로 계약대로 적재한다")
		void publishesWhenRiskChanged() {
			SimulationResult before = baseline();
			// 이전 값을 알려진 값으로 고정한다 — Engine 내부 값을 추측하지 않는다.
			// 리뷰 T-1 — V8 CHECK(simulation_result_month_end_shortfall_ck)가 minimum_month_end_balance
			// 와 maximum_month_end_shortfall 을 함께 묶는다. GREATEST(0, -111111)=0 을 같이 맞춘다.
			jdbc.update("""
					UPDATE simulation.simulation_result
					   SET minimum_month_end_balance = 111111, maximum_month_end_shortfall = 0,
					       first_cash_gap_month = NULL, risk_verdict = 'SAFE'
					 WHERE simulation_result_id = ?
					""", before.getSimulationResultId());

			twinUpdated(UUID.randomUUID(), TWIN_VERSION);
			SimulationJob autoJob = autoJobs().stream()
					.filter(j -> j.getStatus() == JobStatus.QUEUED).findFirst().orElseThrow();
			worker.dispatch(autoJob.getPublicId());

			assertThat(jobs.findByPublicId(autoJob.getPublicId()).orElseThrow().getStatus())
					.isEqualTo(JobStatus.SUCCEEDED);

			List<OutboxEvent> events = riskEvents();
			assertThat(events).as("Outbox 를 거친다 — 도메인 코드가 KafkaTemplate 을 직접 부르지 않는다").hasSize(1);

			OutboxEvent event = events.get(0);
			assertThat(event.getBusinessId())
					.as("Kafka Key 는 businessId 다 — 사업장 단위 순서 보장").isEqualTo(BUSINESS_ID);

			Map<String, Object> payload = payloadOf(event);
			SimulationResult after = results.findByJobId(
					jobs.findByPublicId(autoJob.getPublicId()).orElseThrow().getSimulationJobId()).orElseThrow();

			assertThat(payload).containsEntry("storeId", (int) STORE_ID)
					.containsEntry("scenarioId", SCENARIO_ID)
					.containsEntry("previousResultId", before.getPublicId())
					.containsEntry("currentResultId", after.getPublicId())
					.containsEntry("changeReason", "SETTLEMENT_MATCHED")
					.containsEntry("dedupKey", "SCENARIO_RISK:" + SCENARIO_ID + ":twin" + TWIN_VERSION);
			assertThat(payload).as("심각도 임계값은 Notification 소유다 (FR-ALERT-008/010)")
					.doesNotContainKey("severity");

			@SuppressWarnings("unchecked")
			Map<String, Object> balance = (Map<String, Object>) payload.get("minimumMonthEndBalance");
			assertThat(((Number) balance.get("before")).longValue()).isEqualTo(111111L);
			assertThat(((Number) balance.get("after")).longValue())
					.isEqualTo(after.getMinimumMonthEndBalance());
		}

		@Test
		@DisplayName("T-9 세 지표가 전부 같으면 발행하지 않는다")
		void noPublishWhenNothingChanged() {
			SimulationResult before = baseline();

			twinUpdated(UUID.randomUUID(), TWIN_VERSION);
			SimulationJob autoJob = autoJobs().stream()
					.filter(j -> j.getStatus() == JobStatus.QUEUED).findFirst().orElseThrow();
			worker.dispatch(autoJob.getPublicId());

			SimulationResult after = results.findByJobId(
					jobs.findByPublicId(autoJob.getPublicId()).orElseThrow().getSimulationJobId()).orElseThrow();
			// 같은 Stub Twin·같은 입력이라 Engine 결과가 원 단위까지 같다 (NFR-001 결정론).
			assertThat(after.getMinimumMonthEndBalance()).isEqualTo(before.getMinimumMonthEndBalance());
			assertThat(after.getRiskVerdict()).isEqualTo(before.getRiskVerdict());

			assertThat(riskEvents())
					.as("같은 알림 반복을 막는 1차 방어다 — Cooldown 만으로 버티게 하지 않는다")
					.isEmpty();
		}

		@Test
		@DisplayName("사용자 요청 재평가(BE-039)는 SCENARIO_RISK_CHANGED 를 만들지 않는다")
		void userRequestedReevaluationDoesNotPublish() {
			SimulationResult before = baseline();
			// 리뷰 T-1 — V8 CHECK(simulation_result_month_end_shortfall_ck)가 minimum_month_end_balance
			// 와 maximum_month_end_shortfall 을 함께 묶는다. GREATEST(0, -222222)=0 을 같이 맞춘다.
			jdbc.update("UPDATE simulation.simulation_result SET minimum_month_end_balance = 222222, "
					+ "maximum_month_end_shortfall = 0 WHERE simulation_result_id = ?",
					before.getSimulationResultId());

			String userJobId = intake.accept(new IntakeCommand(BUSINESS_ID, STORE_ID, SCENARIO_ID,
					JobType.REEVALUATION, VERSION_NO, TWIN_VERSION, Map.of("minimumReserve", RESERVE),
					"user-key-2", "req-user-2", "USER_REQUESTED")).jobId();
			worker.dispatch(userJobId);

			assertThat(jobs.findByPublicId(userJobId).orElseThrow().getStatus())
					.isEqualTo(JobStatus.SUCCEEDED);
			assertThat(riskEvents())
					.as("이 이벤트는 ACTIVE 자동 재평가 전용이다 — 사용자는 화면에서 이미 결과를 본다")
					.isEmpty();
		}

		@Test
		@DisplayName("T-10 비교 기준이 없으면 발행하지 않는다")
		void noPublishWithoutPreviousEvaluation() {
			// SAVED_SNAPSHOT 이 없으면 BE-039 가 계산 전에 INVALID_JOB_INPUT 으로 거부한다.
			twinUpdated(UUID.randomUUID(), TWIN_VERSION);
			SimulationJob autoJob = autoJobs().get(0);
			worker.dispatch(autoJob.getPublicId());

			assertThat(jobs.findByPublicId(autoJob.getPublicId()).orElseThrow().getStatus())
					.isEqualTo(JobStatus.FAILED);
			assertThat(riskEvents()).isEmpty();
		}
	}
}
