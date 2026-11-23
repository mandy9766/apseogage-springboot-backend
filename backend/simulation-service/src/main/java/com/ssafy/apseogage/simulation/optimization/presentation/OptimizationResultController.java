package com.ssafy.apseogage.simulation.optimization.presentation;

import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import com.ssafy.apseogage.simulation.optimization.application.PlacementApproval;
import tools.jackson.databind.json.JsonMapper;
import com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardSnapshotRepository;
import com.ssafy.apseogage.simulation.common.api.PublicId;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.optimization.domain.PlanChangeLabels;
import com.ssafy.apseogage.simulation.optimization.infrastructure.JdbcOptimizationRunRepository;
import com.ssafy.apseogage.simulation.optimization.infrastructure.JdbcOptimizationRunRepository.PersistedCandidate;
import com.ssafy.apseogage.simulation.optimization.infrastructure.JdbcOptimizationRunRepository.PersistedRun;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * OPT-02 내부 API (docs/api-spec/endpoints/opt.md [OPT-02], BE-033 Spec
 * 2026-09-14-be033-auto-placement-candidate-search).
 *
 * <p>이 컨트롤러가 채우는 필드는 {@code searchEvidence} 계열(generatedCandidates·
 * evaluatedCandidates·rejectedByConstraint·resultState·feasible), 후보의 배정(rank·
 * modifiedConditions), {@code resultState=INFEASIBLE}일 때의 {@code conflicts}·
 * {@code minimumRelaxations}(BE-034 §구현범위 5), 그리고 <b>{@code plans[]}(BE-035, 추천안
 * 최대 2개)</b>다.
 *
 * <p>{@code plans[].tradeOff}·{@code actions}는 <b>탐색 완료 시점에 저장된 값을 그대로
 * 내린다</b>(AI-005, {@code V21}, Spec 2026-09-16-plan-tradeoff-explanation). 여기서 만들지
 * 않는 이유는 {@code goalEvaluation}과 같다 — 조회 응답을 모델에 묶지 않고, 같은 결과에
 * 같은 문장이 나오게 하고, AI 장애가 탐색 결과 조회를 막지 않게 하기 위해서다. 설명이
 * 없으면 {@code null}·빈 배열이며 그것이 정상이다.
 *
 * <p>호출자는 Gateway 뿐이다. 공개 프록시 신설은 이번 범위가 아니다(§CARD-06 컨트롤러와 같은 관례).
 */
@RestController
@Profile("api")
@RequestMapping("/internal/optimizations")
@Tag(name = "Optimization Result (내부)", description = """
		CARD-06 이 202 로 접수한 탐색의 결과 조회 내부 API. N 이 작아 CARD-06 이 200 으로 즉답한 경우는
		호출하지 않는다. 계약 정본: docs/api-spec/endpoints/opt.md [OPT-02]""")
public class OptimizationResultController {

	private final JdbcOptimizationRunRepository runs;
	private final JdbcCardSnapshotRepository cards;

	public OptimizationResultController(DataSource dataSource) {
		this.runs = new JdbcOptimizationRunRepository(dataSource);
		this.cards = new JdbcCardSnapshotRepository(dataSource);
	}

