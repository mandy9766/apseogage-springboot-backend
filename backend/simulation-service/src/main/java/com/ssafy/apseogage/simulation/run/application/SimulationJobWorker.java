package com.ssafy.apseogage.simulation.run.application;

import com.ssafy.apseogage.simulation.backtest.application.BacktestExecutor;
import com.ssafy.apseogage.simulation.backtest.application.BacktestResponseAssembler;
import com.ssafy.apseogage.simulation.backtest.infrastructure.BacktestSeedDataset;
import com.ssafy.apseogage.simulation.backtest.domain.LeakageGuard;
import com.ssafy.apseogage.simulation.backtest.infrastructure.JdbcBacktestRunRepository;
import com.ssafy.apseogage.simulation.backtest.infrastructure.JdbcBacktestTimelineRepository;
import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardSnapshotRepository;
import com.ssafy.apseogage.simulation.common.api.PublicId;
import com.ssafy.apseogage.simulation.common.web.RequestIdFilter;
import com.ssafy.apseogage.simulation.engine.application.TwinSnapshotPort;
import com.ssafy.apseogage.simulation.engine.application.TwinSnapshotPort.ProjectionInputs;
import com.ssafy.apseogage.simulation.engine.application.TwinSnapshotPort.TwinNotFoundException;
import com.ssafy.apseogage.simulation.engine.application.TwinSnapshotPort.TwinUnavailableException;
import com.ssafy.apseogage.simulation.engine.domain.CashflowEntry;
import com.ssafy.apseogage.simulation.engine.domain.CauseAttribution;
import com.ssafy.apseogage.simulation.engine.domain.ComparisonDelta;
import com.ssafy.apseogage.simulation.engine.domain.DailyLedger;
import com.ssafy.apseogage.simulation.engine.domain.GoalEvaluation;
import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyGoals;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyProjection;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyProjectionInput;
import com.ssafy.apseogage.simulation.engine.domain.MonthlyRisk;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import com.ssafy.apseogage.simulation.engine.domain.SimulationEngine;
import com.ssafy.apseogage.simulation.engine.domain.TwelveMonthSummary;
import com.ssafy.apseogage.simulation.optimization.application.OptimizationJobExecutor;
import com.ssafy.apseogage.simulation.optimization.domain.AutoPlacementSearch;
import com.ssafy.apseogage.simulation.optimization.domain.CandidateEvaluator;
import com.ssafy.apseogage.simulation.optimization.domain.LexicographicRanking.PlacementAssignment;
import com.ssafy.apseogage.simulation.optimization.application.PlanNarrationPort;
import com.ssafy.apseogage.simulation.optimization.infrastructure.JdbcOptimizationRunRepository;
import com.ssafy.apseogage.simulation.reevaluation.application.ScenarioRiskChangePublisher;
import com.ssafy.apseogage.simulation.reevaluation.domain.ScenarioRiskChange;
import com.ssafy.apseogage.simulation.run.domain.JobFailure;
import com.ssafy.apseogage.simulation.run.domain.JobStage;
import com.ssafy.apseogage.simulation.run.domain.ProgressUnit;
import com.ssafy.apseogage.simulation.run.domain.SimulationJob;
import com.ssafy.apseogage.simulation.run.domain.SimulationResult;
import com.ssafy.apseogage.simulation.run.domain.SimulationRun;
import com.ssafy.apseogage.simulation.run.domain.SimulationTimeline;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationJobRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationResultRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationRunRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationTimelineBatchWriter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Worker Coordinator — 접수된 Job 을 선점하고 끝까지 실행한다
 * (Spec 2026-09-09-inf-004-simulation-job-worker-execution, 계약 §INF-004).
 *
 * <p>순서는 고정이다:
 * <pre>
 *   claim (QUEUED→RUNNING, attempt+1, lease)      ← DB 조건부 UPDATE 가 심판
 *   PREPARING   입력 해석 · Twin 1회 조회          ← 취소·Timeout 확인
 *   CALCULATING Engine 실행 (unit=PERIOD)          ← 취소·Timeout 확인
 *   SAVING      Run + Result + SUCCEEDED 한 트랜잭션  ← 취소가 먼저 확정됐으면 rollback
 *   다음 QUEUED dispatch (같은 사업장)
 * </pre>
 *
 * <p><b>모든 쓰기는 (workerId, attemptNo) 로 검증된다.</b> heartbeat 가 0 을 돌려주면 lease 를 잃은
 * 것이고, 이 실행의 결과는 어디에도 쓰이지 않는다 — 다른 워커가 이미 다시 잡았다.
 *
 * <p>Timeout 은 두 겹이다. 확인 지점마다 마감을 보고(협력적), heartbeat 스레드가 마감을 넘긴 실행을
 * FAILED 로 확정하고 인터럽트한다(강제). Engine 이 멈춰도 Job 이 RUNNING 에 영원히 남지 않는다.
 *
 * <p>로그에는 requestId·jobId·businessId·workerId·attempt 만 싣는다. 입력 원문·금융 원본은 싣지 않는다 (NFR-024, NFR-032).
 */
@Service
public class SimulationJobWorker {

	private static final Logger log = LoggerFactory.getLogger(SimulationJobWorker.class);
	private static final ZoneId KST = ZoneId.of("Asia/Seoul");
	// 관점별 저장 상한 — OPT-02 plans[] 관점당 상위 10개(FR-OPT-008, 2026-09-24). 탐색이 이미 관점별
	// 상위 10개만 들고 오므로 저장소의 자르기는 방어선이다. 예전 K=20 은 유사 후보 제거 여유분이었다.
	private static final int OPTIMIZATION_CANDIDATE_STORAGE_LIMIT = 10;
	/** 탐색 중 취소 확인 주기 — 후보마다 DB를 보지 않기 위한 상한이다 ({@link #cancelSignal}). */
	private static final long CANCEL_POLL_INTERVAL_MILLIS = 1_000L;

	/** AI-005 — 탐색 결과 커밋 뒤에 추천안 설명을 채운다. */
	private final PlanNarrationPort planNarrations;

	private final SimulationJobRepository jobs;
	private final SimulationRunRepository runs;
	private final SimulationResultRepository results;
	private final SimulationTimelineBatchWriter timelines;
	private final TwinSnapshotPort twins;
	private final JdbcCardSnapshotRepository cards;
	private final SimulationEngine engine = new SimulationEngine();
	private final TransactionTemplate tx;
	private final ObjectMapper objectMapper;
	private final Clock clock;
	private final JobWorkerProperties props;
	private final Executor pool;
	private final ScheduledExecutorService heartbeats;
	private final MeterRegistry meters;
	private final String workerId;
	private final JdbcTemplate jdbc;
	private final int causeAttributionMaxCards;
	private final long optimizationNMax;
	private final long optimizationNFloor;
	/** BE-041 — ACTIVE 자동 재평가의 위험도 변화 발행. 결과 저장과 같은 트랜잭션에서 부른다. */
	private final ScenarioRiskChangePublisher riskChangePublisher;

	private final AtomicInteger running = new AtomicInteger();

	public SimulationJobWorker(SimulationJobRepository jobs, SimulationRunRepository runs,
			SimulationResultRepository results, SimulationTimelineBatchWriter timelines,
			TwinSnapshotPort twins, JdbcCardSnapshotRepository cards, TransactionTemplate tx,
			ObjectMapper objectMapper, Clock clock, JobWorkerProperties props,
			@Qualifier(JobWorkerConfig.EXECUTOR) Executor pool,
			@Qualifier(JobWorkerConfig.HEARTBEAT) ScheduledExecutorService heartbeats,
			MeterRegistry meters,
			@Value("${apseogage.job.worker-id:${spring.application.name:simulation}-${random.uuid}}")
			String workerId,
			JdbcTemplate jdbc,
			// BE-025, Spec 2026-09-11-baseline-plan-comparison §예외상황 5 — leave-one-out 은
			// 카드 N 장에 N+2 회 엔진을 돈다. BE-025-1 로 카드 전개가 붙어 이제 실제로 도달한다.
			@Value("${apseogage.simulation.cause-attribution.max-cards:50}") int causeAttributionMaxCards,
			@Value("${apseogage.optimization.n-max:1000000}") long optimizationNMax,
			@Value("${apseogage.optimization.n-floor:20}") long optimizationNFloor,
			// BE-041, Spec 2026-09-14-be041-active-auto-reevaluation §구현범위 8~9.
			ScenarioRiskChangePublisher riskChangePublisher,
			// AI-005, Spec 2026-09-16-plan-tradeoff-explanation. 탐색 결과가 커밋된 뒤에
			// 추천안 설명을 채운다 — 실패해도 Job 을 뒤집지 않는다.
			Optional<PlanNarrationPort> planNarrations) {
		this.planNarrations = planNarrations.orElse(PlanNarrationPort.DISABLED);
		this.jobs = jobs;
		this.runs = runs;
		this.results = results;
		this.timelines = timelines;
		this.twins = twins;
		this.cards = cards;
		this.tx = tx;
		this.objectMapper = objectMapper;
		this.clock = clock;
		this.props = props;
		this.pool = pool;
		this.heartbeats = heartbeats;
		this.meters = meters;
		this.workerId = workerId;
		this.jdbc = jdbc;
		this.causeAttributionMaxCards = causeAttributionMaxCards;
		this.optimizationNMax = optimizationNMax;
		this.optimizationNFloor = optimizationNFloor;
		this.riskChangePublisher = riskChangePublisher;
		meters.gauge("simulation_jobs_running", running);
	}

	// ─────────────────────────────────────────────────────────
	// 진입점
	// ─────────────────────────────────────────────────────────

	/**
	 * 실행 신호. Consumer 가 부른다. 풀이 꽉 차 거절되면 잃어도 된다 —
	 * Job 은 QUEUED 로 남아 있고 {@link #dispatchNextFor} 스윕이 다시 집는다.
	 */
	public void dispatch(String publicId) {
		try {
			pool.execute(() -> runIfClaimed(publicId));
		} catch (RejectedExecutionException full) {
			log.warn("워커 풀이 가득 차 실행 신호를 미룬다 — 스윕이 다시 집는다 jobId={}", publicId);
			meters.counter("simulation_job_dispatch_rejected_total").increment();
		}
	}

	/**
	 * 같은 사업장의 다음 QUEUED 를 우선순위대로 하나 고른다 (계약 §INF-004 우선순위).
	 * 사업장당 하나 규칙에 밀려 선점에 실패한 Job 은 Kafka 메시지가 이미 소비됐으므로 이 경로만이 그것을 살린다.
	 *
	 * @return 실행 신호를 냈으면 true
	 */
	public boolean dispatchNextFor(long businessId) {
		List<SimulationJob> next = jobs.findNextQueued(businessId, Limit.of(1));
		if (next.isEmpty()) {
			return false;
		}
		dispatch(next.get(0).getPublicId());
		return true;
	}

	public String workerId() {
		return workerId;
	}

	public int runningCount() {
		return running.get();
	}

	// ─────────────────────────────────────────────────────────
	// 실행
	// ─────────────────────────────────────────────────────────

	void runIfClaimed(String publicId) {
		Instant now = clock.instant();
		int claimed;
		try {
			claimed = tx.execute(s -> jobs.claimForRun(publicId, workerId,
					now.plus(props.leaseDuration()), now));
		} catch (DataIntegrityViolationException oneRunningPerBusiness) {
			// 다른 워커가 같은 사업장의 다른 Job 을 먼저 잡았다. 그 Job 이 끝나면 다음 dispatch 가 이걸 집는다.
			log.info("사업장에 이미 RUNNING 이 있어 선점하지 않는다 jobId={}", publicId);
			return;
		}
		if (claimed == 0) {
			log.debug("선점 실패 — 이미 실행 중·종료됨·사업장 점유 jobId={}", publicId);
			return;
		}

		SimulationJob job = jobs.findByPublicId(publicId).orElseThrow();
		running.incrementAndGet();
		try {
			execute(job);
		} finally {
			running.decrementAndGet();
			// 이 사업장의 대기 Job 을 바로 이어서 돌린다. 여기서 안 하면 스윕 주기만큼 늦는다.
			try {
				dispatchNextFor(job.getBusinessId());
			} catch (RuntimeException e) {
				log.warn("다음 Job dispatch 실패 — 스윕이 다시 시도한다 businessId={}", job.getBusinessId(), e);
			}
		}
	}

