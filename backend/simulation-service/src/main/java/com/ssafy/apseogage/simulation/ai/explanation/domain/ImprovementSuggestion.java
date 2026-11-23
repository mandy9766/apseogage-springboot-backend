package com.ssafy.apseogage.simulation.ai.explanation.domain;

import java.util.Objects;

/**
 * 인용할 개선안 하나 ({@code AI-06} 의 {@code whatIf} 근거 · {@code S15P21A308-420}).
 *
 * <p><b>Engine 이 계산한 값이다.</b> AI 가 만들지 않는다 — 개선 효과는 숫자 판정이고
 * 그건 Backend 몫이다 ({@code CLAUDE.md} §7, {@code FR-AI-010}).
 *
 * <p><b>다시 계산하지 않는다.</b> {@code BE-035} 가 탐색 시점에 저장한
 * {@code optimization_candidate} 를 꺼내 쓸 뿐이다 ({@code FR-SIM-023}).
 *
 * <p><b>순위 1위 하나만 담는다.</b> {@code SIM-02} 는 후보를 여러 개 보여주지만
 * {@code whatIf} 는 문장 하나다. 여러 개를 한 문장에 넣으면 어느 숫자가 어느 후보의
 * 것인지 교차검증이 구분할 수 없다 (Spec 설계 2).
 *
 * @param suggestionPublicId    후보 공개 ID ({@code cnd_…}). 추적용이며 문장에 넣지 않는다
 * @param change                무엇을 바꾸는가. {@code SIM-02} 의
 *                              {@code improvementSuggestions[].change} 와 <b>같은 문구</b>다
 *                              ({@code CandidateChangeSummary}) — 한 후보를 두 화면이 다르게
 *                              설명하면 사용자는 제안 두 개로 읽는다.
 *                              <b>금액이 들어 있지 않다</b>: 확정 수치에 없는 금액이 문장에
 *                              섞이면 교차검증이 설명 전체를 폐기한다 ({@code FR-AI-010})
 * @param improvedMinimumBalance 개선안을 적용했을 때의 <b>월별</b> 최저 잔액 (원 단위 정수).
 *                              기준 결과의 월별 최저 잔액과 같은 축이다 (Spec 설계 3)
 */
public record ImprovementSuggestion(
		String suggestionPublicId,
		String change,
		long improvedMinimumBalance) {

	public ImprovementSuggestion {
		Objects.requireNonNull(suggestionPublicId, "suggestionPublicId");
		Objects.requireNonNull(change, "change");
	}
}
