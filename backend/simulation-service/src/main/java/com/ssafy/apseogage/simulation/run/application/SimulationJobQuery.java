package com.ssafy.apseogage.simulation.run.application;

import com.ssafy.apseogage.simulation.backtest.infrastructure.JdbcBacktestRunRepository;
import com.ssafy.apseogage.simulation.optimization.infrastructure.JdbcOptimizationRunRepository;
import com.ssafy.apseogage.simulation.run.domain.JobStatus;
import com.ssafy.apseogage.simulation.run.domain.SimulationJob;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationJobRepository;
import com.ssafy.apseogage.simulation.run.infrastructure.SimulationResultRepository;
import javax.sql.DataSource;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Job 조회 (FR-JOB-004, 계약 §JOB-01·JOB-02).
 *
 * <p><b>모르는 jobId 를 {@code QUEUED} 로 추정하지 않는다.</b> 영속 접수(OQ-012) 뒤에는
 * {@code jobId} 가 Job commit 뒤에만 밖으로 나가므로, 레코드 없는 ID 는 접수된 적 없는 ID 다.
 * 타 사업장 Job 도 empty — 존재 여부를 숨기고 호출자가 {@code 404 JOB_NOT_FOUND} 로 처리한다 (NFR-007).
 *
 * <p>진행 정보 규칙 (FR-JOB-004):
 * stage 는 {@code PREPARING → CALCULATING → SAVING}, QUEUED 에서는 null.
 * {@code OPTIMIZATION}이 Track B(AI 축소)를 타면 {@code CALCULATING} 앞에 {@code REDUCING}이 끼어든다 (AI-012).
 * {@code processedCount} 는 현재 단계의 실제 처리 건수, {@code totalCount} 는 모르면 null.
 * <b>추정 백분율을 만들지 않는다</b> — JOB-02 목록도 마찬가지다 (OQ-013 결정 전 방침).
 * 실패는 {@code error.code / message / retryable} 로 표현하고 내부 예외·개인정보를 노출하지 않는다.
 */
@Service
public class SimulationJobQuery {

	/**
	 * 목록 상한. 한 사업장이 동시에 굴리는 장기 Job 은 원래 소수다.
	 * 상한을 두지 않으면 비정상 상황에서 응답이 무한정 커진다.
	 */
	static final int ACTIVE_LIMIT = 50;

	private final com.ssafy.apseogage.simulation.run.infrastructure.SavedScenarioJobScopeReader scopeReader;
	private final SimulationJobRepository repository;
	private final SimulationResultRepository results;
	private final JdbcOptimizationRunRepository optimizationRuns;
	private final JdbcBacktestRunRepository backtestRuns;

	public SimulationJobQuery(SimulationJobRepository repository, SimulationResultRepository results,
			DataSource dataSource) {
		this.scopeReader=new com.ssafy.apseogage.simulation.run.infrastructure.SavedScenarioJobScopeReader(dataSource);
		this.repository = repository;
		this.results = results;
		this.optimizationRuns = new JdbcOptimizationRunRepository(dataSource);
		this.backtestRuns = new JdbcBacktestRunRepository(dataSource);
	}

    public record ScopedJob(long storeId,String scenarioId,JobDetail job) {}
    @Transactional(readOnly=true)
    public Optional<ScopedJob> findOwned(long user,long business,String publicId){
        return repository.findByPublicIdAndBusinessId(publicId,business)
            .filter(job -> ("SIMULATION".equals(job.getJobType()) || "OPTIMIZATION".equals(job.getJobType()))
                ? Long.valueOf(user).equals(job.getRequestedByUserId())
                : "REEVALUATION".equals(job.getJobType()) && scopeReader.contains(job.getScenarioPublicId(),job.getBusinessId(),job.getStoreId()))
            .map(job -> new ScopedJob(job.getStoreId(),job.getScenarioPublicId(),toDetailWithResult(job)));
    }
	/** JOB-01. empty 는 미등록이거나 타 사업장이며 호출자가 404 로 바꾼다. */
	@Transactional(readOnly = true)
	public Optional<JobDetail> findFor(long businessId, String publicId) {
		return repository.findByPublicIdAndBusinessId(publicId, businessId)
				.map(this::toDetailWithResult);
	}

