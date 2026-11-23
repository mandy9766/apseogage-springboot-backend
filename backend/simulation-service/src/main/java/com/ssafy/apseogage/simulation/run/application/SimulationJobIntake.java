package com.ssafy.apseogage.simulation.run.application;

import com.ssafy.apseogage.simulation.backtest.application.BacktestExecutor;
import com.ssafy.apseogage.simulation.backtest.infrastructure.BacktestSeedDataset;
import com.ssafy.apseogage.simulation.card.domain.CardExecutionValidator;
import com.ssafy.apseogage.simulation.card.domain.CardExecutionValidator.InputOrigin;
import com.ssafy.apseogage.simulation.card.domain.CardExecutionValidator.Issue;
import com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardSnapshotRepository;
import com.ssafy.apseogage.simulation.common.api.PublicId;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.common.error.ErrorResponse;
import com.ssafy.apseogage.simulation.common.event.Topics;
import com.ssafy.apseogage.simulation.engine.domain.SimulationEngine;
import com.ssafy.apseogage.simulation.outbox.application.OutboxAppender;
import com.ssafy.apseogage.simulation.run.domain.JobIdempotencyKey;
import com.ssafy.apseogage.simulation.run.domain.JobStatus;
import com.ssafy.apseogage.simulation.run.domain.SimulationJob;
import com.ssafy.apseogage.simulation.run.infrastructure.JobIdempotencyKeyRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationJobRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationResultRepository;
import com.ssafy.apseogage.simulation.scenario.infrastructure.JdbcScenarioVersionRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * Simulation Job 영속 접수 (FR-JOB-003, FR-JOB-006, OQ-012, 계약: simulation-job-contract.md).
 *
 * <p><b>접수 성공 = 이 트랜잭션의 commit 이다.</b> Gateway 는 여기(Internal REST)를 호출하고
 * commit 이 확인된 뒤에만 사용자에게 {@code 202} 와 {@code jobId} 를 반환한다.
 *
 * <p>Job(정규화된 입력 포함)과 {@code SIMULATION_JOB_REQUESTED} Outbox 를
 * <b>같은 트랜잭션</b>으로 저장한다. commit 후 Kafka 가 죽어 있어도
 * Job·Outbox 가 남아 Publisher 가 재발행한다 (NFR-016, NFR-020).
 *
 * <p>멱등 판정은 DB 가 한다 (BR-022 — Redis 판정 금지):
 * <ul>
 *   <li>{@code operationScope} 는 서버가 {@code jobType} 에서 결정한다 —
 *       클라이언트 지정 scope·해시를 신뢰하지 않는다
 *   <li>같은 키·같은 요청 해시 → 기존 canonical Job 반환 ({@code reused=true})
 *   <li>같은 키·다른 요청 해시 → {@code 409 IDEMPOTENCY_KEY_REUSED}
 *   <li><b>다른 키·같은 요청 해시</b>이고 그 Job 이 {@code QUEUED}·{@code RUNNING} 이면
 *       새 Job 을 만들지 않고 그 키를 기존 canonical Job 에 매핑해 {@code reused=true} 로 반환
 *   <li>동시 접수 → UNIQUE 충돌을 받은 쪽이 다시 조회해 하나의 Job 으로 수렴
 * </ul>
 *
 * <p><b>키가 다른 중복은 왜 따로 막는가.</b> 실제 중복은 응답이 늦어 사용자가 다시 누르거나,
 * 탭이 두 개거나, 프론트가 재시도하며 새 UUID 를 만들 때 온다. 그때 키는 다르고 본문은 같다.
 * 키만 보면 같은 계산이 두 번 돌고, 사업장당 계산 Job 하나라는 워커 규칙과도 어긋난다.
 * 끝난 Job 은 병합 대상이 아니다 — 같은 계획을 다시 돌리는 것은 정상적인 재실행이다.
 */
@Service
public class SimulationJobIntake {

	private static final Logger log = LoggerFactory.getLogger(SimulationJobIntake.class);

	/**
	 * ACTIVE 자동 재평가의 {@code trigger} (BE-041, FR-RES-021 · BR-048).
	 *
	 * <p>{@code FINANCIAL_TWIN_UPDATED} Consumer 만 쓴다. HTTP 경로는 이 값을 거부한다 —
	 * {@link #requireReevaluationTrigger(String)} 주석 참조.
	 */
	public static final String TWIN_UPDATED_TRIGGER = "TWIN_UPDATED";

