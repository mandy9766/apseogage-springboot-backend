package com.ssafy.apseogage.simulation.ai.plannarration.application;

import com.ssafy.apseogage.simulation.ai.plannarration.domain.PlanFacts;
import com.ssafy.apseogage.simulation.ai.plannarration.domain.PlanNarration;
import com.ssafy.apseogage.simulation.ai.plannarration.domain.PlanSafeContext;
import com.ssafy.apseogage.simulation.ai.summary.application.SafetyPolicyGuard;
import com.ssafy.apseogage.simulation.ai.summary.application.SummaryVerifier;
import com.ssafy.apseogage.simulation.ai.summary.application.VerificationResult;
import com.ssafy.apseogage.simulation.ai.summary.domain.GeneratedSummary;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 추천안의 Trade-off·실행 행동을 만든다 ({@code AI-005}, {@code S15P21A308-296}).
 *
 * <p><b>탐색이 끝난 시점에 부른다. 조회 시점이 아니다.</b> {@code OPT-02} 는 저장된 결과를
 * 읽는 동기 GET 이라, 여기에 LLM 호출이 들어가면 조회 응답 시간이 모델에 묶이고 같은 결과를
 * 두 번 보면 감수할 점이 달라진다. {@code goalEvaluation}({@code V17})이 이미 같은 이유로
 * 같은 선택을 했다.
 *
 * <p><b>설명은 부가 정보다.</b> 여기서 무엇이 실패하든 탐색 결과를 되돌리지 않는다 — 숫자는
 * 이미 확정돼 있고, 설명 때문에 그것을 못 보는 것은 제1원칙에 어긋난다.
 */
@Service
public class PlanNarrationService {

	private static final Logger log = LoggerFactory.getLogger(PlanNarrationService.class);

	private final Optional<PlanNarrator> narrator;
	private final PlanNarrationFacts facts;
	private final SummaryVerifier verifier;
	private final SafetyPolicyGuard guard;

	public PlanNarrationService(
			Optional<PlanNarrator> narrator,
			PlanNarrationFacts facts,
			SummaryVerifier verifier,
			SafetyPolicyGuard guard) {
		this.narrator = narrator;
		this.facts = facts;
		this.verifier = verifier;
		this.guard = guard;
	}

	/**
	 * 추천안마다 설명을 만든다.
	 *
	 * <p><b>같은 배치는 한 번만 만든다.</b> 두 관점이 같은 배치를 가리키면
	 * ({@code duplicateAcrossProfiles}) 감수하는 것도 같다. 따로 만들면 같은 것을 두
	 * 문장으로 다르게 설명하게 된다 (Spec 설계 3).
	 *
	 * @return 후보 공개 ID → 설명. <b>만들지 못한 후보는 목록에 없다</b> — 빈 문자열로
	 *     채우지 않는다. 호출자는 없는 것을 없는 대로 저장한다
	 */
	public Map<String, PlanNarration> narrate(List<PlanFacts> plans, LocalDate baseMonth) {
		if (narrator.isEmpty()) {
			// AI Service 미연동. 조용한 미제공이다 (FR-AI-013).
			return Map.of();
		}

		Map<String, PlanNarration> out = new LinkedHashMap<>();
		Map<List<String>, PlanNarration> byChanges = new LinkedHashMap<>();

		for (PlanFacts plan : plans) {
			if (plan.nothingToExplain()) {
				continue;
			}
			PlanNarration shared = byChanges.get(plan.changes());
			if (shared != null) {
				// 같은 배치다. 같은 문장을 쓴다.
				out.put(plan.candidatePublicId(), shared);
				continue;
			}
			PlanNarration made = narrateOne(plan, baseMonth);
			if (made != null) {
				byChanges.put(plan.changes(), made);
				out.put(plan.candidatePublicId(), made);
			}
		}
		return Map.copyOf(out);
	}

	private PlanNarration narrateOne(PlanFacts plan, LocalDate baseMonth) {
		PlanSafeContext safe = new PlanSafeContext(
				plan, facts.metrics(plan, baseMonth), facts.timepoints(plan));

		PlanNarrator.Draft draft;
		try {
			draft = narrator.get().narrate(safe);
		} catch (RuntimeException e) {
			// 값이나 응답 본문은 남기지 않는다 (NFR-034) — 형태만 알린다.
			log.warn("추천안 설명 생성 실패. 설명 없이 진행한다. perspective={} cause={}",
					plan.perspective(), e.getClass().getSimpleName());
			return null;
		}
		if (draft == null) {
			return null;
		}

		PlanNarration candidate = PlanNarration.of(draft.tradeOff(), draft.actions());
		if (candidate == null) {
			return null;
		}

		// 안전정책을 먼저 본다 — 금융상품 권유나 "최적입니다" 단정은 숫자가 맞아도
		// 내보내면 안 되는 문장이라, 교차검증 결과와 무관하게 폐기된다 (AI-006).
		SafetyPolicyGuard.Verdict verdict = guard.inspect(candidate.allSentences());
		if (!verdict.passed()) {
			log.warn("추천안 설명이 안전정책에 걸렸다. perspective={} reasons={}",
					plan.perspective(), verdict.reasons());
			return null;
		}

		// 두 필드를 한 덩어리로 검증한다. 한쪽만 통과시키면 감수할 점을 모르는 채로
		// 실행 행동만 남는다 (FR-AI-010 전부-아니면-전무).
		GeneratedSummary asSummary =
				new GeneratedSummary(candidate.tradeOff(), candidate.actions(), List.of());
		// 바꿀 것·유지할 것은 Engine 이 저장한 문구를 "그대로 인용하라"고 준 것이다
		// (BR-013). 그 안의 달("2026-12 로 조정")은 모델이 지어낸 것이 아니므로
		// 확정 시점에 없다는 이유로 폐기하면 안 된다.
		List<String> quoted = new ArrayList<>(plan.changes());
		quoted.addAll(plan.kept());
		VerificationResult result =
				verifier.verify(asSummary, safe.metrics(), safe.timepoints(), quoted);

		// passed() 가 아니라 mismatchCount 를 본다 — 의도적인 차이다.
		//
		// passed() 는 "숫자를 하나 이상 인용했는가" 까지 요구한다. 진단 요약(AI-15)에는
		// 맞는 규칙이다. 그 계약이 요구하는 것은 확정 수치를 근거로 한 요약이고, 숫자가
		// 없으면 요약이 아니기 때문이다.
		//
		// Trade-off 는 다르다. "장비 구매가 미뤄지는 대신 직원 채용은 그대로 유지됩니다"
		// 는 숫자가 하나도 없지만 완전히 근거 있는 문장이다 — 근거는 금액이 아니라
		// changes[]·kept[] 이고, 그것은 Engine 이 확정한 배치다. 여기서 숫자를 요구하면
		// 모델이 쓸 필요 없는 금액을 끼워 넣게 되고, 그 금액이 폐기 확률만 올린다.
		//
		// 근거 없는 숫자를 막는 일은 그대로 한다 — mismatchCount 가 그 몫이다.
		if (result.mismatchCount() > 0) {
			log.warn("추천안 설명이 확정 수치와 어긋나 폐기한다. perspective={} mismatched={}",
					plan.perspective(), result.mismatchedCodes());
			return null;
		}

		return candidate;
	}
}