	/**
	 * SUCCEEDED 면 결과 위치를 붙인다. 성공이 아닌데 결과가 있을 수는 없다 — 같은 트랜잭션으로 확정된다.
	 *
	 * <p>{@code jobType=OPTIMIZATION}은 {@code SIMULATION_RESULT}가 아니라 {@code optimization_run}을
	 * 가리킨다 — CARD-06의 202 경로가 완료되면 클라이언트가 여기서 {@code optimizationId}를 얻어
	 * OPT-02를 부른다(BE-033, card.md CARD-06 §2).
	 */
	private JobDetail toDetailWithResult(SimulationJob job) {
		JobDetail detail = toDetail(job);
		if (job.getStatus() != JobStatus.SUCCEEDED) {
			return detail;
		}
		if ("OPTIMIZATION".equals(job.getJobType())) {
			return optimizationRuns.findPublicIdBySimulationJobId(job.getSimulationJobId())
					.map(id -> detail.withResultRef(new ResultRef("OPTIMIZATION_RUN", id)))
					.orElse(detail);
		}
		// QA-009 — BACKTEST 결과 위치는 simulation_result 가 아니라 backtest_run 이다 (BT-02).
		if ("BACKTEST".equals(job.getJobType())) {
			return backtestRuns.findPublicIdBySimulationJobId(job.getSimulationJobId())
					.map(id -> detail.withResultRef(new ResultRef("BACKTEST", id)))
					.orElse(detail);
		}
		return results.findByJobId(job.getSimulationJobId())
				.map(r -> detail.withResultRef(new ResultRef("SIMULATION_RESULT", r.getPublicId())))
				.orElse(detail);
	}

	/**
	 * JOB-02 — 진행 중({@code QUEUED}·{@code RUNNING}) Job 목록.
	 *
	 * <p>새로고침으로 jobId 를 잃은 화면이 진행 중 작업을 복원하는 유일한 경로다.
	 */
	@Transactional(readOnly = true)
	public List<JobDetail> findActive(long businessId) {
		return repository.findActiveByBusinessId(businessId, Limit.of(ACTIVE_LIMIT)).stream()
				.map(SimulationJobQuery::toDetail)
				.toList();
	}

	private static JobDetail toDetail(SimulationJob job) {
		JobError error = job.getStatus() == JobStatus.FAILED
				? new JobError(job.getErrorCode(), job.getErrorMessage(), job.isRetryable())
				: null;
		JobProgress progress = job.getStatus() == JobStatus.QUEUED
				? null
				: new JobProgress(job.getCurrentStage(), job.getUnit(), job.getProcessedCount(),
						job.getTotalCount(), job.getUpdatedAt());
		return new JobDetail(
				job.getPublicId(),
				job.getJobType(),
				job.getStatus(),
				job.getScenarioVersionNo(),
				job.getTwinVersionNo(),
				progress,
				error,
				null,
				job.getRetryOfJobId(),
				job.getCancelRequestedAt(),
				job.getCancelledAt(),
				job.getRequestedAt(),
				job.getStartedAt(),
				job.getCompletedAt());
	}

