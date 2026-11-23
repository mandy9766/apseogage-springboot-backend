package com.ssafy.apseogage.simulation.ai.plannarration.domain;

import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryTimepoint;
import java.util.List;
import java.util.Objects;

/**
 * 외부 LLM 에 보내도 되는 것만 담는다 ({@code NFR-034}, {@code FR-AI-019}).
 *
 * <p>계좌·거래 원문은 담을 자리가 없다. 내부 PK 도 없다 — 지표 코드와 값, 카드 <b>제목</b>
 * 뿐이다.
 *
 * @param plan       인용 가능한 확정 사실
 * @param metrics    교차검증 대상 수치. <b>LLM 에게 주는 것과 대조하는 것이 같은 목록이어야
 *                   한다</b> — 따로 만들면 지시대로 쓴 문장이 폐기되는 오탐이 생긴다
 * @param timepoints 확정 시점. {@code null} 인 시점도 넣는다 — 빼면 "언급이 없으니 추측해도
 *                   되겠다"로 읽는다
 */
public record PlanSafeContext(
		PlanFacts plan, List<SummaryMetric> metrics, List<SummaryTimepoint> timepoints) {

	public PlanSafeContext {
		Objects.requireNonNull(plan, "plan");
		metrics = List.copyOf(Objects.requireNonNullElse(metrics, List.of()));
		timepoints = List.copyOf(Objects.requireNonNullElse(timepoints, List.of()));
	}
}