	private final SimulationJobRepository repository;
	private final JobIdempotencyKeyRepository keys;
	private final OutboxAppender outbox;
	private final TransactionTemplate transaction;
	private final ObjectMapper objectMapper;
	private final Clock clock;
	private final JdbcScenarioVersionRepository scenarioVersions;
	private final JdbcCardSnapshotRepository cards;
	private final SimulationResultRepository results;

	public SimulationJobIntake(SimulationJobRepository repository, JobIdempotencyKeyRepository keys,
			OutboxAppender outbox, TransactionTemplate transaction, ObjectMapper objectMapper,
			Clock clock, JdbcScenarioVersionRepository scenarioVersions, JdbcCardSnapshotRepository cards,
			SimulationResultRepository results) {
		this.repository = repository;
		this.keys = keys;
		this.outbox = outbox;
		this.transaction = transaction;
		this.objectMapper = objectMapper;
		this.clock = clock;
		this.scenarioVersions = scenarioVersions;
		this.cards = cards;
		this.results = results;
	}

	/**
	 * Job 을 접수한다.
	 *
	 * <p>{@link TransactionTemplate} 을 쓰는 이유: UNIQUE 충돌(동시 접수 경합)을 잡은 뒤
	 * <b>새 트랜잭션</b>으로 기존 Job 을 다시 조회해야 한다. 충돌이 난 트랜잭션은 이미
	 * abort 상태라 그 안에서는 어떤 쿼리도 실행할 수 없다.
	 */
	public IntakeResult accept(IntakeCommand command) {
        return accept(command, () -> {});
    }

    /** Resolve the public request before re-reading mutable server-owned policy/readiness. */
    public Optional<IntakeResult> replayPublicSimulation(long user,long business,long store,String scenario,
            long version,long twin,int horizon,String key){
        return transaction.execute(status -> findByKey(business,JobType.SIMULATION.operationScope(),key)
            .or(()->repository.findByBusinessIdAndOperationScopeAndIdempotencyKey(business,JobType.SIMULATION.operationScope(),key)).map(job->{
            if(!Long.valueOf(user).equals(job.getRequestedByUserId()) || job.getStoreId()!=store)throw BusinessException.notFound();
            var input=objectMapper.readTree(job.getInput());
            if(job.getRetryOfJobId()!=null || !scenario.equals(job.getScenarioPublicId()) || !Long.valueOf(version).equals(job.getScenarioVersionNo())
                || job.getTwinVersionNo()!=twin || !input.path("horizonMonths").isIntegralNumber()
                || input.path("horizonMonths").intValue()!=horizon || !"SIM01".equals(input.path("publicOperation").asText()))
                throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
            return toReusedResult(job);
        }));
    }
    /** Public route prerequisites run only for new work, after durable replay/deduplication. */
    public IntakeResult accept(IntakeCommand command, Runnable beforeNewAdmission) {
		JobType jobType = command.jobType();
		String canonicalInput = canonicalJson(command.input());
		// 추적 ID·인증 토큰은 해시에서 제외한다 (계약 §내부 접수).
		String requestHash = sha256(
				"storeId=" + command.storeId()
						+ "|scenarioId=" + command.scenarioId()
						+ "|scenarioVersion=" + command.scenarioVersion()
						// BACKTEST 도 포함한다 — simulation-job-contract.md:35 "Twin 버전"은 조건부가
						// 아니다. requestHash 공식은 바꾸지 않는다(Spec §구현범위 1-5, 2026-09-16 리뷰로
						// 복원 — twinVersion 을 빼면 bt.md 의 "동일 키·다른 본문 → 409" 인수조건이
						// 깨지고, BT-01 응답의 twinVersion 이 요청자가 보낸 값과 달라진다).
						+ "|twinVersion=" + command.twinVersion()
						+ "|jobType=" + jobType.name()
						+ "|input=" + canonicalInput);

		try {
			return transaction.execute(status ->
					tryAccept(command, jobType, canonicalInput, requestHash, beforeNewAdmission));
		} catch (DataIntegrityViolationException race) {
			// Caller-owned BE-041 transaction must roll back claim/cancellation before Kafka retries.
			if (org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()) throw race;
			// 같은 키가 동시에 들어왔거나(job_idempotency_key_uq),
			// 키는 다른데 같은 계산이 동시에 들어왔다(simulation_job_active_request_uq).
			// 어느 쪽이든 이긴 쪽이 commit 됐으므로 새 트랜잭션에서 다시 해석한다.
			log.info("동시 접수 경합 — 기존 Job 으로 수렴한다 businessId={} key={}",
					command.businessId(), command.idempotencyKey());
			return transaction.execute(status ->
					resolveExisting(command, jobType, requestHash));
		}
	}

