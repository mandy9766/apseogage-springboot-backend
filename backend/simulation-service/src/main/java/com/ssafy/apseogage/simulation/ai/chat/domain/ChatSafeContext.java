package com.ssafy.apseogage.simulation.ai.chat.domain;

import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryTimepoint;
import java.util.List;
import java.util.Objects;

/**
 * 챗봇 문장 생성에서 외부 LLM 에 전달하는 유일한 입력 ({@code NFR-034}, {@code FR-AI-019}).
 *
 * <p><b>여기에 담을 수 없는 것은 LLM 에 갈 수 없다.</b> 원문 거래·계좌번호·거래 상대방
 * 실명을 담을 필드를 두지 않는다 — 마스킹을 잊는 실수를 코드로 막는다.
 *
 * <p><b>{@code SafeContext} 를 재사용하지 않는 이유.</b> 그 타입은 {@code month} 를
 * 필수로 요구한다. 챗봇 답변은 월 단위가 아니다 — "지난 3개월 재료비 추이"는 어느 한
 * 달이 아니다. 그 타입은 두 서비스에 복제돼 정합 검사가 바이트 일치를 요구하므로,
 * 챗봇 때문에 느슨하게 만들면 {@code month} 없는 진단 요약이 컴파일된다 (Spec 설계 3).
 *
 * <p><b>도우미의 이전 답변은 담지 않는다.</b> 이전 턴의 숫자가 문장에 재인용되면 그
 * 숫자는 이번 요청의 {@code metrics} 에 없어서 답변 전체가 폐기된다 (Spec 설계 8).
 *
 * <p><b>대신 {@code priorQuestions} 는 담는다</b> ({@code S15P21A308-454}). 맥락을
 * 통째로 막았더니 "그게 몇월인데" 의 '그게' 가 무엇인지 알 방법이 없어 답을 만들지
 * 못했다. 사용자 질문에는 인용할 숫자가 없으므로 폐기 위험 없이 가리키는 말을
 * 풀 수 있다 — 막아야 할 것은 <b>답변</b>이지 <b>질문</b>이 아니었다.
 *
 * <p><b>{@code timepoints} 를 함께 싣는다</b> ({@code S15P21A308-454}). 예전에는
 * 검증만 시점을 알고 모델은 몰랐다 — 상위 계층이 문장의 날짜를 확정 시점과 대조해
 * 폐기하는데, 정작 그 시점을 프롬프트에 넣지 않았다. 모델은 본 적 없는 날짜로
 * 검증당하므로 날짜를 말하면 반드시 폐기됐고, "가장 위험해지는 순간은 언제야?" 에
 * 달을 말할 수 없었다. 검증 대상과 모델이 보는 것은 같아야 한다.
 *
 * @param question   사용자 질문 원문
 * @param priorQuestions 앞선 사용자 질문들. <b>도우미 답변은 없다</b>
 * @param metrics    인용 가능한 확정 수치. <b>이 밖의 숫자를 쓰면 폐기된다</b>
 * @param timepoints 인용 가능한 확정 시점. <b>이 밖의 날짜를 쓰면 폐기된다</b>
 * @param sources    근거 종류 (`STORE` / `PLAN` / `EXTERNAL`)
 * @param mismatched 재생성 요청일 때 앞선 시도에서 어긋난 지표 코드. <b>값은 담지 않는다</b>
 */
public record ChatSafeContext(
		String question,
		List<String> priorQuestions,
		List<SummaryMetric> metrics,
		List<SummaryTimepoint> timepoints,
		List<String> sources,
		List<String> mismatched,
		boolean retry) {

	public ChatSafeContext(String question, List<String> priorQuestions,
			List<SummaryMetric> metrics, List<SummaryTimepoint> timepoints,
			List<String> sources, List<String> mismatched) {
		this(question, priorQuestions, metrics, timepoints, sources, mismatched,
				mismatched != null && !mismatched.isEmpty());
	}

	public ChatSafeContext {
		Objects.requireNonNull(question, "question");
		priorQuestions = List.copyOf(Objects.requireNonNullElse(priorQuestions, List.of()));
		metrics = List.copyOf(Objects.requireNonNull(metrics, "metrics"));
		timepoints = List.copyOf(Objects.requireNonNullElse(timepoints, List.of()));
		sources = List.copyOf(Objects.requireNonNullElse(sources, List.of()));
		mismatched = List.copyOf(Objects.requireNonNullElse(mismatched, List.of()));
	}

	/** 첫 시도. */
	public static ChatSafeContext of(
			String question, List<String> priorQuestions, List<SummaryMetric> metrics,
			List<SummaryTimepoint> timepoints, List<String> sources) {
		return new ChatSafeContext(
				question, priorQuestions, metrics, timepoints, sources, List.of());
	}

	/**
	 * 재생성 시도.
	 *
	 * <p>어긋난 <b>지표 코드만</b> 알려 준다. 값을 보내면 모델이 그 값을 문장에 그대로
	 * 박아 통과시키므로, 검증이 "AI 가 맞는지"가 아니라 "AI 가 지시를 따랐는지"를 보는
	 * 것이 된다 (Spec 설계 6).
	 */
	public ChatSafeContext retryWith(List<String> mismatchedCodes) {
		return new ChatSafeContext(
				question, priorQuestions, metrics, timepoints, sources, mismatchedCodes, true);
	}

	public boolean isRetry() {
		return retry;
	}
}
