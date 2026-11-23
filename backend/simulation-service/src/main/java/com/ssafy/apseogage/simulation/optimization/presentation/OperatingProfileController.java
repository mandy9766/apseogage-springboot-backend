package com.ssafy.apseogage.simulation.optimization.presentation;

import com.ssafy.apseogage.simulation.engine.domain.GoalEvaluation;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.web.InternalContext;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import com.ssafy.apseogage.simulation.optimization.application.OperatingProfileService;
import com.ssafy.apseogage.simulation.optimization.application.OperatingProfileService.AcceptedJob;
import com.ssafy.apseogage.simulation.optimization.application.OperatingProfileService.Command;
import com.ssafy.apseogage.simulation.optimization.application.OperatingProfileService.Outcome;
import com.ssafy.apseogage.simulation.optimization.application.OperatingProfileService.Placement;
import com.ssafy.apseogage.simulation.optimization.application.OperatingProfileService.SearchEvidence;
import com.ssafy.apseogage.simulation.optimization.application.OperatingProfileService.Source;
import com.ssafy.apseogage.simulation.optimization.application.OperatingProfileService.SyncBody;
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
import java.net.URI;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * CARD-06 내부 API (docs/api-spec/endpoints/card.md [CARD-06], BE-033 Spec
 * 2026-09-14-be033-auto-placement-candidate-search).
 *
 * <p>호출자는 Gateway 뿐이다. Gateway 의 공개 프록시 Controller
 * ({@code /api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/operating-profile})
 * 신설은 이번 범위가 아니다({@code InternalSimulationResultController}·{@code InternalSimulationJobController}
 * 와 같은 기존 관례) — Spec §제외범위 "Gateway 공개 라우팅 신설".
 *
 * <p><b>{@code @Profile("api")}</b> — worker 전용 프로세스가 두 번째 진입점이 되지 않게 한다.
 */
@RestController
@Profile("api")
@RequestMapping("/internal/operating-profiles")
@Tag(name = "Operating Profile (내부)", description = """
		운영 유형 적용·자동 배치 내부 API. 탐색공간 N 이 작으면 동기 200, 크면 202 로 접수한다.
		호출자는 Gateway 뿐이며 사용자 인증·Ownership 은 Gateway 가 이미 검증했다.
		계약 정본: docs/api-spec/endpoints/card.md [CARD-06]""")
public class OperatingProfileController {

	private final OperatingProfileService service;

	public OperatingProfileController(OperatingProfileService service) {
		this.service = service;
	}