	private IntakeResult tryAccept(IntakeCommand command, JobType jobType,
			String canonicalInput, String requestHash, Runnable beforeNewAdmission) {

		Optional<SimulationJob> byKey = findByKey(
				command.businessId(), jobType.operationScope(), command.idempotencyKey());
		if (byKey.isPresent()) {
			return asExisting(byKey.get(), requestHash);
		}

		// 키는 처음 보는데 같은 계산이 이미 돌고 있으면 새 Job 을 만들지 않는다.
		// 이 키를 그 Job 에 붙여 두 키 모두 같은 jobId 를 복원하게 한다.
		Optional<SimulationJob> active = repository.findActiveByRequestHash(
				command.businessId(), jobType.operationScope(), requestHash);
		if (active.isPresent()) {
			SimulationJob canonical = active.get();
			mapKeyTo(command, jobType, requestHash, canonical);
			log.info("키가 다른 중복 접수 — 실행 중 Job 으로 병합한다 businessId={} key={} jobId={}",
					command.businessId(), command.idempotencyKey(), canonical.getPublicId());
			return asExisting(canonical, requestHash);
		}

		beforeNewAdmission.run();

		// BACKTEST 에는 시나리오가 없다(QA-009 Spec §구현범위 1-2) — 해석·검증을 건너뛴다.
		// scenarioVersionId 는 null 로 남고, DB CHECK(simulation_job_scenario_basis_ck)가
		// SIMULATION/OPTIMIZATION/REEVALUATION 에는 여전히 이 값을 필수로 강제한다.
		Long scenarioVersionId = null;
		if (jobType != JobType.BACKTEST) {
			// BR-020 — 접수 시점에 (businessId, storeId, scenarioPublicId, scenarioVersionNo) 를
			// scenario_version 내부 PK 로 고정한다. 존재하지 않으면 BusinessException.notFound() 가
			// 그대로 전파돼 접수를 거부한다 (규약 §2 — 타 사업장도 같은 404).
			scenarioVersionId = scenarioVersions.historical(
					command.businessId(), command.storeId(), command.scenarioId(), command.scenarioVersion())
					.versionId();
		} else {
			// QA-009 Spec §예외상황 — Job·Outbox 를 만들기 전에 데이터셋 자체를 확인한다.
			validateBacktestInput(command.input());
		}

		String triggerType = "USER_REQUESTED";
		if (jobType == JobType.REEVALUATION) {
			triggerType = requireReevaluationTrigger(command.trigger());

			// BE-039 §구현범위 6, §핵심설계 5 (OQ-047 ③) — 완료 Job·결과 재사용을 접수 전에
			// 조회한다. V28은 원본 REEVALUATION만 유일하게 유지하며, 조회는 재시도를 포함한
			// 최신 Job 1건을 선택한다. 있으면 그것이 현재 재사용할
			// Job 이다 — findActiveByRequestHash(QUEUED·RUNNING 만 봄)가 놓치는 완료(SUCCEEDED)
			// 재사용을 이 조회가 메운다. 요청 본문(input) 이 달라도 이 basis 로는 새 Job 을 만들
			// 수 없다 — DB UNIQUE 가 이미 그렇게 강제한다. 그래서 asExisting()의 해시 대조 없이
			// 바로 canonical Job 을 반환한다.
			Optional<SimulationJob> basis = repository.findReevaluationBasis(
					command.businessId(), scenarioVersionId, command.twinVersion(),
					SimulationEngine.ENGINE_VERSION);
			if (basis.isPresent()) {
				SimulationJob canonical = basis.get();
				mapKeyTo(command, jobType, requestHash, canonical);
				log.info("같은 재평가 기준 — 완료·진행 Job 재사용 businessId={} jobId={}",
						command.businessId(), canonical.getPublicId());
				return toReusedResult(canonical);
			}
		}

		// BE-034 §구현범위 1 — 실행 월 미선택 등 입력 형식 위반이 있으면 Job 을 만들지 않고
		// 여기서 거부한다. 기준월은 "오늘"로 고정한다(사용자 결정, 2026-09-14) — Twin 조회 없이
		// 판정 가능한 범위로 좁힌 것이다. 위에서 고정한 scenarioVersionId(=이 Job 이 실행할 바로
		// 그 버전)로 카드를 읽는다 — "current" 포인터가 아니다.
		// BACKTEST 는 카드가 없다 — 검증 자체가 성립하지 않는다(QA-009 Spec §구현범위 1-2).
		if (jobType != JobType.BACKTEST) {
			rejectIfInvalidCardInputs(scenarioVersionId);
		}

		String publicId = PublicId.generate(PublicId.Prefix.JOB).value();
		Instant now = clock.instant();
		SimulationJob job = SimulationJob.queued(
				publicId,
				command.businessId(),
				command.storeId(),
				command.scenarioId(),
				command.scenarioVersion(),
				scenarioVersionId,
				command.twinVersion(),
				// BACKTEST 는 SimulationEngine 을 거치지 않는다(§핵심설계 5) — 그 버전을 적으면
				// simulation_job 과 simulation_run 이 같은 Job 에 대해 서로 다른(그리고 job 쪽은
				// 실행되지도 않은) 계산식 버전을 주장하게 된다(2026-09-16 3라운드 리뷰).
				jobType == JobType.BACKTEST ? BacktestExecutor.VERSION : SimulationEngine.ENGINE_VERSION,
				command.idempotencyKey(),
				jobType.operationScope(),
				requestHash,
				jobType.name(),
				canonicalInput,
				triggerType,
				now,
				now,
				command.requestedByUserId());
		repository.save(job);
		mapKeyTo(command, jobType, requestHash, job);

		appendJobRequestedEvent(job, command.requestId());

		return new IntakeResult(publicId, jobType.name(), JobStatus.QUEUED,
				command.scenarioVersion(), command.twinVersion(), now, false, null);
	}

