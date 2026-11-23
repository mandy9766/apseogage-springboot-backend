package com.ssafy.apseogage.simulation.run.presentation;

import com.ssafy.apseogage.simulation.common.api.PublicId;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.run.application.SimulationJobCancel;
import com.ssafy.apseogage.simulation.run.application.SimulationJobCancel.CancelResult;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.IntakeCommand;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.IntakeResult;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake.JobType;
import com.ssafy.apseogage.simulation.run.application.SimulationJobQuery;
import com.ssafy.apseogage.simulation.run.application.SimulationJobQuery.JobDetail;
import com.ssafy.apseogage.simulation.run.application.SimulationJobRetry;
import com.ssafy.apseogage.simulation.common.web.InternalContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Simulation Job 내부 API (OQ-012, docs/api-spec/simulation-job-contract.md).
 *
 * <p>호출자는 Gateway 뿐이다. Gateway 가 JWT·Ownership·요청 형식을 이미 검증했고,
 * {@code /internal/**} 은 Nginx 가 외부에서 차단하는 compose private-network 전용 경로다.
 * {@code businessId} 는 Gateway 가 검증을 마친 권한 문맥으로 신뢰한다 —
 * 그래도 모든 조회·전이는 DB 에서 {@code businessId} 를 다시 조건에 넣는다 (NFR-007).
 *
 * <p><b>{@code @Profile("api")}</b> — Server B(worker 전용)가 Gateway 를 우회하는
 * 두 번째 진입점이 되지 않게 한다 (application-worker.yml 의 경고, NFR-009).
 *
 * <p>접수 응답이 돌아왔다는 것은 <b>Job·요청 해시·Outbox 가 같은 트랜잭션으로 commit 됐다</b>는
 * 뜻이다. Gateway 는 그때에만 사용자에게 성공을 반환한다 (FR-JOB-003).
 * 오류는 {@code GlobalExceptionHandler} 가 코드로 바꾼다 —
 * 409 IDEMPOTENCY_KEY_REUSED / JOB_NOT_RETRYABLE / JOB_ALREADY_FINISHED, 404 JOB_NOT_FOUND.
 */
@RestController
@Profile("api")
@RequestMapping("/internal/simulation-jobs")
@Tag(name = "Simulation Job (내부)", description = """
		시뮬레이션·최적화·재평가의 장기 계산 작업을 접수하고 추적하는 서비스 간 전용 API.
		호출자는 Gateway 뿐이며 Nginx 가 외부에서 차단한다 — 사용자 인증과 Ownership 은 Gateway 가 이미 검증했다.
		계약 정본: docs/api-spec/simulation-job-contract.md""")
public class InternalSimulationJobController {

	private final SimulationJobIntake intake;
	private final SimulationJobQuery query;
	private final SimulationJobRetry retry;
	private final SimulationJobCancel cancel;

	public InternalSimulationJobController(SimulationJobIntake intake, SimulationJobQuery query,
			SimulationJobRetry retry, SimulationJobCancel cancel) {
		this.intake = intake;
		this.query = query;
		this.retry = retry;
		this.cancel = cancel;
	}

	/** 접수 (계약 §내부 접수). 최초 202 / 재사용 200. */
	@Operation(summary = "계산 작업 접수 — SIM-01·OPT-01·RES-04 의 내부 경로", description = """
			시뮬레이션·최적화·재평가 요청을 Job 으로 저장하고 실행 이벤트를 예약한다.
			Job·요청 해시·Outbox 가 **같은 트랜잭션으로 commit 된 뒤에만** 응답한다 —
			이 응답이 돌아온 것이 곧 접수 성공이며, Gateway 는 그때에만 사용자에게 성공을 반환한다.

			중복 방지 (FR-JOB-006):
			· 같은 키 + 같은 본문 → 기존 Job 을 200 reused=true 로 반환
			· 같은 키 + 다른 본문 → 409 IDEMPOTENCY_KEY_REUSED
			· 다른 키 + 같은 본문인데 그 Job 이 QUEUED/RUNNING → 새 Job 없이 기존 Job 에 병합 (200)
			· 끝난 Job 과 같은 본문 + 새 키 → 정상적인 재실행이므로 새 Job

			scenarioVersion·twinVersion 은 필수다. 서버가 '최신 확정' 을 해석하지 않는다 —
			접수 경로에 Financial 조회를 넣으면 접수 가용성이 Financial 장애에 묶인다.""")
	@ApiResponses({
			@ApiResponse(responseCode = "202", description = "신규 접수 — Job 과 Outbox 가 commit 됐다"),
			@ApiResponse(responseCode = "200", description = "중복 요청 — 기존 Job 반환 (reused=true)"),
			@ApiResponse(responseCode = "409", description = "IDEMPOTENCY_KEY_REUSED — 같은 키를 다른 본문에 재사용")
	})
	@PostMapping
	public ResponseEntity<IntakeResponse> accept(
			InternalContext context,
			@Parameter(description = "중복 접수 방지 키. 같은 키 + 같은 본문이면 새 Job 을 만들지 않고 기존 Job 을 200 으로 돌려준다", example = "key-001")
			@RequestHeader("Idempotency-Key") @NotBlank String idempotencyKey,
			@Parameter(description = "요청 추적 ID. 주지 않으면 서버가 만든다. 호출 체인 전체가 같은 값을 쓴다 (NFR-024)")
			@RequestHeader(value = "X-Request-Id", required = false) String requestId,
			@Valid @RequestBody IntakeRequest request) {
		if (context.businessId() != request.businessId() || !context.matchesStore(request.storeId())) {
			throw BusinessException.notFound();
		}

		// BE-041 — TWIN_UPDATED 는 FINANCIAL_TWIN_UPDATED Consumer 전용 trigger 다.
		// 내부 접수 계층({@code SimulationJobIntake})은 Consumer 와 이 Controller 를 모두 받으므로
		// 셋 다 허용한다. HTTP 로 들어온 요청이 자동 재평가로 위장하면 워커 우선순위(최하)와
		// 이전 Twin 취소 규칙이 어긋나고, 무엇이 자동이고 무엇이 사용자 행동인지 구분할 수 없게 된다.
		if (SimulationJobIntake.TWIN_UPDATED_TRIGGER.equals(request.trigger())) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		}

		// QA-009 — scenarioId·scenarioVersion 은 BACKTEST 만 없어도 된다. Bean Validation
		// 애노테이션은 jobType 에 따라 갈라지지 않으므로(항상 적용) 여기서 조건부로 검증한다 —
		// BACKTEST 가 아닌데 없으면 지금까지와 같은 400, BACKTEST 인데 있으면 서버가 무시하지 않고
		// 거부한다(서버 고정 계약을 클라이언트가 흔들지 못하게 한다, Spec §예외상황).
		if (request.jobType() == JobType.BACKTEST) {
			if (request.scenarioId() != null || request.scenarioVersion() != null) {
				throw new BusinessException(ErrorCode.VALIDATION_ERROR);
			}
		} else if (request.scenarioId() == null || request.scenarioId().isBlank()
				|| request.scenarioVersion() == null || request.scenarioVersion() <= 0) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		}

		IntakeResult result = intake.accept(new IntakeCommand(
				request.businessId(),
				request.storeId(),
				request.scenarioId(),
				request.jobType(),
				request.scenarioVersion(),
				request.twinVersion(),
				request.input(),
				idempotencyKey,
				traceId(requestId),
				request.trigger(), context.userId()));

		return ResponseEntity
				.status(result.reused() ? HttpStatus.OK : HttpStatus.ACCEPTED)
				.body(IntakeResponse.of(result));
	}

	/** JOB-01 — 미등록·타 사업장은 404 JOB_NOT_FOUND (정보 은닉, NFR-007). */
	@Operation(summary = "JOB-01 — Job 하나의 상태·진행 정보 조회", description = """
			상태(QUEUED/RUNNING/SUCCEEDED/FAILED/CANCELLED)와 단계·처리 건수·실패 원인·결과 위치를 반환한다.
			클라이언트는 이 값으로 진행 화면을 그리고, 취소 요청 뒤 실제 취소 완료도 여기서 확인한다.

			진행률 백분율은 같은 단위의 전체 수를 알 때만 의미가 있다 — 추정값을 만들지 않는다 (OQ-018).
			미등록 jobId 와 타 사업장 Job 은 존재 여부조차 숨기고 404 다 (NFR-007).""")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "조회 성공"),
			@ApiResponse(responseCode = "404", description = "JOB_NOT_FOUND — 없거나 접근할 수 없는 Job")
	})
	@GetMapping("/{jobId}")
	public JobDetail status(
			@Parameter(description = "대상 Job 의 공개 식별자. 접수 응답이 준 값이다", example = "job_01JM1ZQ3M7XKPZ9WY2RTBCDEF")
			@PathVariable String jobId,
			@Parameter(description = "권한 경계. 저장 계층이 조건에 다시 넣는다 — 다른 사업장의 Job 은 404 다 (NFR-007)", example = "77")
			@RequestParam long businessId) {
		return query.findFor(businessId, jobId(jobId))
				.orElseThrow(BusinessException::jobNotFound);
	}

	/**
	 * JOB-02 — 진행 중 Job 목록.
	 *
	 * <p>새로고침으로 {@code jobId} 를 잃은 화면이 진행 중 작업을 복원하는 경로다 (FR-JOB-004).
	 * 백분율은 반환하지 않는다 — 같은 단위의 전체 수를 알 때만 계산한다 (OQ-018).
	 */
	@Operation(summary = "JOB-02 — 진행 중(QUEUED·RUNNING) Job 목록", description = """
			새로고침으로 jobId 를 잃은 화면이 진행 중인 작업을 복원하는 경로다 (FR-JOB-004).
			해당 사업장의 대기·실행 중 Job 만 반환하며 완료·실패·취소된 Job 은 포함하지 않는다.""")
	@GetMapping
	public ActiveJobsResponse active(
			@Parameter(description = "진행 중 Job 을 조회할 사업장", example = "77")
			@RequestParam long businessId) {
		return new ActiveJobsResponse(query.findActive(businessId));
	}

	/** JOB-03 — 사용자 재시도. 새 Job 202 / 같은 키 재요청 200. */
	@Operation(summary = "JOB-03 — 실패한 Job 재시도", description = """
			FAILED 이고 retryable=true 인 Job 만 재시도할 수 있다.
			원본을 되살리지 않고 **새 Job 을 만들어** retryOfJobId 로 연결한다 —
			원본의 실패 기록이 남아야 무엇이 왜 실패했는지 추적할 수 있다.

			원본의 실행 입력과 고정 Twin 버전을 그대로 유지한다. 최신 데이터로 다시 계산하는 것은
			재시도가 아니라 새 실행 요청이다. 재시도 요청도 멱등이라 중복 클릭은 같은 새 Job 으로 수렴한다.

			워커 사망·lease 만료로 인한 시스템 복구는 같은 jobId 를 유지하며 이 API 와 무관하다.""")
	@ApiResponses({
			@ApiResponse(responseCode = "202", description = "재시도 Job 생성"),
			@ApiResponse(responseCode = "200", description = "같은 키 재요청 — 기존 재시도 Job 반환"),
			@ApiResponse(responseCode = "409", description = "JOB_NOT_RETRYABLE — 실패하지 않았거나 재시도 불가 원인"),
			@ApiResponse(responseCode = "404", description = "JOB_NOT_FOUND")
	})
	@PostMapping("/{jobId}/retry")
	public ResponseEntity<IntakeResponse> retry(
			@Parameter(description = "재시도할 원본 Job. FAILED 이고 retryable=true 여야 한다",
					example = "job_01JM1ZQ3M7XKPZ9WY2RTBCDEF")
			@PathVariable String jobId,
			@Parameter(description = "중복 클릭 방지 키. 같은 키로 여러 번 눌러도 같은 재시도 Job 하나로 수렴한다", example = "retry-001")
			@RequestHeader("Idempotency-Key") @NotBlank String idempotencyKey,
			@Parameter(description = "요청 추적 ID. 주지 않으면 서버가 만든다. 호출 체인 전체가 같은 값을 쓴다 (NFR-024)")
			@RequestHeader(value = "X-Request-Id", required = false) String requestId,
			@Valid @RequestBody RetryRequest request) {

		IntakeResult result = retry.retry(
				request.businessId(), jobId(jobId), idempotencyKey, traceId(requestId));
		return ResponseEntity
				.status(result.reused() ? HttpStatus.OK : HttpStatus.ACCEPTED)
				.body(IntakeResponse.of(result));
	}

	/** JOB-04 — QUEUED 즉시 200, RUNNING 은 취소 접수 202. */
	@Operation(summary = "JOB-04 — 대기·실행 중인 Job 취소", description = """
			대기(QUEUED) 중이면 즉시 CANCELLED 로 바꾸고 200 을 반환한다.
			실행(RUNNING) 중이면 취소 요청만 기록하고 202 를 반환한다 — 워커를 강제 종료하지 않고
			안전한 계산 경계에서 스스로 멈춘 뒤 CANCELLED 로 확정한다.
			강제 종료는 DB 와 결과 상태를 망가뜨리기 때문이다.

			그래서 202 응답에는 cancelledAt 이 아직 없다. 실제 취소 완료는 JOB-01 로 확인한다.
			취소 요청과 결과 저장이 경합하면 DB 가 승자를 정한다 — 결과가 먼저 확정되면 409 다.
			취소된 Job 의 부분 계산 결과는 공개하지 않는다.""")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "대기 중 Job 즉시 취소 완료"),
			@ApiResponse(responseCode = "202", description = "실행 중 Job — 취소 요청 접수. JOB-01 로 확정 확인"),
			@ApiResponse(responseCode = "409", description = "JOB_ALREADY_FINISHED — 이미 성공·실패로 끝난 Job"),
			@ApiResponse(responseCode = "404", description = "JOB_NOT_FOUND")
	})
	@PostMapping("/{jobId}/cancel")
	public ResponseEntity<CancelResponse> cancel(
			@Parameter(description = "취소할 Job. QUEUED 면 즉시 200, RUNNING 이면 접수만 하고 202 다",
					example = "job_01JM1ZQ3M7XKPZ9WY2RTBCDEF")
			@PathVariable String jobId,
			@Valid @RequestBody CancelRequest request) {

		CancelResult result = cancel.cancel(request.businessId(), jobId(jobId));
		return ResponseEntity
				.status(result.pending() ? HttpStatus.ACCEPTED : HttpStatus.OK)
				.body(new CancelResponse(result.jobId(), result.status().name(),
						result.cancelRequestedAt(), result.cancelledAt()));
	}

	/**
	 * 추적 ID (NFR-024).
	 *
	 * <p>Gateway 가 {@code X-Request-Id} 를 주지 않으면 여기서 만든다 — 계약이
	 * "없으면 서버 생성" 이다. 빈 문자열을 그대로 두면 Outbox payload 와 로그의
	 * 상관 키가 비어 추적이 끊긴다.
	 */
	private static String traceId(String requestId) {
		return (requestId == null || requestId.isBlank())
				? UUID.randomUUID().toString()
				: requestId;
	}

	/**
	 * 접수 요청 (계약 §내부 접수 Body).
	 *
	 * <p>{@code scenarioVersion}·{@code twinVersion} 은 <b>필수</b>다 (2026-09-09 결정).
	 * 서버가 "최신 확정" 을 해석하지 않는다 — 접수 경로에 Financial 조회를 넣으면
	 * 접수 가용성이 Financial 장애에 묶인다.
	 */
	public record IntakeRequest(
			@Schema(description = "권한 경계. Gateway 가 Ownership 을 검증한 사업장이다", example = "77")
			@NotNull Long businessId,

			@Schema(description = "분석 단위. Financial Twin 은 매장 1:1 이다 (기획서 §77)", example = "42")
			@NotNull Long storeId,

			@Schema(description = "실행 대상 시나리오의 공개 식별자. jobType=BACKTEST 면 시나리오가 없다 — null",
					example = "scn_01JG2M7XKPZ9WY2RTBCDEF")
			String scenarioId,

			@Schema(description = "SIMULATION(최종 계산) / OPTIMIZATION(후보 탐색) / REEVALUATION(재평가) / "
					+ "BACKTEST(SEED 9→3 Holdout 백테스트, QA-009). "
					+ "서버가 이 값에서 멱등 판정 범위(operationScope)를 결정한다 — 클라이언트 지정 scope 를 신뢰하지 않는다")
			@NotNull JobType jobType,

			@Schema(description = "실행할 시나리오 버전 번호. 이 버전으로 고정해 계산한다. "
					+ "jobType=BACKTEST 면 시나리오가 없다 — null", example = "7")
			Long scenarioVersion,

			@Schema(description = "기준 Twin 버전 번호. **실행 중 Twin 이 갱신돼도 이 버전으로 완료한다** (BR-020). "
					+ "서버가 '최신 확정' 을 해석하지 않는다 — 접수 경로에 Financial 조회를 넣으면 "
					+ "접수 가용성이 Financial 장애에 묶인다", example = "18")
			@NotNull @Positive Long twinVersion,

			@Schema(description = "계산 입력. horizonMonths(1~12, 기본 12) · minimumReserve(최소 유지 잔액, 원 단위 정수) 등. "
					+ "정규화해 요청 해시에 포함되므로 같은 키로 다른 입력을 보내면 409 다",
					example = "{\"horizonMonths\": 12, \"minimumReserve\": 3000000}")
			Map<String, Object> input,

			@Schema(description = "RES-04 의 재평가 트리거. jobType=REEVALUATION 일 때만 필수다 — "
					+ "USER_OPENED(히스토리에서 열람) 또는 USER_REQUESTED(재계산 요청). 그 외 jobType 은 무시된다 (BE-039)",
					example = "USER_REQUESTED")
			String trigger) {
	}

	/** 계약 §내부 접수 Response. Gateway 가 이 값으로 SIM-01 Body 를 구성한다. */
	public record IntakeResponse(
			@Schema(description = "공개 Job 식별자 (job_ULID). Simulation 이 접수 commit 시점에 발급한다 — "
					+ "이 값이 존재한다는 것 자체가 Job·Outbox 가 저장됐다는 뜻이다", example = "job_01JM1ZQ3M7XKPZ9WY2RTBCDEF")
			String jobId,

			@Schema(description = "작업 유형", example = "SIMULATION")
			String type,

			@Schema(description = "접수 직후는 QUEUED. 재사용 응답이면 조회 시점의 실제 상태다", example = "QUEUED")
			String status,

			@Schema(description = "고정된 시나리오 버전. type=BACKTEST 면 null", example = "7")
			Long scenarioVersion,

			@Schema(description = "고정된 Twin 버전", example = "18")
			long twinVersion,

			@Schema(description = "접수(commit) 시각", example = "2026-09-09T11:50:00+09:00")
			Instant acceptedAt,

			@Schema(description = "true 면 새로 만들지 않고 기존 Job 을 돌려준 것이다 — 같은 키 재요청이거나, "
					+ "키는 다르지만 같은 계산이 이미 QUEUED·RUNNING 이어서 병합된 경우다 (FR-JOB-006)")
			boolean reused,

			@Schema(description = "성공 결과의 위치. 재사용된 REEVALUATION Job 이 SUCCEEDED 일 때만 채워진다. "
					+ "그 외에는 null — 클라이언트는 JOB-01 폴링으로 확인한다 (BE-039)")
			ResultRefView resultRef) {

		static IntakeResponse of(IntakeResult r) {
			ResultRefView ref = r.resultRef() == null
					? null
					: new ResultRefView(r.resultRef().type(), r.resultRef().id());
			return new IntakeResponse(r.jobId(), r.type(), r.status().name(),
					r.scenarioVersion(), r.twinVersion(), r.acceptedAt(), r.reused(), ref);
		}
	}

	/** 성공 결과의 위치 (계약 §내부 접수 Response). */
	public record ResultRefView(
			@Schema(description = "결과 유형", example = "SIMULATION_RESULT")
			String type,

			@Schema(description = "결과 식별자", example = "res_01JP1M7XKPZ9WY2RTBCDEF")
			String id) {
	}

	/**
	 * 경로 변수 {@code jobId} 를 검증한다.
	 *
	 * <p>접두어·길이가 틀리면 DB 까지 가기 전에 400 으로 끊는다 ({@code PublicId.parse}).
	 * 형식이 맞는데 없는 Job 은 조회 단계에서 404 다 — 두 경우를 섞지 않는다.
	 */
	private static String jobId(String raw) {
		return PublicId.parse(PublicId.Prefix.JOB, raw).value();
	}

	public record ActiveJobsResponse(
			@Schema(description = "이 사업장의 QUEUED·RUNNING Job. 완료·실패·취소는 포함하지 않는다")
			List<JobDetail> content) {
	}

	public record RetryRequest(
			@Schema(description = "권한 경계. 타 사업장 Job 은 존재 여부도 숨기고 404 다", example = "77")
			@NotNull Long businessId) {
	}

	public record CancelRequest(
			@Schema(description = "권한 경계. 타 사업장 Job 은 존재 여부도 숨기고 404 다", example = "77")
			@NotNull Long businessId) {
	}

	/** 취소 대기(202)면 {@code cancelledAt} 이 아직 없다 (계약 §JOB-04). */
	public record CancelResponse(
			@Schema(description = "취소를 요청한 Job", example = "job_01JM1ZQ3M7XKPZ9WY2RTBCDEF")
			String jobId,

			@Schema(description = "QUEUED 였으면 CANCELLED(확정), RUNNING 이었으면 아직 RUNNING(중단 대기)", example = "CANCELLED")
			String status,

			@Schema(description = "취소 요청을 기록한 시각")
			Instant cancelRequestedAt,

			@Schema(description = "**실제 중단이 확정된 시각.** 202 응답에는 아직 없다 — "
					+ "워커가 안전한 계산 경계에서 멈춘 뒤 채워진다. JOB-01 로 확인한다")
			Instant cancelledAt) {
	}
}
