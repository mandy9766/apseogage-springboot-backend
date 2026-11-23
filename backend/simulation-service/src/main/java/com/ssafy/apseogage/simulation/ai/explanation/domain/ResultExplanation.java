package com.ssafy.apseogage.simulation.ai.explanation.domain;

import com.ssafy.apseogage.simulation.ai.summary.application.VerificationResult;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryStatus;
import java.util.List;
import java.util.Objects;

/**
 * 조립이 끝난 결과 설명 ({@code AI-06}).
 *
 * <p><b>문장이 없어도 이 객체는 의미가 있다.</b> {@code why}·{@code basis} 는 Engine
 * 값이라 AI 가 실패해도 그대로 남는다 ({@code FR-AI-013}). 그래서 화면은 설명이 없을
 * 때도 근거 수치를 보여줄 수 있다.
 *
 * <p>{@link SummaryStatus} 를 그대로 쓴다 — {@code VERIFIED}·{@code DISCARDED}·
 * {@code UNAVAILABLE} 세 값이 {@code AI-06} 의 {@code explanationStatus} 와
 * <b>이름까지 같다.</b> 변환 계층을 만들면 두 열거형이 언젠가 갈라진다.
 *
 * @param resultPublicId 설명 대상 결과
 * @param status         교차검증 결과
 * @param when           언제 문제가 생기는가. 검증을 통과했을 때만 채워진다
 * @param howMuch        얼마가 부족한가. 검증을 통과했을 때만 채워진다
 * @param whatIf         무엇을 바꾸면 해결되는가.
 *                       <b>지금은 항상 {@code null}</b> — Engine 개선안이 없으면
 *                       예측을 만들 수 없다 ({@code OQ-032}, Spec §5-5)
 * @param why            원인 기여도. <b>AI 실패와 무관하게</b> Engine 값 그대로 남는다
 * @param basis          버전·기준 시각·가정
 * @param limitations    AI 가 쓴 해석 한계. 폐기되면 함께 버린다
 * @param notice         비어 있는 이유를 사용자에게 알리는 문구. 없으면 {@code null}
 * @param verification   교차검증 통계
 */
public record ResultExplanation(
		String resultPublicId,
		SummaryStatus status,
		String when,
		String howMuch,
		String whatIf,
		List<CauseContribution> why,
		ExplanationBasis basis,
		List<String> limitations,
		String notice,
		VerificationResult verification) {

	public ResultExplanation {
		Objects.requireNonNull(resultPublicId, "resultPublicId");
		Objects.requireNonNull(status, "status");
		Objects.requireNonNull(basis, "basis");
		why = List.copyOf(Objects.requireNonNullElse(why, List.of()));
		limitations = List.copyOf(Objects.requireNonNullElse(limitations, List.of()));
	}
}