	@Schema(description = "Job 하나의 상태·진행 정보 (JOB-01). 프론트의 진행 화면이 이 값으로 그려진다")
	public record JobDetail(
			@Schema(description = "공개 Job 식별자", example = "job_01JM1ZQ3M7XKPZ9WY2RTBCDEF")
			String jobId,

			@Schema(description = "SIMULATION / OPTIMIZATION / REEVALUATION", example = "SIMULATION")
			String type,

			@Schema(description = "QUEUED(대기) · RUNNING(실행) · SUCCEEDED · FAILED · CANCELLED")
			JobStatus status,

			@Schema(description = "접수 시 고정한 시나리오 버전. type=BACKTEST 면 null", example = "7")
			Long scenarioVersion,

			@Schema(description = "접수 시 고정한 Twin 버전. 실행 중 Twin 이 갱신돼도 이 버전으로 완료한다", example = "18")
			long twinVersion,

			@Schema(description = "진행 정보. QUEUED 에서는 null 이다 — 아직 단계가 없다")
			JobProgress progress,

			@Schema(description = "실패 원인. FAILED 가 아니면 null")
			JobError error,

			@Schema(description = "성공 결과의 위치. SUCCEEDED 가 아니면 null")
			ResultRef resultRef,

			@Schema(description = "사용자 재시도(JOB-03)로 만들어진 Job 이면 원본 jobId. "
					+ "시스템 복구는 같은 Job 을 유지하므로 여기 남지 않는다")
			String retryOfJobId,

			@Schema(description = "취소 요청을 접수한 시각. 값이 있는데 cancelledAt 이 없으면 중단 대기 중이다")
			Instant cancelRequestedAt,

			@Schema(description = "실제 중단이 확정된 시각")
			Instant cancelledAt,

			@Schema(description = "접수 시각")
			Instant requestedAt,

			@Schema(description = "워커가 실행 자격을 얻은 시각. lease 복구로 다시 시작하면 갱신된다")
			Instant startedAt,

			@Schema(description = "성공·실패로 확정된 시각")
			Instant completedAt) {

		JobDetail withResultRef(ResultRef ref) {
			return new JobDetail(jobId, type, status, scenarioVersion, twinVersion, progress, error,
					ref, retryOfJobId, cancelRequestedAt, cancelledAt, requestedAt, startedAt, completedAt);
		}
	}

	/**
	 * {@code totalCount} 는 모르면 null — 추정 백분율을 만들지 않는다 (OQ-018).
	 * {@code unit} 은 건수의 뜻(PERIOD / CANDIDATE / RESULT / ROUND)이다.
	 */
	@Schema(description = "진행 정보. **추정 백분율을 만들지 않는다** — 같은 단위의 totalCount 를 알 때만 "
			+ "프론트가 백분율을 계산하고, 모르면 처리 건수를 그대로 보여준다 (OQ-018)")
	public record JobProgress(
			@Schema(description = "PREPARING(Twin·입력 준비) → REDUCING(AI 탐색공간 축소, OPTIMIZATION Track B 한정) "
					+ "→ CALCULATING(Engine 실행) → SAVING(결과 저장)",
					example = "CALCULATING")
			String stage,

			@Schema(description = "처리 건수의 단위. PERIOD(계산 기간 구간) / CANDIDATE(탐색 후보) / RESULT(저장 0→1) / "
					+ "ROUND(AI 축소 라운드). 건수 개념이 없는 단계는 null — 이 값이 없으면 processedCount 를 해석하지 않는다",
					example = "PERIOD")
			String unit,

			@Schema(description = "현재 단계의 실제 처리 건수. 단계가 바뀌면 기준도 바뀐다", example = "18")
			int processedCount,

			@Schema(description = "현재 단계의 전체 건수. **모르면 null** — 지어내지 않는다", example = "42")
			Integer totalCount,

			@Schema(description = "진행 정보가 마지막으로 갱신된 시각. 이 값이 멈춰 있으면 실행이 막힌 것이다")
			Instant updatedAt) {
	}

	@Schema(description = "실패 원인. 내부 예외·스택·개인정보를 담지 않는다")
	public record JobError(
			@Schema(description = "안정적인 오류 코드. 클라이언트는 message 가 아니라 이 값으로 분기한다",
					example = "TWIN_SERVICE_UNAVAILABLE")
			String code,

			@Schema(description = "사용자에게 그대로 보여줄 수 있는 문구")
			String message,

			@Schema(description = "true 면 JOB-03 재시도가 의미 있다(일시 장애). "
					+ "false 면 같은 입력으로 다시 돌려도 결과가 같으므로 재시도 버튼을 띄우지 않는다")
			boolean retryable) {
	}

	/** 성공 결과의 위치 (계약 §INF-004 결과). SIMULATION·REEVALUATION 은 SIMULATION_RESULT 다. */
	@Schema(description = "성공 결과의 위치")
	public record ResultRef(
			@Schema(description = "결과 유형. SIMULATION·REEVALUATION 은 SIMULATION_RESULT 다",
					example = "SIMULATION_RESULT")
			String type,

			@Schema(description = "결과 식별자. SIM-02 결과 조회에 쓴다", example = "res_01JP1M7XKPZ9WY2RTBCDEF")
			String id) {
	}

}