	private void execute(SimulationJob job) {
		// The committed intake Outbox survives executor threads and lease recovery.
		// Never inherit the unrelated scheduler/HTTP caller's requestId.
		var traces = jdbc.queryForList("""
				select payload->>'requestId' as request_id from simulation.outbox_event
				where aggregate_type='SIMULATION_JOB' and aggregate_id=? and business_id=?
				and event_type='SIMULATION_JOB_REQUESTED' order by occurred_at, event_id limit 1
				""", job.getPublicId(), job.getBusinessId());
		String requestId = traces.isEmpty() ? null : (String) traces.getFirst().get("request_id");
		try (var trace = com.ssafy.apseogage.simulation.common.web.JobTraceScope.open(requestId, job.getPublicId())) {
			executeTraced(job);
		}
	}

	private void executeTraced(SimulationJob job) {
		String publicId = job.getPublicId();
		int attempt = job.getAttemptNo();
		Instant startedAt = clock.instant();
		Instant deadline = startedAt.plus(props.timeoutFor(job.getJobType()));
		Execution ctx = new Execution(job, attempt, deadline);

		MDC.put("jobId", publicId);
		MDC.put("businessId", Long.toString(job.getBusinessId()));
		MDC.put("workerId", workerId);
		MDC.put("attempt", Integer.toString(attempt));
		Timer.Sample sample = Timer.start(meters);
		ScheduledFuture<?> heartbeat = heartbeats.scheduleAtFixedRate(
				() -> {
                    try (var trace = com.ssafy.apseogage.simulation.common.web.JobTraceScope.open(ctx.requestId, publicId)) {
                        beat(ctx);
                    }
                },
				props.heartbeatInterval().toMillis(), props.heartbeatInterval().toMillis(),
				TimeUnit.MILLISECONDS);
		String outcome = "FAILED";
		try {
			log.info("실행 시작 jobId={} jobType={} scenarioVersion={} twinVersion={}",
					publicId, job.getJobType(), job.getScenarioVersionNo(), job.getTwinVersionNo());

			outcome = run(ctx, startedAt);
		} catch (Interrupted i) {
			outcome = i.outcome;
			log.info("실행 중단 outcome={} reason={}", i.outcome, i.getMessage());
		} catch (Failure f) {
			outcome = fail(ctx, f.failure, f.getCause());
		} catch (RuntimeException unexpected) {
			outcome = fail(ctx, JobFailure.ENGINE_EXECUTION_FAILED, unexpected);
		} finally {
			heartbeat.cancel(false);
			// 인터럽트 플래그를 반드시 소거한다. cancel(false) 는 이미 시작된 beat 를 막지 못하므로
			// Timeout 인터럽트가 실행이 끝난 뒤에 도착할 수 있다. 그대로 두면 이 풀 스레드가
			// 플래그를 단 채 다음 Job 을 집고, 그 Job 의 첫 확인 지점이 곧바로 중단돼
			// **아무도 종료를 확정하지 않은 RUNNING** 이 된다 (lease 만료까지 방치).
			Thread.interrupted();
			sample.stop(meters.timer("simulation_job_duration_seconds",
					"jobType", job.getJobType(), "outcome", outcome));
			meters.counter("simulation_job_completed_total",
					"jobType", job.getJobType(), "outcome", outcome).increment();
			log.info("실행 종료 jobId={} outcome={} durationMs={}", publicId, outcome,
					Duration.between(startedAt, clock.instant()).toMillis());
			MDC.remove("jobId");
			MDC.remove("businessId");
			MDC.remove("workerId");
			MDC.remove("attempt");
		}
	}