	/** 키를 canonical Job 에 매핑한다. 최초 접수와 병합 모두 같은 경로다. */
	private void mapKeyTo(IntakeCommand command, JobType jobType, String requestHash,
			SimulationJob canonical) {
		keys.save(JobIdempotencyKey.of(
				command.businessId(),
				jobType.operationScope(),
				command.idempotencyKey(),
				requestHash,
				canonical.getSimulationJobId(),
				clock.instant()));
	}

	/**
	 * 키 → canonical Job. 매핑 테이블이 정본이다 — 병합된 키는 Job 행의
	 * {@code idempotency_key} 에 없기 때문이다.
	 */
	private Optional<SimulationJob> findByKey(long businessId, String operationScope, String key) {
		return keys.findByBusinessIdAndOperationScopeAndIdempotencyKey(
						businessId, operationScope, key)
				.flatMap(mapping -> repository.findById(mapping.getCanonicalJobId()));
	}

	/** Retry aliases survive the canonical job's completion; older retries only stored their first key. */
	Optional<IntakeResult> findExistingRetry(long businessId, String scope, String key, String requestHash) {
		return findByKey(businessId, scope, key)
				.or(() -> repository.findByBusinessIdAndOperationScopeAndIdempotencyKey(businessId, scope, key))
				.map(existing -> asExisting(existing, requestHash));
	}

