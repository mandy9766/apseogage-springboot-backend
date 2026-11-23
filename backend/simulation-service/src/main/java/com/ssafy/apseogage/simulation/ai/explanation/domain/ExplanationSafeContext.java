package com.ssafy.apseogage.simulation.ai.explanation.domain;

import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryTimepoint;
import java.util.List;
import java.util.Objects;

/**
 * 결과 설명에서 외부 LLM 에 전달하는 <b>유일한</b> 입력 ({@code NFR-034}, {@code FR-AI-019}).
 *
 * <p><b>여기에 담을 수 없는 것은 LLM 에 갈 수 없다.</b> 원문 거래·계좌번호·거래 상대방
 * 실명을 담을 필드를 두지 않는다 — 마스킹을 잊는 실수를 코드로 막는다. 마스킹 함수를
 * 호출하는 방식은 호출을 빠뜨릴 수 있지만, 담을 자리가 없으면 빠뜨릴 수 없다.
 * 진단 요약의 {@code SafeContext} 와 같은 원칙이다.
 *
 * <p><b>왜 그 타입을 그대로 쓰지 않는가.</b> 진단 요약의 {@code SafeContext} 는
 * {@code month}·{@code unclassifiedCount} 처럼 월 단위 집계를 전제한 필드를 갖는다.
 * 결과 설명은 월이 아니라 결과 하나가 단위이고 미분류 건수라는 개념이 없다. 억지로
 * 맞추면 의미 없는 값을 채워 넣게 되고, 그 값이 프롬프트에 실려 모델을 헷갈리게 한다.
 *
 * <p>{@code metrics}·{@code timepoints} 는 나중에 교차검증에 쓰는 목록과 <b>같은 객체</b>다.
 * 즉 LLM 이 보는 값과 대조하는 값의 출처가 하나다 — 그래서 LLM 이 값을 바꾸면 반드시 잡힌다.
 *
 * @param riskVerdict 위험 판정. 문장의 어조를 정하는 근거다
 * @param metrics     인용 가능한 확정 금액. <b>이 밖의 숫자를 쓰면 폐기된다</b>
 * @param timepoints  인용 가능한 확정 시점. 비어 있으면 문장에 날짜가 있으면 안 된다
 * @param causes      원인 기여도. 비어 있으면 모델에게 원인을 말하지 말라고 지시한다
 * @param suggestion  인용할 개선안. {@code null} 이면 {@code whatIf} 를 비우라고 지시한다
 * @param mismatched  재생성 요청일 때 앞선 시도에서 어긋난 지표 코드. <b>값은 담지 않는다</b>
 */
public record ExplanationSafeContext(
		String riskVerdict,
		List<SummaryMetric> metrics,
		List<SummaryTimepoint> timepoints,
		List<CauseContribution> causes,
		ImprovementSuggestion suggestion,
		List<String> mismatched,
		boolean retry) {

	public ExplanationSafeContext(String riskVerdict, List<SummaryMetric> metrics,
			List<SummaryTimepoint> timepoints, List<CauseContribution> causes,
			ImprovementSuggestion suggestion, List<String> mismatched) {
		this(riskVerdict, metrics, timepoints, causes, suggestion, mismatched,
				mismatched != null && !mismatched.isEmpty());
	}

	public ExplanationSafeContext {
		Objects.requireNonNull(riskVerdict, "riskVerdict");
		metrics = List.copyOf(Objects.requireNonNull(metrics, "metrics"));
		timepoints = List.copyOf(Objects.requireNonNull(timepoints, "timepoints"));
		causes = List.copyOf(Objects.requireNonNullElse(causes, List.of()));
		mismatched = List.copyOf(Objects.requireNonNullElse(mismatched, List.of()));
	}

	/** 첫 시도. */
	public ExplanationSafeContext(
			String riskVerdict,
			List<SummaryMetric> metrics,
			List<SummaryTimepoint> timepoints,
			List<CauseContribution> causes,
			ImprovementSuggestion suggestion) {

		this(riskVerdict, metrics, timepoints, causes, suggestion, List.of());
	}

	/**
	 * 재생성 시도.
	 *
	 * <p>어긋난 <b>지표 코드만</b> 알려 준다. 값을 보내면 모델이 그 값을 문장에 그대로
	 * 박아 통과시키므로, 검증이 "AI 가 맞는지"가 아니라 "AI 가 지시를 따랐는지"를 보는
	 * 것이 된다. 챗봇의 {@code ChatSafeContext.retryWith} 와 같은 규칙이다.
	 */
	public ExplanationSafeContext retryWith(List<String> mismatchedCodes) {
		return new ExplanationSafeContext(
				riskVerdict, metrics, timepoints, causes, suggestion, mismatchedCodes, true);
	}

	public boolean isRetry() {
		return retry;
	}
}