	/** @return 최종 outcome 라벨 */
	private String run(Execution ctx, Instant startedAt) {
		SimulationJob job = ctx.job;
		String supportedVersion = "BACKTEST".equals(job.getJobType())
				? BacktestExecutor.VERSION : SimulationEngine.ENGINE_VERSION;
		if (!supportedVersion.equals(job.getEngineVersion())) {
			throw new Failure(JobFailure.UNSUPPORTED_ENGINE_VERSION,
					new IllegalArgumentException("Pinned job engine version is unavailable"));
		}
		boolean isReevaluation = "REEVALUATION".equals(job.getJobType());

		// ── PREPARING ─────────────────────────────────────────
		if ("OPTIMIZATION".equals(job.getJobType())) {
			// BE-033, Spec 2026-09-14-be033-auto-placement-candidate-search §구현범위 9.
			return runOptimization(ctx, startedAt);
		}
		if ("BACKTEST".equals(job.getJobType())) {
			// QA-009, Spec 2026-09-15-seed-backtest-execution §구현범위 2. 시나리오·Twin 이 없어
			// 아래(REEVALUATION 판정·Twin 조회·카드 배선)를 전부 건너뛴다.
			return runBacktest(ctx, startedAt);
		}
		if (!"SIMULATION".equals(job.getJobType()) && !isReevaluation) {
			// 재시도해도 결과가 같으므로 retryable=false — 프론트가 의미 없는 재시도 버튼을 띄우지 않는다.
			throw new Failure(JobFailure.ENGINE_EXECUTION_FAILED,
					new UnsupportedOperationException("아직 실행 경로가 없는 jobType: " + job.getJobType()));
		}

		// BE-039, Spec 2026-09-14-be039-saved-reevaluation §구현범위 1 — REEVALUATION 은 SIMULATION
		// 과 계산이 같다(같은 Engine, 저장 시점에서만 갈린다). 저장 당시 SAVED_SNAPSHOT 평가 행이
		// 없으면 비교 기준이 없어 계산을 시작하기 전에 거부한다(§예외상황 1) — Engine 을 낭비하지 않는다.
		SavedBaseline baseline = isReevaluation ? lookupSavedBaseline(job) : null;

		SimulationInput input;
		try {
			input = SimulationInput.parse(readInput(job.getInput()));
		} catch (IllegalArgumentException e) {
			throw new Failure(JobFailure.INVALID_JOB_INPUT, e);
		}

		// 한 번의 조회로 두 축 입력을 함께 만든다 — 1 SimulationRun = 1 Twin Snapshot (CLAUDE.md §6).
		// 월별 입력이 부족하면(OQ-031 미결) 여기서 IllegalArgumentException 이 난다 — 일별만 저장하지
		// 않는다 (Spec §예외상황 "Engine 이 두 축 중 하나만 반환하면 Job 을 FAILED 로 끝낸다").
		ProjectionInputs projections;
		try {
			boolean systemReevaluation = "REEVALUATION".equals(job.getJobType())
					&& "TWIN_UPDATED".equals(job.getTriggerType()) && job.getRequestedByUserId() == null;
			projections = systemReevaluation
					? twins.fetchSystemProjectionInputs(job.getBusinessId(), job.getStoreId(),
							job.getTwinVersionNo(), input.minimumReserve(), requestIdFromMdc())
					: twins.fetchProjectionInputs(job.getBusinessId(), job.getStoreId(),
							job.getTwinVersionNo(), input.minimumReserve(), requestIdFromMdc(), job.getRequestedByUserId());
		} catch (TwinNotFoundException e) {
			throw new Failure(JobFailure.SNAPSHOT_NOT_FOUND, e);
		} catch (TwinUnavailableException e) {
			throw new Failure(JobFailure.TWIN_SERVICE_UNAVAILABLE, e);
		} catch (IllegalArgumentException e) {
			throw new Failure(JobFailure.INVALID_JOB_INPUT, e);
		}
		checkpoint(ctx);

		// ── CALCULATING ───────────────────────────────────────
		// Worker 가 두 축을 나눠 부른다 (BE-023, OQ-033) — 30일 일별과 기준월 포함 12개월 월별은
		// 같은 Snapshot 으로 각자 계산하며 30일 뒤에 12개월을 잇지 않는다 (BR-008, OQ-022).
		progress(ctx, JobStage.CALCULATING, ProgressUnit.PERIOD, 0, 42);
		checkpoint(ctx);
		DailyLedger daily;
		MonthlyProjection baselineMonthly;
		MonthlyProjection monthly; // SCENARIO(계획) — 기존 컬럼·저장의 정본 그대로 유지한다
		MonthlyProjectionInput planInput;
		TwelveMonthSummary summary;
		OperatingPolicy operatingPolicy;
		MonthlyGoals monthlyGoals;
		// BE-025-1 — 카드 전개 결과. 저장 단계에서 changedCardCount·limitations 에 쓴다.
		List<CandidateEvaluator.ResolvedCard> placedCards;
		List<CauseAttribution.CardGroup> cardGroups;
		List<String> unresolvedEffectIds;
		// 제외 사유를 따로 센다 — 사용자에게 다른 문구로 알린다(REVIEW HIGH-3).
		int disabledCardCount;
		int unscheduledCardCount;
		try {
			// BE-025, Spec 2026-09-11-baseline-plan-comparison §구현범위 1 — 30일 일별 축은 계획
			// (SCENARIO) 하나만 계산한다. SIM-03·dailyRisk 는 계획 결과 하나만 노출한다.
			daily = engine.runDaily(projections.daily());

			// BE-024 §구현범위 5 — 저장된 정책(있으면)으로 목표 12칸을 만들어 runMonthly 에 주입한다.
			// 정책이 없으면(BASELINE) 목표도 없다 — Twin 정규화가 이미 monthlyGoals=null 로 넘긴 그대로 쓴다.
			operatingPolicy = resolveOperatingPolicy(job.getScenarioVersionId());
			MonthlyProjectionInput monthlyInput = projections.monthly();
			// V7 분모(BE-047) — 이 경로(SIM-01 최종 실행)는 탐색이 없어 "결정 중인 카드"가 없다.
			// 순수 Twin 을 기준으로 쓴다. V6 이면 MonthlyGoals.of 가 쓰지 않으므로 헛돌리지 않게
			// 정책이 V7 일 때만 계산한다.
			List<Money> baselineNetCashflow = operatingPolicy != null && operatingPolicy.isNetCashflowGoal()
					? OptimizationJobExecutor.computeBaselineNetCashflow(monthlyInput)
					: null;
			if (operatingPolicy != null) {
				// Frozen revenue is independent of cash readiness; unavailable revenue stays null.
				List<Money> baselineRevenue = projections.baselineRevenue();
				Money storeReserveWish = monthlyInput.minimumReserve();
				monthlyGoals = MonthlyGoals.of(operatingPolicy, baselineRevenue, baselineNetCashflow, storeReserveWish);
				if (monthlyGoals != null) {
					monthlyInput = monthlyInput.withMonthlyGoals(monthlyGoals.targetBalance());
				}
			} else {
				monthlyGoals = null;
			}

			// BE-025 §구현범위 1 — 같은 TwinSnapshot·같은 engineVersion 으로 월별 축을 두 계열로
			// 계산한다. BE-025-1 §구현범위 1~3 — 카드 전개를 여기서 붙인다(BE-025 §예외상황 7 해소).
			//
			// 카드 선별 판정은 CARD-08 미리보기와 **같은 한 곳**을 쓴다
			// (CandidateEvaluator.ResolvedCard.executableFrom → CardSnapshot.executableInCalculation).
			// 여기에 필터를 다시 적으면 갈린다 — 실제로 갈라져 편집기와 실행 결과의 숫자가 달랐다
			// (BE-025-1 REVIEW HIGH-1).
			//
			// OptimizationJobExecutor.resolvePlacedCards 는 쓰지 않는다: 그 함수는 탐색이 배정한
			// 월을 반영하는 최적화 경로 전용이라, 배정이 없으면 AUTO_PLACED 카드를 저장된 실행 월을
			// 보지도 않고 버린다. 탐색이 없는 이 경로에서는 접수 검증이 이미 확정을 강제한 카드를
			// 통째로 잃는다.
			List<CardSnapshot> storedCards = job.getScenarioVersionId() == null
					? List.of()
					: cards.findAll(job.getScenarioVersionId());
			placedCards = CandidateEvaluator.ResolvedCard.executableFrom(storedCards);
			// 제외 사유는 사용자에게 다른 문구로 알린다 — 같은 판정을 두 번 하지 않도록
			// executableInCalculation() 의 두 조건을 그대로 나눠 센다.
			disabledCardCount = 0;
			unscheduledCardCount = 0;
			for (CardSnapshot card : storedCards) {
				if (!card.enabled()) {
					disabledCardCount++;
				} else if (card.distinctExecutionMonths().isEmpty()) {
					unscheduledCardCount++;
				}
			}

			baselineMonthly = engine.runMonthly(monthlyInput);
			if (placedCards.isEmpty()) {
				// 카드가 없거나 전부 제외됐다 — 엔진을 두 번 돌리지 않고 같은 결과를 두 계열로
				// 쓴다(BE-025 §예외상황 1). 이 분기의 저장값은 이번 변경 전후가 같아야 한다.
				planInput = monthlyInput;
				monthly = baselineMonthly;
				cardGroups = List.of();
				unresolvedEffectIds = List.of();
			} else {
				// CARD-06(autoPlace=false)·CARD-08 미리보기와 같은 계산을 쓴다 — 세 경로의 12개월
				// 숫자가 갈라지지 않게 한 곳에서 계산한다 (BE-025-1 §핵심설계 2).
				// Goal and card effects use the same frozen denominators as preview and optimization.
				OptimizationJobExecutor.PlacementEvaluation placement =
						OptimizationJobExecutor.computePlacement(
								placedCards, monthlyInput, operatingPolicy,
								projections.baselineRevenue(), baselineNetCashflow,
								projections.baselineOperatingExpense());
				// planInput 은 반드시 placement 가 만든 입력이어야 한다 — CauseAttribution 이
				// cardGroups 의 흐름이 planInput.entries() 에 실제로 있는지 검사한다.
				planInput = placement.planInput();
				monthly = placement.projection();
				cardGroups = placement.cardGroups();
				unresolvedEffectIds = placement.unresolvedEffectIds();
			}
			summary = TwelveMonthSummary.of(monthly);
		} catch (DataAccessException e) {
			// resolveOperatingPolicy 의 DB 조회가 일시적으로 끊긴 경우다 — 사업 결과가 아니라
			// 장애이므로 재시도 가능으로 분류한다. IllegalArgumentException(입력 문제) 보다 먼저 잡는다.
			throw new Failure(JobFailure.SCENARIO_POLICY_UNAVAILABLE, e);
		} catch (IllegalArgumentException e) {
			throw new Failure(JobFailure.INVALID_JOB_INPUT, e);
		}
		GoalEvaluation goalEvaluation;
		try {
			goalEvaluation = GoalEvaluation.evaluate(operatingPolicy, monthlyGoals, monthly, monthly.risk());
		} catch (IllegalArgumentException invariantViolation) {
			// minimumGoalMargin 인용값이 monthly[] 재계산과 다르다 — 입력 오류가 아니라 계산 불일치다
			// (Spec §예외상황 3). 재시도로 낫지 않는다.
			throw new Failure(JobFailure.ENGINE_EXECUTION_FAILED, invariantViolation);
		}
		// baselineMonthly 도 함께 본다 (BE-025-1 REVIEW MEDIUM) — 카드 전개 전에는 monthly 와
		// 같은 객체라 monthly 검사가 곧 baseline 검사였지만, 이제 둘은 독립 투영이다. 여기서
		// 안 잡으면 tx 안 `inserted != 54` 까지 가서야 롤백되고 실패 코드가 뒤섞인다.
		if (daily.days().size() != 30 || monthly.months().size() != 12
				|| baselineMonthly.months().size() != 12) {
			// 저장 전 검증 — 부분 저장으로 넘기지 않는다 (Spec §예외상황).
			throw new Failure(JobFailure.ENGINE_EXECUTION_FAILED,
					new IllegalStateException("일별 30행·월별 12행이 아니다: daily="
							+ daily.days().size() + " monthly=" + monthly.months().size()
							+ " baselineMonthly=" + baselineMonthly.months().size()));
		}
		var currentMonthBasis = monthly.currentMonthBasis();
		long firstMonthActualPlusExpected =
				currentMonthBasis.actualCashIn().won() + currentMonthBasis.expectedCashIn().won();
		if (firstMonthActualPlusExpected != monthly.months().get(0).cashIn().won()) {
			throw new Failure(JobFailure.ENGINE_EXECUTION_FAILED, new IllegalStateException(
					"currentMonthBasis 의 합이 월별 첫 칸 cashIn 과 다르다"));
		}

		// BE-025 §핵심설계 2·3 — 기본 예상 대비 비교와 카드별 원인 기여도. 순수 계산이라
		// 트랜잭션 밖에서 돈다(§트랜잭션 경계).
		ComparisonDelta comparisonDelta;
		CauseAttribution causeAttribution;
		try {
			comparisonDelta = ComparisonDelta.of(baselineMonthly, monthly);
			// BE-025-1 §구현범위 5 — 카드별 흐름 묶음을 그대로 넘긴다. 카드가 없으면 빈 리스트라
			// 기존처럼 causeContributions 가 빈 배열로 저장된다(BE-025 §예외상황 1).
			causeAttribution = CauseAttribution.compute(
					engine, planInput, baselineMonthly, comparisonDelta, cardGroups, causeAttributionMaxCards);
		} catch (IllegalStateException calculationDefect) {
			// 있을 수 없는 상태(§예외상황 3) — 입력 오류가 아니라 계산 경로 결함이다.
			throw new Failure(JobFailure.ENGINE_EXECUTION_FAILED, calculationDefect);
		} catch (IllegalArgumentException overflow) {
			throw new Failure(JobFailure.INVALID_JOB_INPUT, overflow);
		}

		progress(ctx, JobStage.CALCULATING, ProgressUnit.PERIOD, 42, 42);
		checkpoint(ctx);

		// ── SAVING ────────────────────────────────────────────
		progress(ctx, JobStage.SAVING, ProgressUnit.RESULT, 0, 1);
		Instant completedAt = clock.instant();
		String inputSnapshotJson = buildInputSnapshot(job, input, projections, daily, monthly, operatingPolicy);
		String currentMonthBasisJson = buildCurrentMonthBasisJson(currentMonthBasis);
		// BASELINE(정책 없음)이면 null — 빈 객체를 저장하지 않는다 (Spec §예외상황 16).
		String profileEvaluationJson = goalEvaluation == null ? null : buildGoalEvaluationJson(goalEvaluation);
		// simulation_result.assumption_snapshot 이 정본이다 (V2 마이그레이션 COMMENT, BE-024 리뷰 M-1) —
		// 계산 당시 operatingPolicy 를 그대로 복사해 goalEvaluation 과 같은 트랜잭션으로 저장한다.
		String assumptionSnapshotJson = buildAssumptionSnapshotJson(operatingPolicy);
		// effectiveReserveAmount persists the daily minimumReserve, not the monthly revenue target.
		// Monthly goal provenance and amounts are stored separately in profileEvaluationJson.
		String reserveSource = "BUSINESS_SETTING";
		// BE-025 §구현범위 3·4·6 — cause_contributions 는 AI-06 ResultExplanationReader 가 읽는
		// 4키(cardId·label·impactAmount·share)와 정확히 같은 이름으로 직렬화한다.
		String causeContributionsJson = buildCauseContributionsJson(objectMapper, causeAttribution);
		// V1 COMMENT 가 정한 네 항목. changedCardCount 만 근거가 생겼다 (BE-025-1 §구현범위 8) —
		// 나머지 셋은 계산할 근거가 여전히 없어 0이다(값을 지어내지 않는다).
		// 전개된 흐름이 하나도 없는 카드는 세지 않는다 (BE-025-1 REVIEW MEDIUM) — 효과가 전부
		// unresolved 면 결과가 한 푼도 안 움직였는데
		// "계획 변경량" 이 잡힌다. 근거 없는 값을 만들지 않는다(FR-TWIN-008).
		int appliedCardCount = 0;
		for (CauseAttribution.CardGroup group : cardGroups) {
			if (!group.entries().isEmpty()) {
				appliedCardCount++;
			}
		}
		String comparisonMetricsJson = buildComparisonMetricsJson(appliedCardCount);
		String comparisonSummaryJson = buildComparisonSummaryJson(comparisonDelta, causeAttribution);
		// BE-021~027 보완 — dailyRisk.riskBasis·monthlyRisk.riskBasis (SIM-02·SIM-03). Engine 값을
		// 그대로 옮긴다(V13 마이그레이션 COMMENT).
		// placedCards.size() 가 아니라 appliedCardCount 다 — 효과가 전부 unresolved 면 월별 축에도
		// 흐름이 안 실렸으므로 "일별만 카드 반영 전" 이 아니다. 그때 이 문구를 붙이면 거짓이다.
		String dailyRiskBasisJson = buildRiskBasisJson(daily.risk().riskBasis(), appliedCardCount);
		String monthlyRiskBasisJson = buildRiskBasisJson(monthly.risk().riskBasis());
		// BE-021~027 보완 — dataBasis.limitations (SIM-02). MonthlyProjection.limitations 를
		// 그대로 옮긴다(V14 마이그레이션 COMMENT) — 다시 계산하지 않는다.
		// BE-025-1 §구현범위 6·7 — 카드 때문에 생긴 한계를 여기서 덧붙인다. 엔진 입력이 아니라
		// 저장 시점에 붙이는 이유: unresolvedEffectIds 는 전개 "후"에야 나오는데 입력 limitations
		// 는 전개 "전"에 굳는다. 여기서 붙이면 CARD-06·CARD-08 응답을 건드리지 않는다
		// (ScenarioPreviewService 가 MONTHLY_ONLY_LIMITATION 을 붙이는 것과 같은 패턴).
		String dataBasisLimitationsJson = objectMapper.writeValueAsString(
				withCardLimitations(monthly.limitations(), disabledCardCount,
						unscheduledCardCount, unresolvedEffectIds.size()));

		Boolean saved;
		try {
			saved = tx.execute(s -> {
				// simulation_run 의 접두어는 BASELINE("bsl_") 이다 — PublicId.Prefix 가
				// "실행 — simulation.simulation_run. 기준 미래도 여기 들어간다" 로 지정해 뒀다.
				// 없는 접두어를 지어내지 않는다 (PublicId.Prefix javadoc).
				SimulationRun run = runs.save(SimulationRun.completed(
						PublicId.generate(PublicId.Prefix.BASELINE).value(),
						job.getSimulationJobId(), projections.twinVersionId(), job.getScenarioVersionId(),
						job.getJobType(), monthly.engineVersion(), inputSnapshotJson,
						startedAt, completedAt));
				SimulationResult savedResult = results.save(SimulationResult.from(
						PublicId.generate(PublicId.Prefix.RESULT).value(),
						run.getSimulationRunId(), daily, monthly, summary,
						currentMonthBasisJson, profileEvaluationJson, assumptionSnapshotJson,
						reserveSource, causeContributionsJson, comparisonMetricsJson, comparisonSummaryJson,
						dailyRiskBasisJson, monthlyRiskBasisJson, dataBasisLimitationsJson,
						completedAt));
				// Timeline 54행(DAILY 30(SCENARIO) + MONTHLY 12(SCENARIO) + MONTHLY 12(BASELINE))은
				// JDBC batch insert 한 번으로 넣는다 (Spec §트랜잭션경계). IDENTITY 컬럼이라 이렇게
				// 하지 않으면 Hibernate 가 배치를 못 묶는다.
				List<SimulationTimeline> rowsForRun = buildTimelineRows(
						run.getSimulationRunId(), daily, baselineMonthly, monthly, completedAt);
				int inserted = timelines.insertAll(rowsForRun);
				if (inserted != 54) {
					// 30+12+12 가 아니면 롤백한다 — 부분 저장을 남기지 않는다.
					throw new IllegalStateException("simulation_timeline 삽입 행 수가 54 가 아니다: " + inserted);
				}
				if (isReevaluation) {
					// BE-039 §구현범위 2~5, §핵심설계 3·4 — 저장 당시 행은 절대 UPDATE 하지 않는다
					// (BR-048). is_current·is_stale 두 플래그만 갱신하고 LATEST_REEVALUATION 행을
					// 새로 INSERT 한다 — 같은 트랜잭션이라 결과 저장과 평가 행이 함께 commit·rollback 된다.
					saveReevaluationEvaluation(baseline, job, run, savedResult,
							projections.twinVersionId(), monthly, completedAt);
				}
				// 저장 완료 → RESULT 1/1 (계약 §JOB-01). 성공 전이와 같은 트랜잭션이라 "1/1 인데 RUNNING" 이 보이지 않는다.
				jobs.updateProgress(job.getPublicId(), workerId, ctx.attempt,
						JobStage.SAVING.name(), ProgressUnit.RESULT.name(), 1, 1, completedAt);
				int confirmed = jobs.completeSuccess(job.getPublicId(), workerId, ctx.attempt, completedAt);
				if (confirmed == 0) {
					// 취소가 먼저 확정됐거나 lease 를 잃었다. 결과를 공개하지 않는다 — 전부 되돌린다 (계약 §JOB-04).
					s.setRollbackOnly();
					return false;
				}
				return true;
			});
		} catch (DataAccessException e) {
			throw new Failure(JobFailure.RESULT_SAVE_FAILED, e);
		} catch (IllegalStateException e) {
			throw new Failure(JobFailure.ENGINE_EXECUTION_FAILED, e);
		}
		if (!Boolean.TRUE.equals(saved)) {
			settleCancelIfRequested(ctx);
			throw new Interrupted("CANCELLED", "취소 또는 lease 상실이 결과보다 먼저 확정됐다");
		}
		return "SUCCEEDED";
	}