	@Operation(summary = "CARD-06 — 운영 유형 적용·자동 배치", description = """
			autoPlace=true 는 탐색공간 크기와 무관하게 OPTIMIZATION Job 으로 접수해 202+jobId 를 반환한다
			— jobId 가 있어야 취소(JOB-04)가 가능하기 때문이다. autoPlace=false 는 탐색 없이 현재 배치만
			평가하므로 200 이다. 숫자 판정은 항상 Backend 가 결정론적으로 한다.""")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "autoPlace=false — 탐색 없이 현재 배치 평가 결과"),
			@ApiResponse(responseCode = "202", description = "autoPlace=true — Job 접수, Location 헤더로 JOB-01 상태 조회"),
			@ApiResponse(responseCode = "422", description = "NO_SEARCHABLE_VARIABLE")
	})
	@PostMapping
	public ResponseEntity<Object> evaluate(
			InternalContext context,
			@Parameter(description = "중복 접수 방지 키. 202(autoPlace=true) 접수에만 쓰인다. 없으면 서버가 만든다", example = "key-001")
			@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
			@Parameter(description = "요청 추적 ID. 없으면 서버가 만든다 (NFR-024)")
			@RequestHeader(value = "X-Request-Id", required = false) String requestId,
			@Valid @RequestBody Request request) {
		if (context.businessId() != request.businessId() || !context.matchesStore(request.storeId())) {
			throw BusinessException.notFound();
		}

		Outcome outcome = service.evaluate(new Command(
				request.businessId(), request.storeId(), request.scenarioId(), request.operatingPolicy(),
				request.autoPlace(), request.expectedScenarioVersion(), request.expectedTwinVersion(),
				traceId(idempotencyKey), traceId(requestId), context.userId()));

		if (outcome.isAsync()) {
			AcceptedJob accepted = outcome.accepted();
			ResponseEntity.BodyBuilder builder = ResponseEntity
					.status(accepted.reused() ? HttpStatus.OK : HttpStatus.ACCEPTED);
			if (!accepted.reused()) {
				builder.location(URI.create("/internal/simulation-jobs/" + accepted.jobId()));
			}
			return builder.body(new AcceptedResponse(accepted.jobId(), accepted.type(), accepted.status()));
		}
		return ResponseEntity.ok(SyncResponse.of(outcome.body()));
	}

	/** {@code Idempotency-Key} 는 Track B(202) 접수에만 쓰인다. 없으면 서버가 만든다(계약 §내부 접수와 동형). */
	private static String traceId(String value) {
		return (value == null || value.isBlank()) ? UUID.randomUUID().toString() : value;
	}

	public record Request(
			@Schema(description = "권한 경계", example = "77") @NotNull Long businessId,
			@Schema(description = "분석 단위", example = "42") @NotNull Long storeId,
			@Schema(description = "대상 시나리오 공개 식별자", example = "scn_01JG2M7XKPZ9WY2RTBCDEF") @NotBlank String scenarioId,
			@Schema(description = "운영 유형 정책(KEEP_RESERVE/MAX_REVENUE)") @NotNull OperatingPolicy operatingPolicy,
			@Schema(description = "true 면 위임 카드의 허용 시작 월 안에서 후보 탐색. false 면 현재 배치의 목표만 평가")
					boolean autoPlace,
			@Schema(description = "현재 초안 버전", example = "3") @NotNull @Positive Long expectedScenarioVersion,
			@Schema(description = "비교할 기준 Twin 버전", example = "14") @NotNull @Positive Long expectedTwinVersion) {
	}

	/** 202/200(reused) — Track B 접수 응답 (card.md CARD-06 §2). */
	public record AcceptedResponse(
			@Schema(description = "접수된 Job 의 공개 식별자. 이 값으로 JOB-01 을 폴링해 진행을 보고, SUCCEEDED 뒤 OPT-02 로 결과를 읽는다",
					example = "job_01JM1ZQ3M7XKPZ9WY2RTBCDEF")
			String jobId,

			@Schema(description = "작업 유형. 이 경로는 항상 OPTIMIZATION 이다", example = "OPTIMIZATION")
			String type,

			@Schema(description = "접수 직후는 QUEUED. 같은 키로 다시 부른 재사용 응답이면 조회 시점의 실제 상태다",
					example = "QUEUED")
			String status) {
	}

	/** 200 — Track A 동기 응답 (card.md CARD-06 §2-1). */
	public record SyncResponse(
			@Schema(description = "결과 종류", example = "PREVIEW")
			String resultKind,

			@Schema(description = "이 탐색에 적용된 운영 유형")
			OperatingPolicy operatingPolicy,

			@Schema(description = "이 결과가 딛고 선 버전들 (시나리오 · Twin · Engine · 정책)")
			Source source,

			@Schema(description = "탐색이 정한 카드별 배치. 어떤 카드를 몇 월에 두었고 왜 그랬는지")
			List<PlacementDto> placements,

			@Schema(description = "그 배치로 월별 목표를 얼마나 달성하는지. 모든 금액은 원 단위 정수다")
			GoalEvaluationDto goalEvaluation,

			@Schema(description = "몇 개를 만들어 몇 개를 평가하고 몇 개가 제약에 걸렸는지. OPT-02 와 같은 이름의 필드다")
			SearchEvidence searchEvidence,

			@Schema(description = "계산에 쓰인 시나리오 버전", example = "7")
			long scenarioVersion,

			@Schema(description = "이 동기 탐색의 기록 식별자", example = "opt_01JM1ZQ3M7XKPZ9WY2RTBCDEF")
			String optimizationId) {

		static SyncResponse of(SyncBody body) {
			return new SyncResponse(body.resultKind(), body.operatingPolicy(), body.source(),
					body.placements().stream().map(PlacementDto::of).toList(),
					GoalEvaluationDto.of(body.goalEvaluation()), body.searchEvidence(), body.scenarioVersion(),
					body.optimizationId());
		}
	}

	public record PlacementDto(
			@Schema(description = "배치된 카드", example = "card_01JG2M7XKPZ9WY2RTBCDEF")
			String cardId,

			@Schema(description = "탐색이 정한 실행 월 (YYYY-MM)", example = "[\"2026-11\"]")
			List<String> executionMonths,

			@Schema(description = "한 번 실행하면 이어지는 개월 수", example = "1")
			int runDurationMonths,

			@Schema(description = "왜 이 월에 두었는지", example = "여유 자금이 가장 두터운 달")
			String reason) {
		static PlacementDto of(Placement p) {
			return new PlacementDto(p.cardId(), p.executionMonths().stream().map(YearMonth::toString).toList(),
					p.runDurationMonths(), p.reason());
		}
	}

	/** {@link GoalEvaluation}을 원 단위 정수로 평탄화한다 — {@link Money}를 그대로 JSON 으로 내리지 않는다. */
	public record GoalEvaluationDto(
			@Schema(description = "월별 목표 달성 내역")
			List<MonthlyGoalDto> monthly,

			@Schema(description = "목표에 못 미친 달의 수", example = "2")
			int shortfallMonthCount,

			@Schema(description = "모자란 금액의 합계 (원)", example = "4200000")
			long totalShortfall,

			@Schema(description = "가장 빠듯했던 달의 여유분 (원). 이 값이 안전마진이다", example = "310000")
			Long minimumGoalMargin,

			@Schema(description = "기간 전체 매출 합계 (원)", example = "384000000")
			Long totalRevenue,

			@Schema(description = "기간 전체 영업 결과 합계 (원)", example = "42000000")
			Long totalOperatingResult,

			@Schema(description = "반드시 지켜야 하는 제약을 전부 만족했는지", example = "true")
			Boolean hardConstraintsSatisfied,

			@Schema(description = "목표 달성 상태", example = "MET")
			String status,

			@Schema(description = "위험이 어떻게 해소되는지에 대한 설명. 없으면 null")
			String riskResolution,

			@Schema(description = "이 평가를 읽을 때의 한계. 없으면 빈 배열")
			List<String> limitations) {

		static GoalEvaluationDto of(GoalEvaluation ge) {
			return new GoalEvaluationDto(
					ge.monthly().stream().map(MonthlyGoalDto::of).toList(),
					ge.shortfallMonthCount(), ge.totalShortfall().won(),
					ge.minimumGoalMargin() == null ? null : ge.minimumGoalMargin().won(),
					ge.totalRevenue(), ge.totalOperatingResult(), ge.hardConstraintsSatisfied(),
					ge.status().name(), ge.riskResolution(), ge.limitations());
		}
	}

	public record MonthlyGoalDto(
			@Schema(description = "대상 월 (YYYY-MM)", example = "2026-11")
			String month,

			@Schema(description = "V6 목표선 분모 — 카드 효과를 빼고 본 기본 예상 매출 (원). "
					+ "V7 정책이거나 없으면 null", example = "32000000")
			Long baselineRevenue,

			@Schema(description = "V7 목표선 분모 — 자동 배치 카드를 뺀 그 달 기준 순현금흐름 (원, 음수 가능). "
					+ "V6 정책이거나 없으면 null", example = "6000000")
			Long baselineNetCashflow,

			@Schema(description = "사장님이 남겨두고 싶어 한 여유 자금 (원). V7 유보 목표에는 섞이지 않는다", example = "5000000")
			long storeReserveWish,

			@Schema(description = "그 달에 도달해야 하는 유보 목표 (원). V6: 잔액 기준. V7: 순현금흐름 기준(음수 가능)",
					example = "8000000")
			long targetBalance,

			@Schema(description = "실제로 계산된 월말 잔액 (원)", example = "6800000")
			long endingBalance,

			@Schema(description = "계획 반영 후 그 달 순현금흐름 (원, 음수 가능). V7 의 미달 판정 대상", example = "1800000")
			long netCashflow,

			@Schema(description = "목표에 못 미친 금액 (원). 달성했으면 0", example = "1200000")
			long shortfall) {

		static MonthlyGoalDto of(GoalEvaluation.MonthlyGoal g) {
			return new MonthlyGoalDto(g.month().toString(),
					g.baselineRevenue() == null ? null : g.baselineRevenue().won(),
					g.baselineNetCashflow() == null ? null : g.baselineNetCashflow().won(),
					g.storeReserveWish().won(), g.targetBalance().won(), g.endingBalance().won(),
					g.netCashflow().won(), g.shortfall().won());
		}
	}
}
