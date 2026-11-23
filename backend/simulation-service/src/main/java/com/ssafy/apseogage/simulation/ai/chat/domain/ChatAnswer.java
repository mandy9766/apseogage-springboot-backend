package com.ssafy.apseogage.simulation.ai.chat.domain;

import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolBasis;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolResult;
import com.ssafy.apseogage.simulation.ai.whatif.domain.AnswerAction;
import com.ssafy.apseogage.simulation.ai.whatif.domain.BalanceChart;
import com.ssafy.apseogage.simulation.ai.whatif.domain.CollectedPlan;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 챗봇 답변 하나 ({@code AI-11} 응답).
 *
 * <p><b>{@code metrics}·{@code sources}·{@code basis} 는 어떤 상태에서도 채워진다.</b>
 * 수치·출처 이동은 AI 장애와 무관하게 동작해야 한다 ({@code FR-AI-013}).
 * {@code answer} 만 {@link AnswerStatus#VERIFIED} 일 때 채워진다.
 *
 * @param status            판정
 * @param answer            답변 본문. 폐기·미제공이면 {@code null}
 * @param metrics           답변이 인용한 확정 수치
 * @param sources           근거 출처
 * @param basis             사용한 기준 버전
 * @param warnings          비치명 경고. 일부 근거를 못 쓴 이유
 * @param limitations       해석 한계
 * @param followUpQuestions 후속 질문
 * @param notice            폐기·미제공 안내. 정상이면 {@code null}
 * @param metricSources     지표 코드 → 그 지표가 <b>실제로 온</b> 출처 ID
 *                          ({@code S15P21A308-454}). 예전에는 모든 지표가 모든
 *                          출처를 가리켜 "현재 현금 잔액 · 내 가게 · 계획 계산 결과"
 *                          처럼 틀린 출처가 붙었다 ({@code FR-AI-018})
 * @param citedMetricCodes  답변 문장이 <b>실제로 인용한</b> 지표 코드. 화면이 이것을
 *                          먼저 보이고 나머지를 접는다
 * @param chart             가정 계산의 월말 잔액 그래프 (Spec 2026-09-26 §E). 없으면 {@code null}.
 *                          <b>문장이 폐기돼도 남는다</b> — 값이 전부 Engine 결과다
 * @param actions           답변 아래 버튼. 화면 이동뿐이다 (FR-AI-020)
 * @param collect           가정 계산 턴에서 모은 조건 (Spec 2026-09-27-chat-agent-and-area-insights). 없으면 {@code null}
 */
public record ChatAnswer(
		AnswerStatus status,
		String answer,
		List<SummaryMetric> metrics,
		List<AnswerSource> sources,
		ToolBasis basis,
		List<ToolResult.Warning> warnings,
		List<String> limitations,
		List<String> followUpQuestions,
		String notice,
		Map<String, List<String>> metricSources,
		Set<String> citedMetricCodes,
		BalanceChart chart,
		List<AnswerAction> actions,
		CollectedPlan collect) {

	/** 그래프·버튼이 없는 답변. 기존 팩터리가 쓴다. */
	public ChatAnswer(AnswerStatus status, String answer, List<SummaryMetric> metrics,
			List<AnswerSource> sources, ToolBasis basis, List<ToolResult.Warning> warnings,
			List<String> limitations, List<String> followUpQuestions, String notice,
			Map<String, List<String>> metricSources, Set<String> citedMetricCodes) {
		this(status, answer, metrics, sources, basis, warnings, limitations, followUpQuestions, notice,
				metricSources, citedMetricCodes, null, List.of(), null);
	}

	public ChatAnswer {
		Objects.requireNonNull(status, "status");
		actions = List.copyOf(Objects.requireNonNullElse(actions, List.of()));
		metricSources = Map.copyOf(Objects.requireNonNullElse(metricSources, Map.of()));
		citedMetricCodes = Set.copyOf(Objects.requireNonNullElse(citedMetricCodes, Set.of()));
		metrics = List.copyOf(Objects.requireNonNullElse(metrics, List.of()));
		sources = List.copyOf(Objects.requireNonNullElse(sources, List.of()));
		warnings = List.copyOf(Objects.requireNonNullElse(warnings, List.of()));
		limitations = List.copyOf(Objects.requireNonNullElse(limitations, List.of()));
		followUpQuestions = List.copyOf(Objects.requireNonNullElse(followUpQuestions, List.of()));
	}

	/**
	 * <b>Backend 가 판정한 한계</b>를 앞에 덧붙인다.
	 *
	 * <p>AI 가 만든 문구는 지우지 않고 <b>추가만</b> 한다. 앞에 두는 이유는 이쪽이
	 * 사실이고 뒤쪽이 생성물이기 때문이다 — 사용자가 먼저 읽어야 하는 것은 사실이다.
	 *
	 * <p><b>폐기·미제공 상태에서도 붙인다.</b> 그 상태에서도 {@code metrics} 는 화면에
	 * 남고 ({@code FR-AI-013}), "상권 평균 대비 140%" 를 순위로 오해할 여지는 문장이
	 * 폐기됐다고 사라지지 않는다 ({@code BR-045}).
	 *
	 * <p>같은 문구를 두 번 넣지 않는다 — Tool 이 여러 번 성공해도 한계는 하나다.
	 */
	public ChatAnswer plusLimitations(List<String> backendLimitations) {
		if (backendLimitations == null || backendLimitations.isEmpty()) {
			return this;
		}
		// LinkedHashSet 이라 순서는 유지되고 중복만 사라진다. AI 가 같은 Tool 을 두 번
		// 제안하면 backendLimitations 안에서도 중복이 생기므로 양쪽 모두 걸러야 한다.
		java.util.Set<String> merged = new java.util.LinkedHashSet<>(backendLimitations);
		merged.addAll(limitations);
		return new ChatAnswer(status, answer, metrics, sources, basis,
				warnings, List.copyOf(merged), followUpQuestions, notice,
				metricSources, citedMetricCodes, chart, actions, collect);
	}

	/**
	 * 지표별 출처와 인용 여부를 덧붙인다 ({@code S15P21A308-454}).
	 *
	 * <p>팩터리마다 인자를 늘리지 않고 따로 붙인다 — 이 둘은 답변의 판정과 무관하고,
	 * 폐기된 답변에도 {@code metrics} 는 남으므로 출처는 그때도 정확해야 한다.
	 */
	public ChatAnswer withEvidence(
			Map<String, List<String>> sourcesByMetric, Set<String> cited) {

		return new ChatAnswer(status, answer, metrics, sources, basis,
				warnings, limitations, followUpQuestions, notice, sourcesByMetric, cited, chart, actions, collect);
	}

	/**
	 * 가정 계산의 그래프와 버튼을 붙인다 (Spec 2026-09-26 §E).
	 *
	 * <p>판정과 무관하게 붙인다 — 문장이 폐기돼도 그래프는 Engine 값이라 그대로 보여 준다.
	 */
	public ChatAnswer withWhatIf(BalanceChart balanceChart, List<AnswerAction> buttons) {
		return new ChatAnswer(status, answer, metrics, sources, basis, warnings, limitations,
				followUpQuestions, notice, metricSources, citedMetricCodes, balanceChart, buttons, collect);
	}

	/** 상권 인사이트 그래프를 붙인다 (Spec 2026-09-27-chat-agent-and-area-insights). 버튼은 그대로 둔다. */
	public ChatAnswer withChart(BalanceChart areaChart) {
		return new ChatAnswer(status, answer, metrics, sources, basis, warnings, limitations,
				followUpQuestions, notice, metricSources, citedMetricCodes, areaChart, actions, collect);
	}

	/** 가정 계산 턴에서 모은 조건을 붙인다 (Spec 2026-09-27-chat-agent-and-area-insights). */
	public ChatAnswer withCollect(CollectedPlan collected) {
		return new ChatAnswer(status, answer, metrics, sources, basis, warnings, limitations,
				followUpQuestions, notice, metricSources, citedMetricCodes, chart, actions, collected);
	}

	/**
	 * 이어서 물어볼 질문을 서버가 만든 것으로 바꾼다 (Spec 2026-09-26-chat-demo-polish-2 5).
	 *
	 * <p>판정과 무관하게 바꾼다 — 서버 템플릿은 생성물이 아니라서 문장이 폐기돼도 믿을 수 있다.
	 */
	public ChatAnswer withFollowUps(List<String> questions) {
		return new ChatAnswer(status, answer, metrics, sources, basis, warnings, limitations,
				questions, notice, metricSources, citedMetricCodes, chart, actions, collect);
	}

	/** 검증을 통과한 답변. */
	public static ChatAnswer verified(
			String answer,
			List<SummaryMetric> metrics,
			List<AnswerSource> sources,
			ToolBasis basis,
			List<ToolResult.Warning> warnings,
			List<String> limitations,
			List<String> followUpQuestions) {

		return new ChatAnswer(AnswerStatus.VERIFIED, answer, metrics, sources, basis,
				warnings, limitations, followUpQuestions, null, Map.of(), Set.of());
	}

	/**
	 * 인사·능력 안내 ({@code S15P21A308-453}).
	 *
	 * <p><b>수치가 없는데 {@code VERIFIED} 인 유일한 경우다.</b> 교차검증은 AI 가
	 * 말한 숫자를 확정 수치와 대조하는 장치인데, 이 답변에는 대조할 숫자가 없다 —
	 * 숫자를 쓰지 않는 것이 이 종류의 정의이고 {@code ConversationalAnswerGuard} 가
	 * 그것을 강제한다. 검증할 것이 없으니 폐기할 것도 없다.
	 *
	 * <p>데이터 답변의 "숫자 없는 문장은 통과시키지 않는다" 규칙을 <b>완화하지
	 * 않는다</b>. 그 규칙은 그대로다 — 이것은 다른 종류의 답변이다.
	 *
	 * <p>{@code sources} 가 비는 것도 사실 그대로다. 아무것도 조회하지 않았다.
	 */
	public static ChatAnswer conversational(
			String answer, ToolBasis basis, List<String> followUpQuestions) {

		return new ChatAnswer(AnswerStatus.VERIFIED, answer, List.of(), List.of(), basis,
				List.of(), List.of(), followUpQuestions, null, Map.of(), Set.of());
	}

	/**
	 * 문장을 폐기했다. 수치는 남긴다.
	 *
	 * <p>{@code limitations}·{@code followUpQuestions} 를 넘기지 않는다 — 폐기된 문장과
	 * 같은 생성물이므로 같은 근거로 신뢰할 수 없다.
	 */
	public static ChatAnswer discarded(
			List<SummaryMetric> metrics,
			List<AnswerSource> sources,
			ToolBasis basis,
			List<ToolResult.Warning> warnings) {

		return new ChatAnswer(AnswerStatus.DISCARDED, null, metrics, sources, basis,
				warnings, List.of(), List.of(),
				"답변이 계산 결과와 일치하지 않아 표시하지 않습니다. 결과 화면에서 값을 확인해 주세요.", Map.of(), Set.of());
	}

	/**
	 * 금융 안전정책에 걸려 문장을 폐기했다 (FR-AI-009, FR-AI-011, FR-AI-012).
	 *
	 * <p>{@link #discarded} 와 <b>상태는 같고 안내만 다르다.</b> 화면이 하는 일이
	 * 같으므로 새 상태값을 만들지 않는다 ({@code OQ-016} 가 두 API 의 상태값을 일부러
	 * 통일한 것과 같은 이유). 다만 문구까지 같으면 사용자가 "계산이 틀렸나" 로
	 * 오해한다 — 수치는 정상이다.
	 */
	public static ChatAnswer discardedBySafety(
			List<SummaryMetric> metrics,
			List<AnswerSource> sources,
			ToolBasis basis,
			List<ToolResult.Warning> warnings) {

		return new ChatAnswer(AnswerStatus.DISCARDED, null, metrics, sources, basis,
				warnings, List.of(), List.of(),
				"답변이 안내 기준에 맞지 않아 표시하지 않습니다. 조회된 수치는 그대로 확인할 수 있습니다.", Map.of(), Set.of());
	}

	/**
	 * 문장에 인용한 확정 수치가 하나도 없어 폐기했다 ({@code S15P21A308-451}).
	 *
	 * <p>{@link #discarded} 와 <b>상태는 같고 안내만 다르다.</b> 숫자 없는 문장을
	 * 통과시키지 않는 규칙은 그대로 둔다 — 근거 없는 판단("안전합니다")이 답변으로
	 * 나가면 안 된다 (CLAUDE.md §7).
	 *
	 * <p>다만 <b>왜 폐기했는지가 다르다.</b> 불일치가 0인데 검증한 숫자도 0이면,
	 * 모델이 틀린 숫자를 말한 것이 아니라 <b>인용할 수치가 없어 숫자를 쓰지 않은</b>
	 * 것이다. 챗봇에서는 거의 언제나 "질문한 기간·항목의 자료가 없다" 는 뜻이다.
	 * 그런데도 "계산 결과와 일치하지 않습니다" 라고 안내하면 사용자는 자기 데이터가
	 * 틀렸다고 읽는다 — 실제로 "재작년 7월 매출" 질문에서 그렇게 나왔다.
	 */
	public static ChatAnswer discardedWithoutFigures(
			List<SummaryMetric> metrics,
			List<AnswerSource> sources,
			ToolBasis basis,
			List<ToolResult.Warning> warnings) {

		return new ChatAnswer(AnswerStatus.DISCARDED, null, metrics, sources, basis,
				warnings, List.of(), List.of(),
				"물어보신 내용에 해당하는 수치가 없어 답변을 만들지 못했습니다. "
						+ "다른 기간이나 항목으로 물어봐 주세요.", Map.of(), Set.of());
	}

	/** 문장을 만들지 못했다. 수치는 남긴다. */
	public static ChatAnswer unavailable(
			List<SummaryMetric> metrics,
			List<AnswerSource> sources,
			ToolBasis basis,
			List<ToolResult.Warning> warnings) {

		return new ChatAnswer(AnswerStatus.UNAVAILABLE, null, metrics, sources, basis,
				warnings, List.of(), List.of(),
				"지금은 답변을 만들 수 없습니다. 조회된 수치는 그대로 확인할 수 있습니다.", Map.of(), Set.of());
	}
}