	/**
	 * OPTIMIZATION jobType 실행(BE-033, Spec 2026-09-14-be033-auto-placement-candidate-search
	 * §구현범위 9). SIMULATION 경로와 같은 PREPARING→CALCULATING→SAVING 골격을 따르되, 카드 전개·
	 * 완전 탐색·순위 매기기는 {@link com.ssafy.apseogage.simulation.optimization.application
	 * .OptimizationJobExecutor}에 위임한다 — 이 메서드는 그 결과를 조립·저장하는 접착층이다.
	 *
	 * <p>Twin·카드·정책 조회는 SIMULATION 경로가 이미 쓰는 {@link #twins}·{@link #jdbc}·
	 * {@link #resolveOperatingPolicy}를 그대로 재사용한다 — 새 DataSource·Bean을 만들지 않는다.
	 *
	 * <p>Track A(동기 200, CARD-06)와 Track B(이 메서드, {@code 202} 접수 후)는 "무엇을 준비하느냐"가
	 * 같다 — {@code OptimizationJobExecutor}가 그 공통 부분이다. 이 메서드는 Track B 전용(Job 경유)
	 * 진입점이다.
	 *
	 * <p><b>탐색공간 축소</b>는 {@code N > }{@link #optimizationNMax} 일 때만 돈다. 결정론적
	 * Backend 계산이고({@code SearchSpaceTrimmer}) 외부 호출이 없다 — 예전에는 AI-I04 에 맡겼는데
	 * 실측에서 목표 도달에 실패해 2026-09-21 에 걷어냈다(Spec 2026-09-18-optimization-search-capacity
	 * §6). 줄여도 목표에 못 미치면 <b>거절하지 않고</b> 그대로 전수 탐색한다 — 예산이 다하면
	 * {@code BEST_SO_FAR} 다(FR-OPT-003, FR-AI-013).
	 */
	private String runOptimization(Execution ctx, Instant startedAt) {
		SimulationJob job = ctx.job;

		OptimizationInput input;
		try {
			input = OptimizationInput.parse(readInput(job.getInput()));
		} catch (IllegalArgumentException e) {
			throw new Failure(JobFailure.INVALID_JOB_INPUT, e);
		}

		TwinSnapshotPort.ProjectionInputs projections;
		try {
			projections = twins.fetchProjectionInputs(job.getBusinessId(), job.getStoreId(),
					job.getTwinVersionNo(), input.minimumReserve(), requestIdFromMdc(), job.getRequestedByUserId());
		} catch (TwinNotFoundException e) {
			throw new Failure(JobFailure.SNAPSHOT_NOT_FOUND, e);
		} catch (TwinUnavailableException e) {
			throw new Failure(JobFailure.TWIN_SERVICE_UNAVAILABLE, e);
		} catch (IllegalArgumentException e) {
			throw new Failure(JobFailure.INVALID_JOB_INPUT, e);
		}
		// 여기서 CALCULATING 을 찍지 않는다. 단계는 claim 시 넣은 PREPARING 으로 남아 있다가
		// 탐색이 실제로 시작될 때 CALCULATING 으로 넘어간다 — 그 신호는 축소를 타는지 아는
		// OptimizationJobExecutor 가 준다(REVIEW HIGH-1 정정). 축소를 타면 준비 구간이 조금
		// 길어질 뿐 별도 단계로 보이지 않는다(2026-09-21 — REDUCING 진행률 제거).
		checkpoint(ctx);

		OperatingPolicy policy;
		List<CardSnapshot> storedCards;
		try {
			var requestedPolicy = readInput(job.getInput()).get("operatingPolicy");
			policy = requestedPolicy == null ? resolveOperatingPolicy(job.getScenarioVersionId())
					: objectMapper.convertValue(requestedPolicy, OperatingPolicy.class);
			if (policy == null) {
				throw new IllegalArgumentException(
						"운영 유형 정책이 설정되지 않았다 — CARD-06/07 승인이 먼저 필요하다");
			}
			storedCards = cards.findAll(job.getScenarioVersionId());
		} catch (DataAccessException e) {
			throw new Failure(JobFailure.SCENARIO_POLICY_UNAVAILABLE, e);
		} catch (IllegalArgumentException e) {
			throw new Failure(JobFailure.INVALID_JOB_INPUT, e);
		}

		OptimizationJobExecutor.ExecutionResult executed;
		try {
			// 탐색에는 Job 마감이 아니라 "저장 유예를 뺀" 마감을 준다. 마감을 그대로 주면
			// 탐색이 BEST_SO_FAR 를 들고 돌아온 순간 이미 마감이라, 바로 아래 checkpoint 가
			// JOB_EXECUTION_TIMEOUT 으로 Job 을 죽이고 부분 결과가 통째로 버려진다
			// (JobWorkerProperties#searchBudgetFor 주석 참조).
			Instant searchDeadline = ctx.deadline.minus(props.optimizationPersistenceMargin());
			// One frozen Snapshot supplies both search and subsequent winner/candidate evaluation.
			executed = OptimizationJobExecutor.runWithReduction(
					storedCards, projections.monthly(), policy,
					projections.baselineRevenue(), projections.baselineOperatingExpense(),
					searchDeadline, clock,
					optimizationNMax, optimizationNFloor,
					cancelSignal(ctx),
					// 탐색이 시작될 때 PREPARING → CALCULATING 으로 넘긴다. 축소를 탔는지는
					// N 을 아는 Executor 만 알기 때문에 그쪽이 신호를 준다.
					//
					// 축소 단계(REDUCING) 진행률은 내보내지 않는다 (2026-09-21, Spec
					// 2026-09-18-optimization-search-capacity §결정 ①). Backend 축소가 1초
					// 미만이라 진행률 바가 화면에 뜰 시간이 없다 — 있어 봐야 깜빡이고 만다.
					// JobStage.REDUCING·ProgressUnit.ROUND enum 과 DB CHECK 는 남겨 뒀다.
					// 지우려면 Flyway 마이그레이션이 필요한데 얻는 것이 없고, AI 축소를
					// 되살리면 그대로 쓴다.
					//
					// 진행 갱신 실패가 실행을 멈추면 안 되므로 여기서 삼킨다 — 이 값은 부가
					// 정보이지 계산 결과가 아니다.
					() -> {
						try {
							progress(ctx, JobStage.CALCULATING, ProgressUnit.CANDIDATE, 0, null);
						} catch (RuntimeException e) {
							log.warn("CALCULATING 진행률 갱신 실패 — 실행은 계속한다. jobId={}",
									job.getPublicId(), e);
						}
					});
		} catch (OptimizationJobExecutor.NoSearchableVariableException e) {
			// CARD-06 접수 시점에 먼저 걸러졌어야 하는 조건이다. 재시도해도 같은 결과다.
			throw new Failure(JobFailure.ENGINE_EXECUTION_FAILED, e);
		} catch (UnsupportedOperationException e) {
			// MAX_REVENUE(OQ-036 미해결). 마찬가지로 재시도해도 같은 결과다.
			throw new Failure(JobFailure.ENGINE_EXECUTION_FAILED, e);
		}
		AutoPlacementSearch.Result result = executed.result();
		checkpoint(ctx);

		// ── SAVING ────────────────────────────────────────────
		progress(ctx, JobStage.SAVING, ProgressUnit.RESULT, 0, 1);
		Instant completedAt = clock.instant();
		// 1등 후보의 월별 목표 평가(12칸)를 여기서 만들어 함께 저장한다(V17, 2026-09-14 결정 ⓐ).
		// 저장하지 않으면 OPT-02 조회 시점에 이 표를 만들 재료가 없어 동기(200) 응답과 필드가
		// 어긋난다. 탐색과 같은 동결 분모를 사용한다.
		GoalEvaluation topCandidateGoal = OptimizationJobExecutor.evaluateWinner(
				storedCards, topAssignments(result, policy), projections.monthly(), policy,
				projections.baselineRevenue(), projections.baselineOperatingExpense());
		// BE-035 §구현범위 2·4 — 관점별 상위 10개·추천안 선정·선정 근거(Spec 2026-09-24 §7).
		List<AutoPlacementSearch.PersistableCandidate> persistable = OptimizationJobExecutor
				.selectForPersistence(storedCards, result, projections.monthly(), policy,
						projections.baselineRevenue(), projections.baselineOperatingExpense());
		Boolean saved;
		String optimizationPublicId;
		try {
			java.util.concurrent.atomic.AtomicReference<String> savedOptimizationId =
					new java.util.concurrent.atomic.AtomicReference<>();
			saved = tx.execute(s -> {
				savedOptimizationId.set(new JdbcOptimizationRunRepository(jdbc.getDataSource()).save(
						job.getSimulationJobId(), job.getScenarioVersionId(), projections.twinVersionId(),
						SimulationEngine.ENGINE_VERSION, result, startedAt, completedAt,
						OPTIMIZATION_CANDIDATE_STORAGE_LIMIT, executed.reductionRounds(), topCandidateGoal,
						persistable, projections.monthly().baseMonth()));
				jobs.updateProgress(job.getPublicId(), workerId, ctx.attempt,
						JobStage.SAVING.name(), ProgressUnit.RESULT.name(), 1, 1, completedAt);
				int confirmed = jobs.completeSuccess(job.getPublicId(), workerId, ctx.attempt, completedAt);
				if (confirmed == 0) {
					// 취소가 먼저 확정됐거나 lease 를 잃었다. 결과를 공개하지 않는다 — 전부 되돌린다.
					s.setRollbackOnly();
					return false;
				}
				return true;
			});
			optimizationPublicId = savedOptimizationId.get();
		} catch (DataAccessException e) {
			throw new Failure(JobFailure.RESULT_SAVE_FAILED, e);
		}
		if (!Boolean.TRUE.equals(saved)) {
			settleCancelIfRequested(ctx);
			throw new Interrupted("CANCELLED", "취소 또는 lease 상실이 결과보다 먼저 확정됐다");
		}

		// AI-005 — 커밋 뒤에 추천안 설명을 채운다 (Spec 2026-09-16-plan-tradeoff-explanation).
		// 위 트랜잭션 안에 두면 모델이 느린 만큼 DB 커넥션과 lease 를 잡고, 생성이 실패하면
		// 이미 확정된 탐색 결과까지 되돌아간다. 설명은 부가 정보지 결과의 일부가 아니다.
		// 이 호출은 어떤 예외도 밖으로 내보내지 않는다 — Job 은 이미 SUCCEEDED 다.
		planNarrations.write(
				job.getBusinessId(), optimizationPublicId, projections.monthly().baseMonth().atDay(1));

		return "SUCCEEDED";
	}