	/**
	 * 카드 실행 조건을 검사하고, 위반이 있으면 Job 을 만들지 않고 거부한다(BE-034 §구현범위 1,
	 * FR-SCN-023, 요구사항 정의서 #work-be-034). {@code baseMonth}는 이 접수 시각의 달로
	 * 고정한다 — 별도 Twin 조회 없이 판정 가능한 범위로 좁힌 결정이다(사용자 결정, 2026-09-14).
	 *
	 * <p>{@code scenarioVersionId}는 위에서 이미 {@code scenarioVersions.historical(...)}로
	 * 고정한, 이 Job 이 실제로 실행할 바로 그 버전이다 — {@code CardValidationService}(current
	 * 포인터 기준)를 그대로 재사용하지 않는다. Job 은 "current" 가 아니라 <b>접수 시점에 고정한
	 * 임의 시나리오 버전</b>으로 실행되므로(BR-020과 같은 원칙), current 만 검사하는 경로를
	 * 쓰면 "current" 포인터가 아직 설정되지 않았거나 다른 버전을 가리키는 정상적인 접수까지
	 * 잘못 거부하게 된다.
	 *
	 * <p>한 요청에 위반이 여러 건이면 카드 순서 → 카드 내부 검사 순서로 <b>첫 번째</b> 것을
	 * 대표 {@code code}로 쓰고, 전체는 {@code details[]}에 담는다 — 같은 입력이면 항상 같은
	 * 코드가 나와야 프론트 분기가 흔들리지 않는다(결정론).
	 *
	 * <p><b>접수 경로 밖에서도 부른다.</b> CARD-06의 동기(200) 경로는 Job 접수를 거치지 않고
	 * 그 자리에서 계산하므로 이 메서드를 직접 부르지 않으면 같은 API가 조합 수에 따라 검증
	 * 여부가 갈린다 — 불완전한 카드가 "현금 부족"으로 잘못 안내되는 원인이 된다(BE-033 검토).
	 * 두 경로가 같은 판정을 쓰도록 공개한다.
	 */
	public void rejectIfInvalidCardInputs(long scenarioVersionId) {
		YearMonth baseMonth = YearMonth.now(clock);
		List<ErrorResponse.FieldError> details = new ArrayList<>();
		ErrorCode leadCode = null;
		for (var card : cards.findAll(scenarioVersionId)) {
			for (Issue issue : CardExecutionValidator.validate(card, baseMonth, InputOrigin.CURRENT)) {
				if (leadCode == null) {
					leadCode = issue.code();
				}
				details.add(new ErrorResponse.FieldError(
						"cards[" + card.cardId() + "]." + issue.field(), issue.code().name(), null));
			}
		}
		if (leadCode != null) {
			throw new BusinessException(leadCode, details);
		}
	}