	@Operation(summary = "OPT-02 — 탐색 결과 조회", description = """
			CARD-06 이 202 로 접수한 자동 배치 탐색이 끝난 뒤, 무엇을 몇 개 만들어보고 왜 그것을
			골랐는지를 읽는다. 탐색공간 N 이 작아 CARD-06 이 그 자리에서 200 으로 답한 경우에는
			이 API 를 부르지 않는다 — 그 응답에 이미 같은 내용이 들어 있다.

			유효한 후보가 하나도 없어도 오류가 아니다. 200 에 feasible=false 로 내려간다 —
			조건이 서로 부딪혀 답이 없다는 것 자체가 사용자가 알아야 할 결과이기 때문이다.
			그때는 conflicts 가 무엇과 무엇이 부딪혔는지, minimumRelaxations 가 무엇을 얼마나
			풀면 답이 생기는지를 함께 준다 (BE-034).

			plans[] 의 설명 문장(tradeOff · actions)은 탐색이 끝난 시점에 저장된 값을 그대로 내린다.
			조회할 때마다 다시 만들지 않는다 — 같은 결과에 같은 문장이 나와야 하고, AI 장애가
			탐색 결과 조회를 막으면 안 되기 때문이다. 설명이 없으면 null 과 빈 배열이며 그것이 정상이다.""")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "조회 성공 (feasible=false 포함)"),
			@ApiResponse(responseCode = "404", description = "OPTIMIZATION_NOT_FOUND — 없거나 타 사업장")
	})
	@GetMapping("/{optimizationId}")
	public Response find(
			@Parameter(description = "조회할 탐색의 공개 식별자. CARD-06 202 응답의 jobId 로 JOB-01 을 조회하면 알려준다",
					example = "opt_01JM1ZQ3M7XKPZ9WY2RTBCDEF")
			@PathVariable String optimizationId,
			@Parameter(description = "권한 경계. 저장 계층이 조건에 다시 넣는다 (NFR-007)", example = "77")
			@RequestParam long businessId,
			@RequestParam(required = false) Long storeId) {
		String publicId = PublicId.parse(PublicId.Prefix.OPTIMIZATION_RUN, optimizationId).value();
		PersistedRun run = runs.findByPublicId(businessId, storeId, publicId)
				.orElseThrow(() -> new BusinessException(ErrorCode.OPTIMIZATION_NOT_FOUND));
		Map<String, CardSnapshot> cardsById = new LinkedHashMap<>();
		for (CardSnapshot card : cards.findAll(run.scenarioVersionId())) {
			cardsById.put(card.cardId(), card);
		}
		return Response.of(run, cardsById);
	}

	/** Compatibility for existing internal Java consumers; the public Gateway always supplies storeId. */
	public Response find(String optimizationId, long businessId) {
		return find(optimizationId, businessId, null);
	}

	/**
	 * CARD-06·OPT-02 공통 {@code searchEvidence} 필드 집합(card.md CARD-06 §2-1과 동일 이름) +
	 * BE-035 {@code plans[]}.
	 */
	public record Response(
			@Schema(description = "이 탐색의 공개 식별자", example = "opt_01JM1ZQ3M7XKPZ9WY2RTBCDEF")
			String optimizationId,

			@Schema(description = "탐색 대상 시나리오", example = "scn_01JG2M7XKPZ9WY2RTBCDEF")
			String scenarioId,

			@Schema(description = "탐색이 딛고 선 시나리오 버전. 이 버전으로 고정해 계산했다", example = "7")
			long scenarioVersion,

			@Schema(description = "기준 Twin 버전. 탐색 중 Twin 이 갱신돼도 이 버전으로 끝낸다 (BR-020)", example = "18")
			long twinVersion,

			@Schema(description = """
					탐색을 어디까지 해냈는지. CARD-06 200 응답과 같은 값이다.
					OPTIMAL — 전수 탐색으로 최적을 확정했다
					BEST_IN_REDUCED — AI 축소 뒤 남은 공간에서의 최적이다 (전체 최적은 보장하지 않는다)
					BEST_SO_FAR — 예산이 다해 그때까지 최선을 낸다
					INFEASIBLE — 제약을 모두 만족하는 배치가 없다""",
					allowableValues = {"OPTIMAL", "BEST_IN_REDUCED", "BEST_SO_FAR", "INFEASIBLE"},
					example = "OPTIMAL")
			String resultState,

			@Schema(description = "유효 후보가 하나라도 있었는지. false 여도 200 이다 — 답이 없다는 것도 결과다",
					example = "true")
			boolean feasible,

			@Schema(description = "만들어 본 후보 수. 왜 이 답이 나왔는지의 근거다", example = "240")
			int generatedCandidates,

			@Schema(description = "실제로 시뮬레이션까지 돌려 평가한 후보 수", example = "240")
			int evaluatedCandidates,

			@Schema(description = "제약에 걸려 탈락한 후보 수. generatedCandidates 와의 차이가 곧 통과 수다",
					example = "168")
			int rejectedByConstraint,

			@Schema(description = "재탐색 횟수 (BE-036)", example = "0")
			int retryCount,

			@Schema(description = "평가된 후보 목록. 순위와 어떤 카드를 몇 월로 옮겼는지만 담는다")
			List<CandidateDto> candidates,

			@Schema(description = "관점별 상위 실행안. 관점당 최대 10개(rank 1~10), KEEP_RESERVE 전체 다음 MAX_REVENUE 전체 순이다. "
					+ "각 관점의 rank=1 이 추천안이다 (FR-OPT-008)")
			List<PlanDto> plans,

			@Schema(description = "resultState=INFEASIBLE 일 때 무엇과 무엇이 부딪혔는지 (BE-034)")
			List<JdbcOptimizationRunRepository.Conflict> conflicts,

			@Schema(description = "resultState=INFEASIBLE 일 때 무엇을 얼마나 풀면 답이 생기는지. 최소 완화안이다 (BE-034)")
			List<JdbcOptimizationRunRepository.MinimumRelaxation> minimumRelaxations,

			@Schema(description = "1등 후보의 월별 목표 달성 평가. 탐색 시점에 저장된 값을 그대로 내린다. 유효 후보가 없었으면 null")
			java.util.Map<String, Object> goalEvaluation,

			@Schema(description = "화면에 그대로 띄우는 고지 문구", example = "최종 선택과 실행 책임은 사용자에게 있습니다.")
			String notice) {

		static Response of(PersistedRun run, Map<String, CardSnapshot> cardsById) {
			return new Response(
					run.optimizationId(), run.scenarioId(), run.scenarioVersion(), run.twinVersion(),
					run.resultState(), run.feasible(), run.generatedCandidates(), run.evaluatedCandidates(),
					run.rejectedByConstraint(), 0,
					run.candidates().stream().map(CandidateDto::of).toList(),
					PlanDto.of(run.candidates(), cardsById, run),
					run.conflicts(), run.minimumRelaxations(),
					// 저장해 둔 1등 후보의 월별 목표 평가를 그대로 내린다(V17) — 조회 시점에 다시
					// 계산하지 않으므로 CARD-06 200 응답의 goalEvaluation 과 항상 같은 값이다.
					// 유효 후보가 없었으면 null 이다.
					run.goalEvaluation(),
					"최종 선택과 실행 책임은 사용자에게 있습니다.");
		}
	}

	/** {@code rank}·{@code modifiedConditions}만 있다 — 관점·선정 근거·metrics 는 {@link PlanDto}가 채운다. */
	public record CandidateDto(
			@Schema(description = "후보 식별자", example = "cand_01JM1ZQ3M7XKPZ9WY2RTBCDEF")
			String candidateId,

			@Schema(description = "관점 안에서의 순위. 1 이 그 관점의 1등이다", example = "1")
			int rank,

			@Schema(description = "그 관점의 추천안(rank=1)인지", example = "true")
			boolean selected,

			@Schema(description = "이 후보가 바꾼 배치. 카드 ID 를 키로, 배정된 실행 월(YYYY-MM)을 값으로 갖는다",
					example = "{\"card_01JG...\": \"2026-11\"}")
			java.util.Map<String, String> modifiedConditions) {
		static CandidateDto of(PersistedCandidate c) {
			return new CandidateDto(c.candidateId(), c.rankNo(), c.selected(), c.modifiedConditions());
		}
	}

	/**
	 * OPT-02 {@code plans[]}(FR-OPT-008, Spec 2026-09-24-search-v2-reduction-and-top10-ranking §8). 저장된
	 * 후보 중 관점별 {@code rank ≤ 10}을 KEEP_RESERVE 전체 → MAX_REVENUE 전체, 각 관점 안 rank 오름차순으로
	 * 만든다. 두 관점의 1등이 같은 배치여도 둘 다 남긴다.
	 */
	public record PlanDto(
			@Schema(description = "실행안 식별자 (선정된 후보의 candidateId)", example = "cand_01JM1ZQ3M7XKPZ9WY2RTBCDEF")
			String planId,

			@Schema(description = "어떤 관점에서 고른 안인지",
					allowableValues = {"KEEP_RESERVE", "MAX_REVENUE"}, example = "KEEP_RESERVE")
			String perspective,

			@Schema(description = "두 관점의 1등이 같은 배치인지. rank=1 인 항목에서만 true 가 될 수 있고, "
					+ "true 면 화면에 \"두 유형 추천이 같습니다\"를 표시한다", example = "false")
			boolean duplicateAcrossProfiles,

			@Schema(description = "왜 이 안을 골랐는지의 선정 근거", example = "최저 잔액이 가장 높다")
			String selectionReason,

			@Schema(description = "관점 안에서의 순위 1~10. 1 이 그 관점의 추천안이다", example = "1")
			int rank,

			@Schema(description = "화면에 띄우는 이름", example = "지키기형 추천")
			String title,

			@Schema(description = "무엇을 언제로 옮겼는지. field · from · to · label 로 이루어진다")
			List<Map<String, Object>> changes,

			@Schema(description = "건드리지 않고 그대로 둔 카드. 잠금 카드와 직접 고른 카드가 여기 온다 (BR-041)")
			List<Map<String, Object>> kept,

			@Schema(description = "이 안의 시뮬레이션 결과 식별자. SIM-02 로 열어 12개월 리포트를 볼 수 있다",
					example = "res_01JM1ZQ3M7XKPZ9WY2RTBCDEF")
			String simulationResultId,

			@Schema(description = "이 안의 핵심 지표. firstCashGapAt · minimumBalance · safetyMargin 등. 모든 금액은 원 단위 정수다")
			Map<String, Object> metrics,

			@Schema(description = "이 안을 고르면 감수해야 하는 점. 탐색 시점에 저장된 문장이며 없으면 null 이다",
					example = "11월 여유 자금이 200만원 줄어듭니다.")
			String tradeOff,

			@Schema(description = "이 안을 실행하려면 해야 할 일. 탐색 시점에 저장된 값이며 없으면 빈 배열이다")
			List<String> actions,
			@Schema(description = "고정된 계산 입력의 CARD-07 승인 자료. 원본 자료가 부족한 과거 결과는 null")
			PlacementApproval approval) {

		/** OPT-02 {@code plans[]} 관점당 상한 (FR-OPT-008). */
		static final int PLANS_PER_PERSPECTIVE = 10;

		static List<PlanDto> of(List<PersistedCandidate> candidates, Map<String, CardSnapshot> cardsById) {
			return of(candidates, cardsById, null);
		}

		static List<PlanDto> of(List<PersistedCandidate> candidates, Map<String, CardSnapshot> cardsById, PersistedRun run) {
			List<PlanDto> plans = new ArrayList<>();
			// 관점별 상위 PLANS_PER_PERSPECTIVE 개 — 저장 순서(rank, perspective)를 관점 묶음으로 다시 세운다.
			// 과거 탐색(관점당 20행 저장)도 같은 규칙으로 앞 10개만 내린다. 과거 탐색은 추천안·개선안에만
			// 결과를 만들었으므로 결과가 없는 2위 이하 행은 내리지 않는다 — plans[].simulationResultId 는
			// 필수다(opt.md OPT-02). 1순위(추천안)는 결과 유무와 무관하게 예전처럼 내린다.
			List<PersistedCandidate> ordered = candidates.stream()
					.filter(c -> c.rankNo() <= PLANS_PER_PERSPECTIVE)
					.filter(c -> c.rankNo() == 1 || c.resultPublicId() != null)
					.sorted(java.util.Comparator
							.comparing((PersistedCandidate c) -> !"KEEP_RESERVE".equals(c.perspective()))
							.thenComparingInt(PersistedCandidate::rankNo))
					.toList();
			for (PersistedCandidate c : ordered) {
				// 리뷰 H-1′ — 두 관점의 1등(rank_no==1)끼리만 같은 배치인지 본다. 2위 이하는 같은 배치가
				// 다른 관점에 다른 순위로 나오는 것이 정상이라 표시하지 않는다(거짓 양성 방지). selected 가
				// 아니라 rank_no 로 잡는 것은 과거 탐색(병합으로 selected=false 가 된 1등 행)도 찾기 위해서다.
				boolean duplicateAcrossProfiles = c.rankNo() == 1 && candidates.stream()
						.anyMatch(other -> other.rankNo() == 1 && !other.perspective().equals(c.perspective())
								&& other.modifiedConditions().equals(c.modifiedConditions()));
				String typeName = "KEEP_RESERVE".equals(c.perspective()) ? "지키기형" : "최고 매출형";
				String title = c.rankNo() == 1 ? typeName + " 추천" : typeName + " " + c.rankNo() + "순위";
				// tradeOff·actions 는 탐색 완료 시점에 저장된 값이다(AI-005, V21). 여기서 만들지
				// 않는다 — 조회마다 다른 문장이 나오면 감수할 점을 믿을 수 없다.
				PlacementApproval approval = approval(run, c, cardsById);
				plans.add(new PlanDto(
						c.candidateId(), c.perspective(), duplicateAcrossProfiles, c.selectionReason(), c.rankNo(),
						title, buildChanges(c, cardsById, approval), buildKept(c, cardsById),
						c.resultPublicId(), buildMetrics(c), c.tradeOff(), c.actions(), approval));
			}
			return plans;
		}

		private static PlacementApproval approval(PersistedRun run, PersistedCandidate candidate,
				Map<String, CardSnapshot> cards) {
			if (run == null || run.frozenInput() == null) return null;
			var mapper = JsonMapper.builder().build();
			var input = mapper.readTree(run.frozenInput());
			// Older searches did not preserve the requested policy and evaluated only one occurrence.
			if (input.path("placementScheduleVersion").asInt() != 1 || !input.hasNonNull("operatingPolicy")) return null;
			OperatingPolicy policy = mapper.treeToValue(input.get("operatingPolicy"), OperatingPolicy.class);
			if (!candidate.perspective().equals(policy.profileType().name())) {
				// V8 은 두 유형 모두 비율을 받으므로 요청 비율을 그대로 옮겨 관점만 바꾼다(양방향).
				// V6·V7 은 옛 규칙 — MAX_REVENUE 는 비율 null, KEEP_RESERVE 후보는 비율을 몰라 승인 자료가 없다.
				boolean v8 = OperatingPolicy.POLICY_VERSION_V8_20260924.equals(policy.policyVersion());
				if (!v8 && !"MAX_REVENUE".equals(candidate.perspective())) return null;
				policy = new OperatingPolicy(OperatingPolicy.ProfileType.valueOf(candidate.perspective()),
						v8 ? policy.reserveRatio() : null, policy.basis(), policy.targetMetric(), policy.policyVersion());
			}
			return PlacementApproval.of(run.scenarioVersion(), run.twinVersion(), run.engineVersion(),
					policy, candidate.modifiedConditions(), cards);
		}

		/** 자동 배치 카드만 대상이다 — {@code modifiedConditions}가 그 카드들의 배정만 담는다. */
		private static List<Map<String, Object>> buildChanges(
				PersistedCandidate c, Map<String, CardSnapshot> cardsById, PlacementApproval approval) {
			List<Map<String, Object>> changes = new ArrayList<>();
			for (Map.Entry<String, String> e : c.modifiedConditions().entrySet()) {
				CardSnapshot card = cardsById.get(e.getKey());
				String title = card != null ? card.title() : e.getKey();
				List<String> from = card == null
						? List.of()
						: card.executionMonths().stream()
								.map(m -> m.month().toString()).distinct().sorted().toList();
				Map<String, Object> change = new LinkedHashMap<>();
				change.put("field", "executionMonths");
				change.put("from", from);
				change.put("to", approval == null ? List.of(e.getValue()) : approval.moves().stream()
						.filter(move -> move.cardId().equals(e.getKey())).findFirst().orElseThrow().executionMonths());
				change.put("label", PlanChangeLabels.change(title, e.getValue()));
				changes.add(change);
			}
			return changes;
		}

		/** 잠금·직접 선택 카드(자동 배치 대상이 아니었던 카드) — 이 후보에서도 그대로 유지된다(BR-041). */
		private static List<Map<String, Object>> buildKept(
				PersistedCandidate c, Map<String, CardSnapshot> cardsById) {
			List<Map<String, Object>> kept = new ArrayList<>();
			for (CardSnapshot card : cardsById.values()) {
				if (c.modifiedConditions().containsKey(card.cardId())) {
					continue; // 자동 배치 대상 — changes[] 에 이미 있다
				}
				Map<String, Object> item = new LinkedHashMap<>();
				item.put("cardId", card.cardId());
				item.put("label", PlanChangeLabels.kept(card.title(), card.locked()));
				kept.add(item);
			}
			return kept;
		}

		/**
		 * {@code additionalFinanceCost}·{@code scheduleDelayDays}·{@code newDebt}는 카드 전개
		 * 비교(BE-025)의 몫이라 0으로 둔다 — {@code SimulationJobWorker.buildComparisonMetricsJson}
		 * 과 같은 관례(그 계산이 아직 없을 때의 기본값, 지어낸 값이 아니다).
		 */
		private static Map<String, Object> buildMetrics(PersistedCandidate c) {
			Map<String, Object> metrics = new LinkedHashMap<>();
			metrics.put("firstCashGapAt", c.firstCashGapAt() == null ? null : c.firstCashGapAt().toString());
			metrics.put("minimumBalance", c.minimumBalance());
			metrics.put("safetyMargin", c.safetyMargin());
			metrics.put("additionalFinanceCost", 0L);
			metrics.put("scheduleDelayDays", 0);
			metrics.put("newDebt", 0L);
			return metrics;
		}
	}
}