	/**
	 * QA-009 — SEED 9→3 Holdout 백테스트 (Spec 2026-09-15-seed-backtest-execution §구현범위 2).
	 *
	 * <p>선점·lease·MDC/Timer/heartbeat·확인지점·실패 확정·취소 확정·입력 파싱은 {@code run()}
	 * 바깥의 공통 인프라를 그대로 쓴다(Spec §구현범위 2) — 이 메서드는 카드·Twin·정책이 없는
	 * 계산 자체만 담당한다.
	 */
	private String runBacktest(Execution ctx, Instant startedAt) {
		SimulationJob job = ctx.job;
		Map<String, Object> input = readInput(job.getInput());
		String seedVersion = (String) input.get("seedVersion");
		String evaluationBaseMonthText = (String) input.get("evaluationBaseMonth");

		progress(ctx, JobStage.CALCULATING, ProgressUnit.PERIOD, 0, 3);

		BacktestSeedDataset dataset;
		try {
			dataset = BacktestSeedDataset.load(seedVersion);
		} catch (IllegalStateException e) {
			// 접수 시점(SimulationJobIntake)에 이미 같은 Fixture 로 충분성을 확인했다 — 여기서
			// 걸리면 접수 이후 Fixture 자체가 손상됐다는 뜻이라 재시도해도 같다.
			throw new Failure(JobFailure.INVALID_JOB_INPUT, e);
		}

		YearMonth evaluationBaseMonth = YearMonth.parse(evaluationBaseMonthText);
		BacktestExecutor.Result result;
		try {
			result = BacktestExecutor.run(job.getStoreId(), dataset, evaluationBaseMonth);
		} catch (LeakageGuard.FutureDataLeakageException e) {
			throw new Failure(JobFailure.FUTURE_DATA_LEAKAGE_DETECTED, e);
		}
		checkpoint(ctx);
		progress(ctx, JobStage.CALCULATING, ProgressUnit.PERIOD, 3, 3);

		// ── SAVING ────────────────────────────────────────────
		progress(ctx, JobStage.SAVING, ProgressUnit.RESULT, 0, 1);
		Instant completedAt = clock.instant();

		String inputSnapshotJson = objectMapper.writeValueAsString(Map.of(
				"datasetType", input.get("datasetType"), "seedVersion", seedVersion,
				"evaluationBaseMonth", evaluationBaseMonthText, "engineVersion", BacktestExecutor.VERSION));

		Map<String, Object> evaluationMethod = BacktestResponseAssembler.evaluationMethod(
				evaluationBaseMonth, result.trainEnd());
		Map<String, Object> metricsByHorizon = BacktestResponseAssembler.metricsByHorizon(result);
		List<Map<String, Object>> benchmarks = BacktestResponseAssembler.benchmarks(result);
		Map<String, Object> versions = BacktestResponseAssembler.versions(seedVersion, BacktestExecutor.VERSION);
		List<Map<String, Object>> limitations = BacktestResponseAssembler.limitations();
		var netCashFlowOverall = result.forecast().netCashFlowOverall();
		Map<String, Object> wapeUnavailableReasons = new LinkedHashMap<>();
		// 리터럴을 여기서 다시 적지 않는다 — BacktestResponseAssembler 의 상수를 그대로 쓴다
		// (2026-09-16 3라운드 리뷰: 이전엔 같은 문구가 두 곳에 복사돼 있어 사유 정정이 한쪽에만
		// 반영되고 다른 쪽엔 안 갔다).
		wapeUnavailableReasons.put("revenue", BacktestResponseAssembler.revenueUnavailableReason());
		wapeUnavailableReasons.put("cost", BacktestResponseAssembler.costUnavailableReason());
		if (netCashFlowOverall.wapeUnavailableReason() != null) {
			wapeUnavailableReasons.put("netCashFlow", Map.of(
					"code", netCashFlowOverall.wapeUnavailableReason().code(),
					"message", netCashFlowOverall.wapeUnavailableReason().message()));
		}

		Boolean saved;
		try {
			saved = tx.execute(s -> {
				SimulationRun run = runs.save(SimulationRun.completed(
						PublicId.generate(PublicId.Prefix.BASELINE).value(), job.getSimulationJobId(),
						null, null, "BACKTEST", BacktestExecutor.VERSION, inputSnapshotJson,
						startedAt, completedAt));
				String backtestPublicId = new JdbcBacktestRunRepository(jdbc.getDataSource()).save(
						run.getSimulationRunId(), toInstant(result.trainStart()), toInstant(result.trainEnd()),
						toInstant(result.validationStart()), toInstant(result.validationEnd()),
						"SEED", seedVersion, netCashFlowOverall.mae(), netCashFlowOverall.wape(),
						result.forecast().balanceOverall().mae(), evaluationBaseMonth.atDay(1), 3,
						evaluationMethod, metricsByHorizon, benchmarks, versions, limitations,
						wapeUnavailableReasons, completedAt);
				long backtestRunId = jdbc.queryForObject(
						"SELECT backtest_run_id FROM simulation.backtest_run WHERE public_id = ?",
						Long.class, backtestPublicId);
				int inserted = new JdbcBacktestTimelineRepository(jdbc.getDataSource())
						.saveAll(backtestRunId, result.forecast().monthly(), completedAt);
				if (inserted != 3) {
					throw new IllegalStateException("backtest_timeline 삽입 행 수가 3 이 아니다: " + inserted);
				}
				jobs.updateProgress(job.getPublicId(), workerId, ctx.attempt,
						JobStage.SAVING.name(), ProgressUnit.RESULT.name(), 1, 1, completedAt);
				int confirmed = jobs.completeSuccess(job.getPublicId(), workerId, ctx.attempt, completedAt);
				if (confirmed == 0) {
					s.setRollbackOnly();
					return false;
				}
				return true;
			});
		} catch (DataAccessException e) {
			throw new Failure(JobFailure.RESULT_SAVE_FAILED, e);
		}
		if (!Boolean.TRUE.equals(saved)) {
			settleCancelIfRequested(ctx);
			throw new Interrupted("CANCELLED", "취소 또는 lease 상실이 결과보다 먼저 확정됐다");
		}
		return "SUCCEEDED";
	}

	private static Instant toInstant(LocalDate date) {
		return date.atStartOfDay(ZoneOffset.UTC).toInstant();
	}

	/**
	 * 재현 근거 (NFR-004, Spec §구현범위 7). {@code baseDate}·{@code baseMonth}·
	 * {@code minimumReserveAmount}·{@code twinVersionId}·{@code versionNo}·{@code scenarioVersion}·
	 * {@code engineVersion}과 새 FIN-I01의 동결 모델·가정·asOf 근거를 굳힌다.
	 *
	 * <p>여기 담긴 {@code operatingPolicy}는 재현 참고용이다. 정본은
	 * {@code simulation_result.assumption_snapshot}({@link #buildAssumptionSnapshotJson})이다
	 * (V2 마이그레이션 COMMENT, BE-024 리뷰 M-1).
	 */
	private String buildInputSnapshot(SimulationJob job, SimulationInput input,
			ProjectionInputs projections, DailyLedger daily, MonthlyProjection monthly,
			OperatingPolicy operatingPolicy) {
		Map<String, Object> snapshot = new LinkedHashMap<>();
		snapshot.put("baseDate", daily.baseDate().toString());
		snapshot.put("baseMonth", monthly.baseMonth().toString());
		snapshot.put("minimumReserveAmount", input.minimumReserve().won());
		snapshot.put("twinVersionId", projections.twinVersionId());
		snapshot.put("baselineProvenance", projections.baselineProvenance());
		snapshot.put("versionNo", job.getTwinVersionNo());
		snapshot.put("scenarioVersion", job.getScenarioVersionNo());
		snapshot.put("engineVersion", monthly.engineVersion());
		snapshot.put("horizonMonths", input.horizonMonths());
		// BASELINE(정책 없음)이면 null 을 그대로 둔다 — V2 마이그레이션 COMMENT 가 요구하는
		// assumption_snapshot.operatingPolicy 복사본 (goalEvaluation 과 같은 트랜잭션).
		snapshot.put("operatingPolicy", operatingPolicy);
		return objectMapper.writeValueAsString(snapshot);
	}

	/**
	 * {@code simulation_result.assumption_snapshot} 정본 — 계산 당시 {@code operatingPolicy} 를
	 * 그대로 복사한다 (V2 마이그레이션 COMMENT, BE-024 리뷰 M-1). BASELINE(정책 없음)이면 전체를
	 * {@code null} 로 저장한다 — 빈 객체를 저장하지 않는다 ({@code profile_evaluation} 과 같은 패턴).
	 */
	private String buildAssumptionSnapshotJson(OperatingPolicy operatingPolicy) {
		if (operatingPolicy == null) {
			return null;
		}
		Map<String, Object> snapshot = new LinkedHashMap<>();
		snapshot.put("operatingPolicy", operatingPolicy);
		return objectMapper.writeValueAsString(snapshot);
	}

	/** {@code currentMonthBasis} 7키를 그대로 직렬화한다 (§핵심설계 6) — 금액은 원 단위 정수로. */
	private String buildCurrentMonthBasisJson(
			com.ssafy.apseogage.simulation.engine.domain.CurrentMonthBasis basis) {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("month", basis.month().toString());
		json.put("monthStartBalance", basis.monthStartBalance().won());
		json.put("actualThrough", basis.actualThrough().toString());
		json.put("actualCashIn", basis.actualCashIn().won());
		json.put("actualCashOut", basis.actualCashOut().won());
		json.put("expectedCashIn", basis.expectedCashIn().won());
		json.put("expectedCashOut", basis.expectedCashOut().won());
		return objectMapper.writeValueAsString(json);
	}

	/**
	 * {@code dailyRisk.riskBasis} — 일별 축의 기준 구간과 한계. {@code from}·{@code to} 는 다른
	 * 메서드들과 같은 방식으로 문자열로 직접 변환한다({@code buildCurrentMonthBasisJson} 과 같은
	 * 패턴) — {@code LocalDate} 자동 직렬화에 기대지 않는다.
	 *
	 * <p><b>카드가 한 장이라도 반영됐으면 "이 30일은 카드 반영 전 기준" 을 여기에도 싣는다</b>
	 * (BE-025-1 REVIEW HIGH-2). 같은 문구가 {@code dataBasis.limitations} 에도 들어가지만 그쪽은
	 * SIM-02 응답에만 실린다 — {@code SimulationResultQuery.daily()} 는 {@code dataBasis} 를
	 * 돌려주지 않으므로, 이 문구가 없으면 <b>SIM-03(30일 상세)만 보는 소비자는 그 숫자가 계획을
	 * 반영하지 않았다는 사실을 알 수 없다</b> (FR-TWIN-008, BR-013).
	 */
	private String buildRiskBasisJson(
			com.ssafy.apseogage.simulation.engine.domain.DailyRiskBasis riskBasis, int appliedCardCount) {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("from", riskBasis.from().toString());
		json.put("to", riskBasis.to().toString());
		json.put("resolution", riskBasis.resolution());
		List<String> limitations = riskBasis.limitations();
		if (appliedCardCount > 0) {
			limitations = new ArrayList<>(limitations);
			limitations.add("30일 일별 지표는 계획 카드를 반영하기 전 기준입니다.");
		}
		json.put("limitations", limitations);
		return objectMapper.writeValueAsString(json);
	}

	/** {@code monthlyRisk.riskBasis} — {@link #buildRiskBasisJson(DailyRiskBasis)} 와 같은 이유로 직접 변환한다. */
	private String buildRiskBasisJson(com.ssafy.apseogage.simulation.engine.domain.MonthlyRiskBasis riskBasis) {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("from", riskBasis.from().toString());
		json.put("to", riskBasis.to().toString());
		json.put("resolution", riskBasis.resolution());
		json.put("limitations", riskBasis.limitations());
		return objectMapper.writeValueAsString(json);
	}

	/**
	 * {@code simulation.scenario_version.operating_policy} 를 읽는다 (BE-024 §구현범위 5).
	 *
	 * <p>{@code scenarioVersionId} 는 접수 시점에 {@code JdbcScenarioVersionRepository.historical(...)}
	 * 로 해석해 채운다(BR-020). Scenario 에 정책이 없으면 이 메서드는 {@code null}을 돌려주고,
	 * 결과는 BASELINE(정책 없음)으로 처리된다.
	 *
	 * @throws IllegalArgumentException JSON 이 {@link OperatingPolicy} 계약과 다르다 —
	 *     호출자가 {@code INVALID_JOB_INPUT}으로 옮긴다
	 */
	private OperatingPolicy resolveOperatingPolicy(Long scenarioVersionId) {
		if (scenarioVersionId == null) {
			return null;
		}
		String json = jdbc.queryForObject(
				"SELECT operating_policy::text FROM simulation.scenario_version WHERE scenario_version_id = ?",
				String.class, scenarioVersionId);
		if (json == null) {
			return null;
		}
		try {
			return objectMapper.readValue(json, OperatingPolicy.class);
		} catch (RuntimeException malformed) {
			throw new IllegalArgumentException(
					"scenario_version.operating_policy 를 읽을 수 없다: " + malformed.getMessage(), malformed);
		}
	}