	/**
	 * QA-009 — BACKTEST 접수 전용 검증 (Spec §예외상황, docs/api-spec/endpoints/bt.md [BT-01] §4).
	 * Job·Outbox 를 만들기 전에 거부한다.
	 *
	 * <ul>
	 *   <li>{@code datasetType} 은 {@code SEED} 만 지원한다 — {@code BUSINESS_HISTORY} 는
	 *       과거 실적 공급자(BE-020)가 코드 0줄이라 400 이다(요구사항 축소가 아니라 선행 부재)
	 *   <li>{@code evaluationBaseMonth} 는 {@code 2026-06} 고정이다 — Fixture 가 12개월을
	 *       완주하는 유일한 후보다(OQ-021 은 대신 확정하지 않는다)
	 *   <li>{@code seedVersion} 은 {@code datasetType=SEED} 면 필수다
	 *   <li>{@code trainMonths}·{@code testMonths}·{@code baseDate} 는 서버 고정 계약이라
	 *       Request 로 받지 않는다 — 보내면 400 이다
	 *   <li>SEED Fixture 자체가 12개월 미만이면 422 {@code INSUFFICIENT_DATA_PERIOD} 다(FR-BT-004).
	 *       Fixture 는 동결(INF-003)이라 지금은 항상 12개월이지만, 다음 버전이 부족할 가능성에
	 *       대비해 확인은 남겨 둔다
	 * </ul>
	 */
	private void validateBacktestInput(Map<String, Object> input) {
		if (input.containsKey("trainMonths") || input.containsKey("testMonths") || input.containsKey("baseDate")) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		}
		Object datasetType = input.get("datasetType");
		if (!"SEED".equals(datasetType)) {
			// BUSINESS_HISTORY 도 여기로 온다 — BE-020 미구현이라 400 이다(§제외범위).
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		}
		Object evaluationBaseMonth = input.get("evaluationBaseMonth");
		if (!"2026-06".equals(evaluationBaseMonth)) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		}
		Object seedVersion = input.get("seedVersion");
		if (!(seedVersion instanceof String s) || s.isBlank()) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		}
		try {
			var dataset = BacktestSeedDataset.load(s);
			long monthsCovered = java.time.temporal.ChronoUnit.MONTHS.between(
					dataset.periodStart(), dataset.periodEnd()) + 1;
			if (monthsCovered < 12) {
				throw new BusinessException(ErrorCode.INSUFFICIENT_DATA_PERIOD,
						List.of(new ErrorResponse.FieldError("seedVersion", "months=" + monthsCovered, null)));
			}
		} catch (IllegalStateException notFound) {
			// Fixture 자체가 없거나 형식이 틀렸다 — "12개월 미만"과 같은 사유(데이터가 없다)로 옮긴다.
			// BusinessException 은 스택 트레이스를 채우지 않는다(정상 흐름) — cause 를 신지 않는다.
			log.warn("SEED Fixture 를 읽을 수 없어 접수를 거절한다 seedVersion={} message={}", s,
					notFound.getMessage());
			throw new BusinessException(ErrorCode.INSUFFICIENT_DATA_PERIOD);
		}
	}

	/**
	 * 같은 트랜잭션에서 {@code SIMULATION_JOB_REQUESTED} 를 적재한다 (NFR-020).
	 * payload 는 실행에 필요한 참조만 싣는다 — 실행 입력은 Consumer 가 영속 Job 에서 읽는다.
	 * 사용자 재시도 Job 도 같은 경로다 (계약 §JOB-03: "재시도 Job 과 Outbox 도 같은 트랜잭션").
	 */
	void appendJobRequestedEvent(SimulationJob job, String requestId) {
		outbox.append(
				"SIMULATION_JOB",
				job.getPublicId(),
				Topics.SIMULATION_JOB_REQUESTED,
				job.getBusinessId(),
				Map.of(
						"jobId", job.getPublicId(),
						"jobType", job.getJobType(),
						"storeId", job.getStoreId(),
						"requestId", requestId),
				clock.instant());
	}

	/**
	 * 경합에서 진 쪽의 재해석. 세 UNIQUE 중 무엇에 걸렸는지 모르므로 전부 본다 —
	 * 키 → requestHash(QUEUED/RUNNING) → REEVALUATION basis 순서로, {@link #tryAccept}와 대칭이다.
	 *
	 * <p><b>리뷰 H-1.</b> basis 조회가 없으면 같은 REEVALUATION basis가 동시에 접수될 때
	 * {@code simulation_job_reevaluation_basis_uq} 위반으로 진 쪽이 여기 왔을 때
	 * {@code findActiveByRequestHash}(QUEUED·RUNNING 만 봄)가 이미 완료된 이긴 쪽을 놓쳐
	 * {@link IllegalStateException}으로 떨어진다(Spec 2026-09-14-be039-saved-reevaluation
	 * §핵심설계 6, 테스트 기준 15).
	 */
	IntakeResult resolveExisting(IntakeCommand command, JobType jobType, String requestHash) {
		long businessId = command.businessId();
		String operationScope = jobType.operationScope();
		String idempotencyKey = command.idempotencyKey();

		Optional<SimulationJob> byKey = findByKey(businessId, operationScope, idempotencyKey);
		if (byKey.isPresent()) {
			return asExisting(byKey.get(), requestHash);
		}

		Optional<SimulationJob> active = repository.findActiveByRequestHash(businessId, operationScope, requestHash);
		if (active.isPresent()) {
			SimulationJob winner = active.get();
			keys.save(JobIdempotencyKey.of(businessId, operationScope, idempotencyKey,
					requestHash, winner.getSimulationJobId(), clock.instant()));
			return asExisting(winner, requestHash);
		}

		if (jobType == JobType.REEVALUATION) {
			long scenarioVersionId = scenarioVersions.historical(
					businessId, command.storeId(), command.scenarioId(), command.scenarioVersion())
					.versionId();
			Optional<SimulationJob> basis = repository.findReevaluationBasis(
					businessId, scenarioVersionId, command.twinVersion(), SimulationEngine.ENGINE_VERSION);
			if (basis.isPresent()) {
				SimulationJob winner = basis.get();
				keys.save(JobIdempotencyKey.of(businessId, operationScope, idempotencyKey,
						requestHash, winner.getSimulationJobId(), clock.instant()));
				return toReusedResult(winner);
			}
		}

		throw new IllegalStateException("UNIQUE 충돌이 났는데 기존 Job 이 없다 — 제약과 조회 범위가 어긋났다");
	}

	/**
	 * 재시도(JOB-03) 경합 복구 전용. {@code SimulationJobRetry} 에는 {@link IntakeCommand} 가 없다 —
	 * 원본 Job 에서 {@code businessId}·{@code operationScope}·{@code retryHash} 만 들고 온다.
	 *
	 * <p>여기서는 <b>REEVALUATION basis 조회를 하지 않는다.</b> 재시도의 {@code requestHash} 는
	 * 원본 jobId 를 포함하고 V28의 basis UNIQUE는 원본만 대상으로 하므로 {@code simulation_job_reevaluation_basis_uq} 위반으로
	 * 이 경로에 올 수 없고, basis 로 찾으면 재시도 Job 이 아니라 <b>원본 Job</b> 이 돌아온다.
	 */
	IntakeResult resolveExisting(long businessId, String operationScope,
			String idempotencyKey, String requestHash) {
		Optional<IntakeResult> byKey = findExistingRetry(businessId, operationScope, idempotencyKey, requestHash);
		if (byKey.isPresent()) {
			return byKey.get();
		}

		SimulationJob winner = repository
				.findActiveByRequestHash(businessId, operationScope, requestHash)
				.orElseThrow(() -> new IllegalStateException(
						"UNIQUE 충돌이 났는데 기존 Job 이 없다 — 제약과 조회 범위가 어긋났다"));
		keys.save(JobIdempotencyKey.of(businessId, operationScope, idempotencyKey,
				requestHash, winner.getSimulationJobId(), clock.instant()));
		return asExisting(winner, requestHash);
	}

	private IntakeResult asExisting(SimulationJob existing, String requestHash) {
		// 과거 행(request_hash NULL)은 본문 대조가 불가능하므로 canonical Job 으로 취급한다.
		if (existing.getRequestHash() != null && !existing.getRequestHash().equals(requestHash)) {
			throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
		}
		return toReusedResult(existing);
	}

	/**
	 * 재사용 결과 공통 조립. BE-039 §구현범위 7 — {@code REEVALUATION} 이고 {@code SUCCEEDED}
	 * 면 {@code resultRef} 를 채운다. {@code SimulationJobQuery.toDetailWithResult} 가 이미 쓰는
	 * {@code SimulationResultRepository.findByJobId} 조회를 그대로 재사용한다.
	 *
	 * <p>SIMULATION·OPTIMIZATION 의 재사용 응답은 이 필드가 없어도 지금까지 동작해 왔다 —
	 * OPTIMIZATION 은 결과 위치가 다르다({@code OPTIMIZATION_RUN})는 이유로 범위를 넓히지 않는다.
	 */
	private IntakeResult toReusedResult(SimulationJob existing) {
		ResultRef resultRef = "REEVALUATION".equals(existing.getJobType())
				&& existing.getStatus() == JobStatus.SUCCEEDED
				? results.findByJobId(existing.getSimulationJobId())
						.map(r -> new ResultRef("SIMULATION_RESULT", r.getPublicId()))
						.orElse(null)
				: null;
		return new IntakeResult(existing.getPublicId(), existing.getJobType(),
				existing.getStatus(), existing.getScenarioVersionNo(),
				existing.getTwinVersionNo(), existing.getRequestedAt(), true, resultRef);
	}

	/**
	 * 재평가 {@code trigger} 허용값 (계약 §INF-004 "REEVALUATION triggerType 은 TWIN_UPDATED,
	 * USER_OPENED, USER_REQUESTED 다").
	 *
	 * <ul>
	 *   <li>{@code USER_OPENED}·{@code USER_REQUESTED} — RES-04 HTTP 경로 (BE-039 §구현범위 8)
	 *   <li>{@code TWIN_UPDATED} — {@code FINANCIAL_TWIN_UPDATED} Consumer 경로
	 *       (BE-041 §구현범위 3, FR-RES-021 · BR-048)
	 * </ul>
	 *
	 * <p><b>{@code TWIN_UPDATED} 는 내부 Consumer 전용이다.</b> 여기(내부 접수 계층)는 두 호출자를
	 * 모두 받으므로 셋 다 허용하고, <b>HTTP 표면에서 거부</b>한다 —
	 * {@code InternalSimulationJobController} 가 막는다. 사용자가 보낸 요청이 자동 재평가로
	 * 위장하면 워커 우선순위(최하)와 취소 규칙이 어긋나고, 무엇이 자동이고 무엇이 사용자 행동인지
	 * 구분할 수 없게 된다.
	 */
	private static String requireReevaluationTrigger(String trigger) {
		if (!"USER_OPENED".equals(trigger) && !"USER_REQUESTED".equals(trigger)
				&& !TWIN_UPDATED_TRIGGER.equals(trigger)) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		}
		return trigger;
	}

	/**
	 * 계산 입력의 canonical JSON — <b>모든 깊이에서 키를 정렬</b>해 직렬화한다.
	 * 필드 순서 같은 의미 없는 차이가 "다른 요청" 으로 판정되면 안 된다 (FR-JOB-006).
	 */
	String canonicalJson(Map<String, Object> input) {
		return objectMapper.writeValueAsString(sortDeep(input == null ? Map.of() : input));
	}

	private static Object sortDeep(Object value) {
		if (value instanceof Map<?, ?> map) {
			SortedMap<String, Object> sorted = new TreeMap<>();
			map.forEach((k, v) -> sorted.put(String.valueOf(k), sortDeep(v)));
			return sorted;
		}
		if (value instanceof Iterable<?> list) {
			java.util.List<Object> out = new java.util.ArrayList<>();
			list.forEach(v -> out.add(sortDeep(v)));
			return out;
		}
		return value;
	}

	static String sha256(String canonical) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
					.digest(canonical.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 은 모든 JVM 에 있다", e);
		}
	}

	/**
	 * 접수 대상 작업 종류. scope 는 서버가 여기서 파생한다 (계약 §내부 접수).
	 *
	 * <p>{@code BACKTEST} — QA-009. 시나리오·Twin 없이 SEED 12개월 Fixture 로 9→3 Holdout
	 * 백테스트를 실행한다. {@link #tryAccept}가 시나리오 해석·카드 검증을 건너뛴다.
	 */
	public enum JobType {
		SIMULATION, OPTIMIZATION, REEVALUATION, BACKTEST;

		public String operationScope() {
			return name();
		}
	}

	/**
	 * 접수 요청 (계약 §내부 접수 Body). {@code requestId} 는 Gateway 가 넘긴 추적 ID 다 (NFR-024).
	 *
	 * <p>{@code trigger} 는 BE-039 §구현범위 8 — RES-04 의 {@code USER_OPENED}/{@code USER_REQUESTED}.
	 * {@code jobType=REEVALUATION} 일 때만 요구하며, 그 외 jobType 은 무시한다(항상 {@code USER_REQUESTED}).
	 *
	 * <p>{@code scenarioId}·{@code scenarioVersion} 은 {@code jobType=BACKTEST} 면 {@code null} 이다
	 * (QA-009 Spec §구현범위 1-3) — 백테스트에는 시나리오가 없다. {@code twinVersion} 은 BACKTEST 도
	 * 여전히 필수다({@code simulation_job.twin_version_no} 는 NOT NULL 로 남는다) — SEED 실행
	 * 자체는 이 값을 쓰지 않지만, 접수 계약을 jobType 마다 다른 필수 필드 집합으로 쪼개지 않는다.
	 */
	public record IntakeCommand(long businessId, long storeId, String scenarioId,
			JobType jobType, Long scenarioVersion, long twinVersion, Map<String, Object> input,
			String idempotencyKey, String requestId, String trigger, Long requestedByUserId) {
		/** System events and legacy internal callers have no authenticated actor. */
		public IntakeCommand(long businessId, long storeId, String scenarioId,
				JobType jobType, Long scenarioVersion, long twinVersion, Map<String, Object> input,
				String idempotencyKey, String requestId, String trigger) {
			this(businessId, storeId, scenarioId, jobType, scenarioVersion, twinVersion, input,
					idempotencyKey, requestId, trigger, null);
		}
	}

	/**
	 * 접수 결과 (계약 §내부 접수 Response).
	 *
	 * <p>Gateway 가 이 값으로 SIM-01 응답 Body 를 구성한다 — 그래서 {@code jobId}·{@code status}
	 * 만으로는 부족하다. {@code reused=true} 면 같은 키의 기존 canonical Job 이다 (재사용 200).
	 * {@code resultRef} 는 BE-039 §구현범위 7 — 재사용된 {@code REEVALUATION} Job 이
	 * {@code SUCCEEDED} 일 때만 채워진다. 그 외에는 {@code null} 이다.
	 *
	 * <p>{@code scenarioVersion} 은 {@code type=BACKTEST} 면 {@code null} 이다.
	 */
	public record IntakeResult(String jobId, String type, JobStatus status,
			Long scenarioVersion, long twinVersion, Instant acceptedAt, boolean reused, ResultRef resultRef) {
	}

	/** 성공 결과의 위치. {@code SimulationJobQuery.ResultRef} 와 같은 모양이다. */
	public record ResultRef(String type, String id) {
	}
}