	/**
	 * SAVED 저장 당시 평가 행 (BE-039 §구현범위 4·5, §핵심설계 4·7). 재평가 변화량의 비교 기준이다.
	 *
	 * <p>{@code scenario_version_id} 당 {@code SAVED_SNAPSHOT} 행은 정확히 하나다 — 버전은 저장 시
	 * 한 번만 만들어지고 불변이다(BR-020과 같은 원칙). 없으면 이 재평가의 비교 기준이 없다는 뜻이라
	 * 계산을 시작하기 전에 {@code INVALID_JOB_INPUT}으로 거부한다(재시도해도 같다).
	 */
	private SavedBaseline lookupSavedBaseline(SimulationJob job) {
		List<SavedBaseline> found = jdbc.query("""
				SELECT e.scenario_evaluation_id, e.scenario_id, e.twin_version_id AS saved_twin_version_id,
				       r.minimum_month_end_balance, r.first_cash_gap_month
				FROM simulation.scenario_evaluation e
				JOIN simulation.simulation_result r ON r.simulation_result_id = e.simulation_result_id
				WHERE e.scenario_version_id = ? AND e.evaluation_type = 'SAVED_SNAPSHOT'
				ORDER BY e.created_at, e.scenario_evaluation_id LIMIT 1
				""",
				(rs, i) -> new SavedBaseline(
						rs.getLong("scenario_evaluation_id"),
						rs.getLong("scenario_id"),
						rs.getLong("saved_twin_version_id"),
						(Long) rs.getObject("minimum_month_end_balance"),
						rs.getObject("first_cash_gap_month", LocalDate.class)),
				job.getScenarioVersionId());
		if (found.isEmpty()) {
			throw new Failure(JobFailure.INVALID_JOB_INPUT, new IllegalStateException(
					"SAVED_SNAPSHOT 평가 행이 없다 — 재평가 비교 기준이 없다: scenarioVersionId=" + job.getScenarioVersionId()));
		}
		return found.get(0);
	}

	/**
	 * 재평가 저장 (BE-039 §구현범위 2~5, §핵심설계 3·4). SAVING 트랜잭션 안에서 불린다.
	 *
	 * <p><b>저장 당시 행은 UPDATE 하지 않는다</b>(BR-048) — 유일한 쓰기는 {@code is_current}·
	 * {@code is_stale} 두 플래그다. 결과 포인터({@code simulation_run_id}·{@code simulation_result_id}·
	 * {@code twin_version_id})는 그대로 둔다.
	 */
	private void saveReevaluationEvaluation(SavedBaseline baseline, SimulationJob job, SimulationRun run,
			SimulationResult savedResult, long usedTwinVersionId, MonthlyProjection monthly, Instant completedAt) {
		// Same lock and order as ScenarioLifecycleService: serialize activation/deactivation and
		// current-pointer promotion across both workers, then read the committed scenario state.
		jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended('simulation.scenario.lifecycle:' || CAST(? AS text),0))",
				(rs, row) -> true, job.getBusinessId());
		var scenario = jdbc.queryForMap("SELECT status,current_version_id FROM simulation.scenario WHERE scenario_id=? FOR UPDATE",
				baseline.scenarioId());
		boolean supersededVersion = scenario.get("current_version_id") != null
				&& !scenario.get("current_version_id").equals(job.getScenarioVersionId());
		record CurrentBasis(long twinId, long twinVersion, long scenarioVersion) {}
		var current = jdbc.query("""
				 SELECT e.twin_version_id,j.twin_version_no,j.scenario_version_no FROM simulation.scenario_evaluation e
				 JOIN simulation.simulation_run r ON r.simulation_run_id=e.simulation_run_id
				 JOIN simulation.simulation_job j ON j.simulation_job_id=r.simulation_job_id
				 WHERE e.scenario_id=? AND e.is_current
				 ORDER BY e.evaluated_at DESC,e.scenario_evaluation_id DESC LIMIT 1
				""", (rs, row) -> new CurrentBasis(rs.getLong("twin_version_id"),
						rs.getLong("twin_version_no"), rs.getLong("scenario_version_no")), baseline.scenarioId())
				.stream().findFirst().orElse(null);
		boolean staleResult = current != null && current.twinVersion() > job.getTwinVersionNo();
		boolean newerCurrent = current != null && (current.scenarioVersion() > job.getScenarioVersionNo()
				|| current.scenarioVersion() == job.getScenarioVersionNo() && staleResult);
		boolean promote = (!isTwinUpdated(job) || "ACTIVE".equals(scenario.get("status")))
				&& !supersededVersion && !newerCurrent;
		// BE-041 §구현범위 9 — 위험도 변화의 "이전" 은 지금 is_current 인 평가 행이다.
		// **아래 is_current=false UPDATE 보다 먼저** 읽어야 한다 — 뒤로 가면 비교 대상이 사라진다.
		// 저장 당시(SAVED_SNAPSHOT) 대비로 잡지 않는 이유: Twin 이 갱신될 때마다 같은 변화가
		// 계속 "새 변화" 로 잡혀 같은 알림이 반복된다.
		ScenarioRiskChange.Metrics previousRisk = promote && isTwinUpdated(job)
				? currentEvaluationRisk(baseline.scenarioId()) : null;

		// 저장 당시보다 더 최신(또는 다른) Twin 으로 돌았으면 저장 당시 행을 stale 로 표시한다
		// (§핵심설계 4, 테스트 기준 19).
		boolean staleBaseline = baseline.twinVersionId() != usedTwinVersionId;
		if (promote) {
			jdbc.update("UPDATE simulation.scenario_evaluation SET is_stale = ? WHERE scenario_evaluation_id = ?",
					staleBaseline, baseline.evaluationId());
			// Only eligible completions replace the pointer; historical completions preserve it.
			jdbc.update("UPDATE simulation.scenario_evaluation SET is_current = false WHERE scenario_id = ? AND is_current",
					baseline.scenarioId());
		}

		MonthlyRisk risk = monthly.risk();
		Long minimumMonthEndBalanceDelta = baseline.minimumMonthEndBalance() == null
				? null
				: risk.minimumMonthEndBalance().won() - baseline.minimumMonthEndBalance();
		String cashGapChange = cashGapChange(baseline.firstCashGapMonth(), risk.firstCashGapMonth());

		Map<String, Object> delta = new LinkedHashMap<>();
		delta.put("minimumMonthEndBalanceDelta", minimumMonthEndBalanceDelta);
		delta.put("cashGapChange", cashGapChange);
		String deltaSummaryJson = objectMapper.writeValueAsString(delta);

		// BE-041 §구현범위 9 — trigger_type 은 자동(TWIN_UPDATED, 이 컬럼 범주로는 DATA_SYNC)과
		// 사용자(USER_OPENED/USER_REQUESTED, 범주 USER)를 나눈다. 리뷰 M-1 — 자동/사용자 구분
		// 없이 항상 'USER' 였다. 평가 행만 보고는 이 재평가가 시스템이 한 것인지 알 수 없었다.
		String evaluationTriggerType = isTwinUpdated(job) ? "DATA_SYNC" : "USER";

		// 리뷰 C-1(BE-039) — completedAt 은 java.time.Instant 다. PostgreSQL JDBC 드라이버는
		// Instant 의 SQL 타입을 추론하지 못해 이 INSERT 가 항상 BadSqlGrammarException 으로
		// 죽었다(LocalDate/OffsetDateTime 은 지원). JdbcOptimizationRunRepository.offsetDateTime(...)
		// 과 같은 변환을 쓴다. 같은 메서드의 두 UPDATE(플래그)는 Instant 를 넘기지 않아 안전했다 —
		// 이 INSERT 한 곳만 문제였다.
		OffsetDateTime evaluatedAt = completedAt.atOffset(ZoneOffset.UTC);
		jdbc.update("""
				INSERT INTO simulation.scenario_evaluation
				  (scenario_id, scenario_version_id, simulation_run_id, simulation_result_id, twin_version_id,
				   evaluation_type, trigger_type, is_current, evaluated_at, created_at, public_id, is_stale,
				   latest_twin_version_id, previous_evaluation_id, delta_summary)
				VALUES (?, ?, ?, ?, ?, 'LATEST_REEVALUATION', ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb)
				""",
				baseline.scenarioId(), job.getScenarioVersionId(), run.getSimulationRunId(),
				savedResult.getSimulationResultId(), usedTwinVersionId, evaluationTriggerType, promote,
				evaluatedAt, evaluatedAt,
				PublicId.generate(PublicId.Prefix.SCENARIO_EVALUATION).value(), staleResult,
				staleResult ? current.twinId() : usedTwinVersionId, baseline.evaluationId(), deltaSummaryJson);

		// BE-041 §구현범위 8~9 — 같은 트랜잭션에서 Outbox 에 적재한다. 저장은 됐는데 이벤트가
		// 없는 창을 만들지 않는다. 세 지표가 전부 같으면 Publisher 가 발행하지 않는다.
		// previousRisk 가 null 인 경우: (1) 사용자 요청 재평가(BE-039) — 이 이벤트의 대상이 아니다,
		// (2) is_current 평가 행이 없다 — 비교 기준이 없으므로 "변화" 가 성립하지 않는다.
		if (previousRisk != null) {
			riskChangePublisher.publishIfChanged(
					job.getBusinessId(), job.getStoreId(), job.getScenarioPublicId(),
					job.getScenarioVersionNo(), job.getTwinVersionNo(),
					changeReasonOf(job),
					new ScenarioRiskChange(previousRisk, riskOf(savedResult)),
					completedAt);
		}
	}

	/** ACTIVE 자동 재평가인가 (BE-041). 사용자 요청 재평가(BE-039)는 이 이벤트를 만들지 않는다. */
	private static boolean isTwinUpdated(SimulationJob job) {
		return SimulationJobIntake.TWIN_UPDATED_TRIGGER.equals(job.getTriggerType());
	}

	/**
	 * 지금 {@code is_current} 인 평가 행의 위험 지표 (BE-041). 없으면 {@code null} — 비교 기준이
	 * 없다는 뜻이고, 그때는 발행하지 않는다.
	 *
	 * <p>{@code scenario_id} 기준이다. 시나리오 버전이 바뀌어도 "직전에 사용자가 보던 결과" 를
	 * 따라가야 변화 알림이 사람의 체감과 맞는다.
	 *
	 * <p><b>엔진 버전이 다르면 {@code null} 을 돌려준다</b> (BE-025-1 REVIEW HIGH-5).
	 * 이전 행이 다른 엔진 버전으로 계산됐으면 두 값의 차이는 "위험도가 변했다" 가 아니라
	 * "계산 규칙이 바뀌었다" 다. 그대로 비교하면 배포 직후 첫 Twin 갱신 때 카드를 가진 모든
	 * ACTIVE 시나리오가 {@code changeReason=TWIN_UPDATED} 로 알림을 쏟아낸다 — 사용자에게
	 * 사실과 다른 사유를 알리는 것이라 발행하지 않는다. 비교 기준은 다음 재평가부터 다시 선다.
	 */
	private ScenarioRiskChange.Metrics currentEvaluationRisk(long scenarioId) {
		// 엔진 버전 조건을 SQL 에 둔다 — RowMapper 가 null 을 돌려주면 결과 목록에 null 이 담겨
		// 읽는 쪽이 오해한다. 버전이 다르면 아예 0행이고, 그대로 "비교 기준 없음" 이 된다.
		List<ScenarioRiskChange.Metrics> found = jdbc.query("""
				SELECT r.public_id, r.risk_verdict, r.minimum_month_end_balance, r.first_cash_gap_month
				FROM simulation.scenario_evaluation e
				JOIN simulation.simulation_result r ON r.simulation_result_id = e.simulation_result_id
				JOIN simulation.simulation_run run ON run.simulation_run_id = r.simulation_run_id
				WHERE e.scenario_id = ? AND e.is_current AND run.engine_version = ?
				ORDER BY e.evaluated_at DESC, e.scenario_evaluation_id DESC LIMIT 1
				""",
				(rs, i) -> ScenarioRiskChange.Metrics.of(
						rs.getString("public_id"),
						rs.getString("risk_verdict"),
						(Long) rs.getObject("minimum_month_end_balance"),
						rs.getObject("first_cash_gap_month", LocalDate.class)),
				scenarioId, SimulationEngine.ENGINE_VERSION);
		return found.isEmpty() ? null : found.get(0);
	}

	/** 방금 저장한 결과의 위험 지표 (BE-041). 계약의 세 지표를 그대로 뽑는다. */
	private static ScenarioRiskChange.Metrics riskOf(SimulationResult result) {
		return ScenarioRiskChange.Metrics.of(
				result.getPublicId(), result.getRiskVerdict(),
				result.getMinimumMonthEndBalance(), result.getFirstCashGapMonth());
	}

	/**
	 * {@code FINANCIAL_TWIN_UPDATED} 가 실어 보낸 {@code changeReason} (BE-041).
	 *
	 * <p>Simulation 이 만들지 않고 <b>그대로 전달</b>한다 — 왜 Twin 이 바뀌었는지는 Financial 이
	 * 안다 (OQ-048). Consumer 가 Job 의 {@code input} 에 실어 둔 것을 여기서 꺼낸다.
	 * 선택 필드라 없으면 {@code null} 이다.
	 */
	private String changeReasonOf(SimulationJob job) {
		Object reason = readInput(job.getInput()).get("changeReason");
		return reason == null ? null : String.valueOf(reason);
	}

	/** 변화량 ② (OQ-047 ①). {@code null} == 없음. */
	private static String cashGapChange(LocalDate baselineDate, java.time.YearMonth latest) {
		java.time.YearMonth baseline = baselineDate == null ? null : java.time.YearMonth.from(baselineDate);
		if (baseline == null && latest == null) {
			return "NONE";
		}
		if (baseline == null) {
			return "APPEARED";
		}
		if (latest == null) {
			return "RESOLVED";
		}
		return baseline.equals(latest) ? "NONE" : "MOVED";
	}

	/** SAVED 저장 당시 평가 행에서 재평가 변화량 계산에 필요한 값만 뽑았다. */
	private record SavedBaseline(long evaluationId, long scenarioId, long twinVersionId,
			Long minimumMonthEndBalance, LocalDate firstCashGapMonth) {
	}

	/** {@code goalEvaluation} 객체를 그대로 JSON 으로 만든다 (prototype-v6.md §3, §8). */
	private String buildGoalEvaluationJson(GoalEvaluation ge) {
		Map<String, Object> json = new LinkedHashMap<>();
		List<Map<String, Object>> monthly = new ArrayList<>(ge.monthly().size());
		for (GoalEvaluation.MonthlyGoal row : ge.monthly()) {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("month", row.month().toString());
			m.put("baselineRevenue", row.baselineRevenue() == null ? null : row.baselineRevenue().won());
			m.put("baselineNetCashflow", row.baselineNetCashflow() == null ? null : row.baselineNetCashflow().won());
			m.put("storeReserveWish", row.storeReserveWish().won());
			m.put("targetBalance", row.targetBalance().won());
			m.put("endingBalance", row.endingBalance().won());
			m.put("netCashflow", row.netCashflow().won());
			m.put("shortfall", row.shortfall().won());
			monthly.add(m);
		}
		json.put("monthly", monthly);
		json.put("shortfallMonthCount", ge.shortfallMonthCount());
		json.put("totalShortfall", ge.totalShortfall().won());
		json.put("minimumGoalMargin", ge.minimumGoalMargin() == null ? null : ge.minimumGoalMargin().won());
		json.put("totalRevenue", ge.totalRevenue());
		json.put("totalOperatingResult", ge.totalOperatingResult());
		json.put("hardConstraintsSatisfied", ge.hardConstraintsSatisfied());
		json.put("status", ge.status().name());
		json.put("riskResolution", ge.riskResolution());
		json.put("limitations", ge.limitations());
		return objectMapper.writeValueAsString(json);
	}

	/**
	 * DAILY 30행(SCENARIO) + MONTHLY 12행(SCENARIO) + MONTHLY 12행(BASELINE) = 54행
	 * (BE-025, Spec 2026-09-11-baseline-plan-comparison §구현범위 5). 일별 축은 계획(SCENARIO)
	 * 하나만 저장한다 — {@code SIM-03}·{@code dailyRisk}가 계획 결과 하나만 노출하기 때문이다.
	 */
	// package-private — SimulationJobWorkerTimelineRowsTest 가 SCENARIO/BASELINE 라벨 스왑을
	// 단위 테스트로 직접 검증한다(QA-003 Phase B, REVIEW MEDIUM B-9).
	List<SimulationTimeline> buildTimelineRows(long simulationRunId, DailyLedger daily,
			MonthlyProjection baselineMonthly, MonthlyProjection monthly, Instant now) {
		List<SimulationTimeline> rows = new ArrayList<>(54);
		for (DailyLedger.Day day : daily.days()) {
			Instant start = day.date().atStartOfDay(KST).toInstant();
			Instant end = day.date().plusDays(1).atStartOfDay(KST).toInstant();
			long netCashFlow = day.cashIn().won() - day.cashOut().won();
			rows.add(new SimulationTimeline(simulationRunId, "DAILY", start, end, null,
					day.startingBalance().won(), day.cashIn().won(), day.cashOut().won(),
					day.endingBalance().won(), netCashFlow, "SCENARIO", now,
					day.confidence(), buildDailyEventsJson(day.events())));
		}
		appendMonthlyRows(rows, simulationRunId, monthly, "SCENARIO", now);
		appendMonthlyRows(rows, simulationRunId, baselineMonthly, "BASELINE", now);
		return rows;
	}

	private void appendMonthlyRows(List<SimulationTimeline> rows, long simulationRunId,
			MonthlyProjection projection, String dataType, Instant now) {
		List<MonthlyProjection.Month> months = projection.months();
		for (int i = 0; i < months.size(); i++) {
			MonthlyProjection.Month month = months.get(i);
			LocalDate monthStart = month.month().atDay(1);
			Instant start = monthStart.atStartOfDay(KST).toInstant();
			Instant end = month.month().plusMonths(1).atDay(1).atStartOfDay(KST).toInstant();
			rows.add(new SimulationTimeline(simulationRunId, "MONTHLY", start, end, i,
					month.startingBalance().won(), month.cashIn().won(), month.cashOut().won(),
					month.endingBalance().won(), month.netCashFlow().won(), dataType, now,
					null, null));
		}
	}

	/**
	 * {@code days[].events[]} — SIM-03 계약 6키(eventId·label·direction·amount·status·sourceType)로
	 * 직렬화한다. {@code date}는 담지 않는다 — 이미 그 {@code Day}의 날짜와 같다. {@code status}는
	 * {@link CashflowEntry.Origin}, {@code amount}는 방향과 분리한 절대값이다(계약 예시 참고).
	 *
	 * <p>⚠️ {@code label}은 지금 항상 {@code null}이다({@code RestTwinSnapshotClient}가 채우지 않는다).
	 * 카드 전개로 이 값을 채우는 코드를 추가할 때, 계좌번호·거래 상대방 실명을 담지 않는지(NFR-006)
	 * 반드시 다시 확인할 것.
	 */
	private String buildDailyEventsJson(List<CashflowEntry> events) {
		List<Map<String, Object>> items = new ArrayList<>(events.size());
		for (CashflowEntry entry : events) {
			Map<String, Object> item = new LinkedHashMap<>();
			item.put("eventId", entry.eventId());
			item.put("label", entry.label());
			item.put("direction", entry.direction().name());
			item.put("amount", entry.amount().abs().won());
			item.put("status", entry.origin().name());
			item.put("sourceType", entry.sourceType());
			items.add(item);
		}
		return objectMapper.writeValueAsString(items);
	}

	/**
	 * 카드 때문에 생긴 한계를 {@code dataBasis.limitations} 에 덧붙인다
	 * (BE-025-1, Spec 2026-09-15 §구현범위 6·7, FR-TWIN-008).
	 *
	 * <p><b>카드 제목·효과 ID 를 문구에 싣지 않는다</b> — 이 값은 SIM-02 응답과 로그로 나간다
	 * (NFR-006, NFR-032). 몇 건인지까지만 밝히고 무엇인지는 카드 조회로 확인하게 둔다.
	 *
	 * <p>"30일 일별 지표는 카드 반영 전 기준" 문구는 <b>여기 넣지 않는다.</b> {@link
	 * #buildRiskBasisJson(com.ssafy.apseogage.simulation.engine.domain.DailyRiskBasis, int)} 가
	 * {@code dailyRisk.riskBasis.limitations} 에만 싣는다 — 그 문구는 일별 축 전용 사유이지 카드
	 * 전반에 대한 한계가 아니다. 둘 다에 실으면 SIM-02 응답에서 같은 문장이 두 번 보인다
	 * (REVIEW BE-025-1 후속 MEDIUM — dataBasis 와 dailyRisk.riskBasis 중복).
	 *
	 * <p>카드가 아예 없는 Run 은 문구를 붙이지 않는다 — 기본 예상 Run 의 저장값이 이번 변경
	 * 전후로 같아야 한다(§예외상황 1). 판단 기준은 <b>세 가지 카운트가 전부 0</b> 이다.
	 * {@code unresolvedEffectCount} 를 이 가드에서 빼면 정확히 지금 가장 흔한 경우가 조용해진다 —
	 * 켜져 있고 실행 월도 확정된 카드인데 효과가 {@code SALES_RATE}·{@code COST_RATE} 뿐이라
	 * 하나도 전개되지 않는 경우(OQ-031 OPEN)다. 그러면 앞의 두 카운트가 모두 0 이라 여기서
	 * 반환해 버리고, 사장님은 카드를 넣었는데 결과가 한 푼도 안 움직이는 이유를 못 본다
	 * (BR-013 위반 — Spec §핵심설계 4 가 "반드시 싣는다" 고 적은 지점).
	 */
	private static List<String> withCardLimitations(List<String> base,
			int disabledCardCount, int unscheduledCardCount, int unresolvedEffectCount) {
		if (disabledCardCount == 0 && unscheduledCardCount == 0 && unresolvedEffectCount == 0) {
			return base;
		}
		List<String> limitations = new ArrayList<>(base);
		// 제외 사유를 합치지 않는다 (BE-025-1 REVIEW HIGH-3) — "꺼 둔 카드" 와 "실행 월이 없는
		// 카드" 는 사용자가 할 일이 다르다. 합쳐서 한 문구로 쓰면 둘 중 하나는 거짓이 된다.
		if (disabledCardCount > 0) {
			limitations.add("사용하지 않음으로 꺼 둔 계획 카드 " + disabledCardCount
					+ "건은 계산에서 제외했습니다.");
		}
		if (unscheduledCardCount > 0) {
			limitations.add("실행 월이 확정되지 않은 계획 카드 " + unscheduledCardCount
					+ "건은 계산에서 제외했습니다.");
		}
		if (unresolvedEffectCount > 0) {
			// "기준값이 없어" 라고 단정하지 않는다 (BE-025-1 REVIEW HIGH-3) — CardEffectExpander 가
			// 효과를 unresolved 로 빼는 사유는 분모 부재 하나가 아니다: valueOperation=REPLACE,
			// scope!=STORE, RECURRING+WEEKLY, 회차 구간 겹침, 평가 기간 초과도 같은 목록에 담긴다.
			// 그중 하나만 참인 문구를 전부에 붙이면 나머지 경우엔 사용자에게 틀린 이유를 말하는
			// 것이라 BR-013 을 어긴다. 사유를 가리지 않는 문구만 쓴다.
			limitations.add("계획 카드 효과 " + unresolvedEffectCount
					+ "건은 계산 조건을 충족하지 않아 반영하지 못했습니다.");
		}
		return limitations;
	}

	/**
	 * {@code cause_contributions} — {@code AI-06} {@code ResultExplanationReader}가 읽는 4키
	 * (cardId·label·impactAmount·share)와 정확히 같은 이름으로 직렬화한다. 카드가 없거나
	 * ({@code cards}가 비었거나) 상한을 넘었으면({@code limitExceeded}) 빈 배열이다(§예외상황 1·5).
	 *
	 * <p>패키지 전용 static 이다 — {@code SimulationJobWorker} 인스턴스 없이도 테스트가 이 메서드를
	 * 직접 불러 실제 직렬화 결과로 왕복 검증할 수 있다(REVIEW HIGH-2a, 2026-09-11 재검토). 인스턴스
	 * 상태를 쓰지 않으므로 정적으로 바꿔도 동작은 그대로다.
	 */
	static String buildCauseContributionsJson(ObjectMapper objectMapper, CauseAttribution causeAttribution) {
		List<Map<String, Object>> items = new ArrayList<>(causeAttribution.cards().size());
		for (CauseAttribution.CardAttribution card : causeAttribution.cards()) {
			Map<String, Object> item = new LinkedHashMap<>();
			item.put("cardId", card.cardPublicId());
			item.put("label", card.label());
			item.put("impactAmount", card.impactAmount().won());
			item.put("share", card.share());
			items.add(item);
		}
		return objectMapper.writeValueAsString(items);
	}

	/**
	 * {@code comparison_metrics} — V1 마이그레이션 COMMENT("추가 금융비용 / 신규 부채 / 일정 지연 /
	 * 계획 변경량")와 SIM-02 응답 계약(sim.md)의 네 키.
	 *
	 * <p>{@code changedCardCount} 는 실제로 계산에 반영된 카드 수다 (BE-025-1 §구현범위 8) —
	 * 제외된 카드(실행 월 없음)는 세지 않는다. 나머지 셋은 대출·일정 모델이 없어 계산할 근거가
	 * 없으므로 0으로 둔다. 근거가 없는데 값을 지어내지 않는다.
	 */
	private String buildComparisonMetricsJson(int changedCardCount) {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("additionalFinanceCost", 0L);
		json.put("newDebt", 0L);
		json.put("scheduleDelayDays", 0);
		json.put("changedCardCount", changedCardCount);
		return objectMapper.writeValueAsString(json);
	}

	/**
	 * {@code comparison_summary} — 저장 당시 기본 예상과의 차이 요약 (FR-RES-002, FR-RES-017,
	 * V1 마이그레이션 COMMENT). {@link ComparisonDelta}를 그대로 옮긴다 — 여기서 다시 계산하지 않는다.
	 */
	private String buildComparisonSummaryJson(ComparisonDelta delta, CauseAttribution causeAttribution) {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("baseMonth", delta.baseMonth().toString());
		json.put("twinVersion", delta.twinVersion());
		json.put("engineVersion", delta.engineVersion());
		json.put("annualNetCashFlowDelta", delta.annualNetCashFlowDelta().won());
		List<Map<String, Object>> months = new ArrayList<>(delta.months().size());
		for (ComparisonDelta.MonthDelta month : delta.months()) {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("month", month.month().toString());
			m.put("cashIn", month.cashIn().won());
			m.put("cashOut", month.cashOut().won());
			m.put("netCashFlow", month.netCashFlow().won());
			m.put("endingBalance", month.endingBalance().won());
			months.add(m);
		}
		json.put("months", months);
		// 카드 수 상한 초과(§예외상황 5) — 부분 목록 대신 사유를 남긴다. 지금은 카드 전개가 없어
		// 도달하지 않는다.
		json.put("limitations", causeAttribution.limitExceeded()
				? List.of("카드 수가 상한을 넘어 원인 기여도를 계산하지 않았습니다.")
				: List.of());
		return objectMapper.writeValueAsString(json);
	}

	// ─────────────────────────────────────────────────────────
	// 확인 지점 · heartbeat · 실패 확정
	// ─────────────────────────────────────────────────────────

	/**
	 * 안전한 계산 경계에서 취소·Timeout·lease 를 확인한다 (계약 §Lease·Timeout·취소).
	 * Thread 강제 종료를 쓰지 않는다 — 협력적으로 멈춘다.
	 */
	/**
	 * 탐색 루프가 후보마다 물어보는 취소 신호 (2026-09-14 사용자 결정 — "취소 버튼을 누르면
	 * 바로 멈춘다").
	 *
	 * <p><b>1초에 한 번만 DB를 본다.</b> {@link #checkpoint}와 같은 조회지만 그쪽은 단계 사이에서
	 * 몇 번 부르는 반면 이 신호는 후보마다 불린다 — 후보 1,000개면 조회도 1,000번이다. 주기를
	 * 제한해 60초 탐색에 최대 60회로 묶는다. 취소 반응이 최대 1초 늦어지는 대신, 취소를
	 * 안 눌렀을 때의 비용이 사실상 없다.
	 *
	 * <p>여기서는 예외를 던지지 않는다 — 탐색을 중간에 끊고 나면 {@code runOptimization}이
	 * 저장 직전 {@link #checkpoint}에서 취소를 다시 확인해 결과를 공개하지 않고 끝낸다
	 * (FR-JOB-008 "취소된 Job의 부분 결과를 공개하지 않는다").
	 */
	/** 1등 후보의 배정 — 실행 정책 관점 1등, 그 관점이 비었으면 다른 관점 1등. 두 관점 모두 비면 {@code null}. */
	private static List<PlacementAssignment> topAssignments(
			AutoPlacementSearch.Result result, OperatingPolicy policy) {
		List<PlacementAssignment> keepTop = result.rankedCandidates().isEmpty()
				? null : result.rankedCandidates().get(0).assignments();
		List<PlacementAssignment> revenueTop = result.rankedMaxRevenueCandidates().isEmpty()
				? null : result.rankedMaxRevenueCandidates().get(0).assignments();
		// 실행 정책 관점이 비었으면(V8 MAX_REVENUE 에 매출 없음, OQ-036) 다른 관점 1등으로 표를 만든다 —
		// 유효 후보가 있는데 goalEvaluation 이 null 이면 "후보 없음"으로 읽힌다(opt.md OPT-02).
		return policy.profileType() == OperatingPolicy.ProfileType.KEEP_RESERVE
				? (keepTop != null ? keepTop : revenueTop)
				: (revenueTop != null ? revenueTop : keepTop);
	}

	private BooleanSupplier cancelSignal(Execution ctx) {
		AtomicLong lastCheckedAtMillis = new AtomicLong(0);
		AtomicBoolean cancelled = new AtomicBoolean();
		return () -> {
			if (cancelled.get()) {
				return true;
			}
			long now = clock.millis();
			if (now - lastCheckedAtMillis.get() < CANCEL_POLL_INTERVAL_MILLIS) {
				return false;
			}
			lastCheckedAtMillis.set(now);
			boolean requested = jobs.findByPublicId(ctx.job.getPublicId())
					.map(fresh -> fresh.getCancelRequestedAt() != null)
					.orElse(false);
			if (requested) {
				cancelled.set(true);
				log.info("탐색 중 취소를 확인했다 — 후보 열거를 멈춘다 jobId={}", ctx.job.getPublicId());
			}
			return requested;
		};
	}

	private void checkpoint(Execution ctx) {
		if (ctx.lostLease.get()) {
			throw new Interrupted("LEASE_LOST", "heartbeat 가 거부됐다 — 다른 워커가 잡았다");
		}
		if (clock.instant().isAfter(ctx.deadline)) {
			throw new Failure(JobFailure.JOB_EXECUTION_TIMEOUT, null);
		}
		if (Thread.currentThread().isInterrupted()) {
			throw new Interrupted("TIMEOUT", "heartbeat 스레드가 마감 초과로 중단시켰다");
		}
		Optional<SimulationJob> fresh = jobs.findByPublicId(ctx.job.getPublicId());
		if (fresh.isPresent() && fresh.get().getCancelRequestedAt() != null) {
			settleCancelIfRequested(ctx);
			throw new Interrupted("CANCELLED", "취소 요청을 확인 지점에서 발견했다");
		}
	}

	private void settleCancelIfRequested(Execution ctx) {
		Integer confirmed = tx.execute(s -> jobs.confirmCancelled(ctx.job.getPublicId(), clock.instant()));
		if (Integer.valueOf(1).equals(confirmed)) {
			log.info("취소 확정 — 부분 결과는 공개하지 않는다");
		}
	}

	/** heartbeat 스레드. lease 연장 + 마감 감시. 실행 스레드가 막혀 있어도 돈다. */
	private void beat(Execution ctx) {
		try {
			Instant now = clock.instant();
			if (now.isAfter(ctx.deadline) && ctx.timedOut.compareAndSet(false, true)) {
				// 협력적 확인 지점에 도달하지 못하는 실행 — 강제로 확정하고 스레드를 깨운다.
				fail(ctx, JobFailure.JOB_EXECUTION_TIMEOUT, null);
				ctx.thread.interrupt();
				return;
			}
			Integer extended = tx.execute(s -> jobs.heartbeat(ctx.job.getPublicId(), workerId,
					ctx.attempt, now.plus(props.leaseDuration()), now));
			if (!Integer.valueOf(1).equals(extended)) {
				ctx.lostLease.set(true);
				meters.counter("simulation_job_lease_lost_total").increment();
			}
		} catch (RuntimeException e) {
			// heartbeat 한 번 실패는 다음 주기가 만회한다. lease 는 heartbeat 의 3배다.
			log.warn("heartbeat 실패 jobId={}", ctx.job.getPublicId(), e);
		}
	}

	private void progress(Execution ctx, JobStage stage, ProgressUnit unit, int processed, Integer total) {
		tx.executeWithoutResult(s -> jobs.updateProgress(ctx.job.getPublicId(), workerId, ctx.attempt,
				stage.name(), unit.name(), processed, total, clock.instant()));
	}

	/**
	 * @return outcome 라벨
	 */
	private String fail(Execution ctx, JobFailure failure, Throwable cause) {
		// jobId 를 파라미터로 싣는다 — 이 메서드는 heartbeat 스레드(Timeout 확정)에서도 불리고,
		// 그 스레드에는 MDC 가 없어 MDC 에만 기대면 그 로그만 추적 불가가 된다 (NFR-024).
		String jobId = ctx.job.getPublicId();
		if (cause != null) {
			// PII 차단은 원인을 만드는 지점(RestTwinSnapshotClient 등 어댑터)의 메시지 내용 자체를
			// 안전하게 만드는 방식으로 한다 — 여기서 cause 를 지우면 PII 와 무관한 계산 불변식
			// 예외(GoalEvaluation·ComparisonDelta·Timeline 등)의 진단 정보까지 사라진다
			// (Spec 2026-09-11-simulation-input-integrity §핵심 설계 6 정정, REVIEW HIGH·M-1·M-2).
			log.warn("실행 실패 jobId={} code={} retryable={}",
					jobId, failure.name(), failure.retryable(), cause);
		} else {
			log.warn("실행 실패 jobId={} code={} retryable={}",
					jobId, failure.name(), failure.retryable());
		}
		Integer updated = tx.execute(s -> jobs.completeFailure(ctx.job.getPublicId(), workerId,
				ctx.attempt, failure.name(), failure.message(), failure.retryable(), clock.instant()));
		if (!Integer.valueOf(1).equals(updated)) {
			// 취소가 먼저였거나 lease 를 잃었다. 실패도 우리 것이 아니다.
			settleCancelIfRequested(ctx);
		}
		return "FAILED";
	}

	private Map<String, Object> readInput(String json) {
		if (json == null || json.isBlank()) {
			return Map.of();
		}
		try {
			return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
		} catch (RuntimeException e) {
			throw new IllegalArgumentException("입력 Snapshot 을 읽을 수 없다", e);
		}
	}

	private static String requestIdFromMdc() {
		String id = MDC.get(RequestIdFilter.MDC_KEY);
		return id == null ? "worker" : id;
	}

	/** 한 실행의 문맥. heartbeat 스레드와 공유한다. */
	private static final class Execution {
		final SimulationJob job;
		final String requestId = MDC.get(RequestIdFilter.MDC_KEY);
		final int attempt;
		final Instant deadline;
		final Thread thread = Thread.currentThread();
		final AtomicBoolean lostLease = new AtomicBoolean();
		final AtomicBoolean timedOut = new AtomicBoolean();

		Execution(SimulationJob job, int attempt, Instant deadline) {
			this.job = job;
			this.attempt = attempt;
			this.deadline = deadline;
		}
	}

	/** 실패 코드가 정해진 중단. {@link #fail} 이 확정한다. */
	private static final class Failure extends RuntimeException {
		final JobFailure failure;

		Failure(JobFailure failure, Throwable cause) {
			super(failure.name(), cause);
			this.failure = failure;
		}
	}

	/** 실패가 아닌 중단 — 취소 확정·lease 상실·이미 확정된 Timeout. 더 쓸 것이 없다. */
	private static final class Interrupted extends RuntimeException {
		final String outcome;

		Interrupted(String outcome, String reason) {
			super(reason);
			this.outcome = outcome;
		}
	}
}
