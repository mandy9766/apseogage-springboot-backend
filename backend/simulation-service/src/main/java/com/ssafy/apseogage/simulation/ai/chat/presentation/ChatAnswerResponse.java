package com.ssafy.apseogage.simulation.ai.chat.presentation;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.ssafy.apseogage.simulation.ai.chat.domain.AnswerStatus;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatAnswer;
import com.ssafy.apseogage.simulation.ai.summary.domain.MetricUnit;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * {@code AI-11} 응답 본문.
 *
 * <p>도메인 타입을 그대로 직렬화하지 않는다. 도메인은 조립에 편한 모양이고 응답은
 * 계약이 정한 모양이다 — 도메인을 고칠 때 프런트가 같이 깨지면 안 된다.
 *
 * <p>{@code answer} 는 {@link AnswerStatus#VERIFIED} 일 때만 채워진다.
 * {@code metrics}·{@code sources}·{@code basis} 는 <b>어떤 상태에서도</b> 채워진다 —
 * 수치·출처 이동은 AI 장애와 무관하게 동작해야 한다 ({@code FR-AI-013}).
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ChatAnswerResponse(
		String answer,
		AnswerStatus answerStatus,
		List<Metric> metrics,
		List<Source> sources,
		Basis basis,
		List<Warning> warnings,
		List<String> limitations,
		List<String> followUpQuestions,
		String notice,
		long elapsedMs,
		Chart chart,
		List<Action> actions,
		List<Link> links,
		Collect collect) {

	/**
	 * 가정 계산의 월말 잔액 그래프 (Spec 2026-09-26 §E) · 상권 인사이트 그래프 (Spec 2026-09-27). 없으면 {@code null}.
	 *
	 * <p>값은 전부 Engine·Tool 결과다. 문장이 폐기돼도 그래프는 남는다. {@code AREA_*} 에서는 {@code months} 가
	 * x축 라벨이고 {@code highlight} 가 강조할 칸(우리 동네) 인덱스다. 가정 계산 그래프는 {@code highlight} 가 {@code null}.
	 */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Chart(String kind, List<String> months, List<Series> series, Long reserve, Integer highlight) {
	}

	/**
	 * 가정 계산 턴에서 모은 조건 (Spec 2026-09-27-chat-agent-and-area-insights). 가정 계산 턴이 아니면 {@code null}.
	 *
	 * <p>사장님이 말한 값만 담긴다. {@code missing} 은 빠진 것(계산했으면 빈 배열).
	 *
	 * <p>{@code items} 는 함께 모은 계획 전부(늘 1개 이상), 최상위 필드는 초점 계획 — 빠진 게 있는 첫 계획, 없으면
	 * 마지막 계획 (Spec 2026-09-27-chat-plan-basket).
	 */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Collect(String tool, String title, String presetId, Long amount, String startMonth,
			Integer durationMonths, List<String> missing, List<CollectItem> items) {
	}

	/** 모은 계획 하나. 뜻은 {@link Collect} 최상위 필드와 같다. */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record CollectItem(String title, String presetId, Long amount, String startMonth, Integer durationMonths,
			List<String> missing) {
	}

	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Series(String key, String label, List<Long> values) {
	}

	/** 답변 아래 버튼. 화면 이동뿐이며 서버는 아무것도 저장하지 않는다 (FR-AI-020). */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Action(String type, String label, ActionPayload payload) {
	}

	/**
	 * 사장님이 말한 카드 초안. 모르는 값은 {@code null} 이다.
	 *
	 * <p>최상위 필드는 첫 카드, {@code items} 는 함께 계산한 카드 전부(늘 1개 이상) (Spec 2026-09-27-chat-plan-basket).
	 */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record ActionPayload(String presetId, String title, Long amount, String startMonth,
			Integer durationMonths, List<ActionPayloadItem> items) {
	}

	/** 카드 초안 한 장. 뜻은 {@link ActionPayload} 최상위 필드와 같다. */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record ActionPayloadItem(String presetId, String title, Long amount, String startMonth,
			Integer durationMonths) {
	}

	/**
	 * 답변 아래에 붙는 이동 버튼 (Spec 2026-09-26 C3).
	 *
	 * <p><b>경로를 서버가 만들지 않는다</b> — {@link Source} 와 같은 이유다. 서버는 무엇으로
	 * 가는지({@code type})와 공개 ID 만 주고 화면이 제 라우팅으로 주소를 만든다.
	 *
	 * <p>{@code resultId} 는 계획 결과 Tool 이 읽은 공개 ID 다. LLM 이 만든 값이 아니다.
	 */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Link(String type, String resultId, String label) {
	}

	/** 결과 링크 라벨. 버튼 문구라 화면마다 달라질 이유가 없다. */
	static final String RESULT_LINK_LABEL = "결과 자세히 보기";

	/**
	 * 답변이 인용한 확정 수치.
	 *
	 * <p>프런트는 이 값·단위만 렌더링하고 <b>본문에서 숫자를 다시 파싱하지 않는다.</b>
	 * 그래야 표시값과 검증된 값이 같다.
	 */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Metric(
			String code,
			String label,
			BigDecimal value,
			MetricUnit unit,
			Period period,
			List<String> sourceIds,
			/**
			 * 답변 문장이 이 지표를 실제로 인용했는지 ({@code S15P21A308-454}).
			 *
			 * <p>조회한 것을 모두 그리면 무엇이 답이고 무엇이 곁다리인지 알 수 없다.
			 * 화면은 인용된 것을 먼저 보이고 나머지를 접는다. 답변이 폐기되면
			 * 전부 {@code false} 다 — 인용한 문장이 없기 때문이다.
			 */
			boolean cited) {
	}

	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Period(LocalDate from, LocalDate to) {
	}

	/**
	 * 근거 출처.
	 *
	 * <p><b>내부 근거의 {@code navigation} 은 서버가 만들지 않는다.</b> 화면 경로는
	 * 프런트 라우팅이고, 서버가 문자열로 만들면 라우팅을 바꿀 때마다 배포가 묶인다 —
	 * 프런트가 {@code reference} 로 만든다.
	 *
	 * <p><b>{@code EXTERNAL} 만 예외다.</b> 계약이 "{@code navigation.href} 는 Backend 가
	 * 생성한 허용된 내부 경로 또는 외부 제공기관 URL 만 반환하며 LLM 이 임의 URL 을
	 * 만들지 못하게 한다" 고 못박는다. 외부 링크는 프런트가 조립할 근거가 없고, 조립하게
	 * 두면 결국 LLM 이 준 문자열을 쓰게 된다.
	 *
	 * <p>{@code provider} 이하는 {@code EXTERNAL} 일 때만 채워진다. 내부 근거에서는
	 * {@code null} 이고 {@code spring.jackson.default-property-inclusion=non_null} 이
	 * 응답에서 지운다 — 기존 응답 모양이 바뀌지 않는다.
	 */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Source(
			String sourceId,
			String type,
			String label,
			Reference reference,
			String provider,
			String dataset,
			Region region,
			Period period,
			OffsetDateTime updatedAt,
			OffsetDateTime retrievedAt,
			String freshness,
			Navigation navigation) {
	}

	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Reference(String resourceType, String referenceId, Long version) {
	}

	/** 외부 자료의 기준 지역 ({@code BR-045}). */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Region(String code, String name) {
	}

	/** 원본으로 이동하는 링크. {@code kind} 는 {@code IN_APP} 또는 {@code EXTERNAL} 이다. */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Navigation(String kind, String href, String label) {
	}

	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Basis(long twinVersion, Long scenarioVersion) {
	}

	/**
	 * 비치명 경고.
	 *
	 * <p>문구를 서버가 만들지 않는다 — 코드만 넘기고 표현은 화면이 정한다.
	 * 문구를 서버가 만들면 다국어·톤 변경 때마다 배포해야 한다.
	 */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	public record Warning(String code, String capabilityCode, boolean retryable) {
	}

	/**
	 * 근거 하나를 계약 모양으로 옮긴다.
	 *
	 * <p>외부 근거는 {@code reference} 가 {@code null} 이고 증적이 채워진다.
	 * 내부 근거는 그 반대다 — 둘을 한 응답에서 섞어도 프런트가 {@code type} 으로 구분한다
	 * ({@code FR-AI-018}).
	 */
	private static Source source(com.ssafy.apseogage.simulation.ai.chat.domain.AnswerSource s) {
		var ext = s.external();
		if (ext == null) {
			return new Source(s.sourceId(), s.type().name(), s.label(),
					new Reference(s.resourceType(), s.referenceId(), s.version()),
					null, null, null, null, null, null, null, null);
		}
		return new Source(s.sourceId(), s.type().name(), s.label(),
				null,
				ext.provider(), ext.dataset(),
				new Region(ext.regionCode(), ext.regionName()),
				new Period(ext.periodFrom(), ext.periodTo()),
				ext.updatedAt(), ext.retrievedAt(), ext.freshness(),
				new Navigation("EXTERNAL", ext.navigationHref(), ext.dataset()));
	}

	/** 도메인 결과를 계약 모양으로 옮긴다. */
	public static ChatAnswerResponse from(ChatAnswer answer, long elapsedMs) {
		// 지표마다 실제로 온 출처만 가리킨다 (S15P21A308-454).
		//
		// 예전에는 전체를 가리켰다. 출처가 Tool 단위로 하나뿐이던 시절의 근사였는데,
		// 이제 한 답변에 STORE·PLAN·EXTERNAL 이 함께 나오면서 "현재 현금 잔액 ·
		// 내 가게 금융 데이터 · 계획 계산 결과" 처럼 틀린 출처가 붙었다.
		// FR-AI-018 은 각 근거가 어디서 왔는지 구분할 수 있어야 한다고 요구한다.
		//
		// 귀속을 모르는 지표는 전체를 가리킨다 — 틀린 하나를 고르는 것보다 낫다.
		List<String> allSourceIds = answer.sources().stream()
				.map(com.ssafy.apseogage.simulation.ai.chat.domain.AnswerSource::sourceId)
				.toList();

		return new ChatAnswerResponse(
				answer.answer(),
				answer.status(),
				answer.metrics().stream()
						.map(m -> new Metric(m.code(), m.label(), m.value(), m.unit(),
								new Period(m.from(), m.to()),
								answer.metricSources().getOrDefault(m.code(), allSourceIds),
								answer.citedMetricCodes().contains(m.code())))
						.toList(),
				answer.sources().stream()
						.map(ChatAnswerResponse::source)
						.toList(),
				new Basis(answer.basis().twinVersion(), answer.basis().scenarioVersion()),
				answer.warnings().stream()
						.map(w -> new Warning(w.code().name(),
								w.capability() == null ? null : w.capability().name(),
								w.retryable()))
						.toList(),
				answer.limitations(),
				answer.followUpQuestions(),
				answer.notice(),
				elapsedMs,
				answer.chart() == null ? null : new Chart(answer.chart().kind(), answer.chart().months(),
						answer.chart().series().stream()
								.map(s -> new Series(s.key(), s.label(), s.values())).toList(),
						answer.chart().reserve(), answer.chart().highlight()),
				answer.actions().stream()
						.map(a -> new Action(a.type(), a.label(), new ActionPayload(a.payload().presetId(),
								a.payload().title(), a.payload().amount(), a.payload().startMonth(),
								a.payload().durationMonths(), a.payload().items().stream()
										.map(i -> new ActionPayloadItem(i.presetId(), i.title(), i.amount(),
												i.startMonth(), i.durationMonths()))
										.toList())))
						.toList(),
				links(answer),
				answer.collect() == null ? null : new Collect(answer.collect().tool(), answer.collect().title(),
						answer.collect().presetId(), answer.collect().amount(), answer.collect().startMonth(),
						answer.collect().durationMonths(), answer.collect().missing(), answer.collect().items().stream()
								.map(i -> new CollectItem(i.title(), i.presetId(), i.amount(), i.startMonth(),
										i.durationMonths(), i.missing()))
								.toList()));
	}

	/**
	 * 계획 결과가 근거로 쓰였으면 그 결과 화면으로 가는 링크 (Spec 2026-09-26 C3).
	 *
	 * <p>근거 출처에 계획 결과가 있다는 것은 이 답변이 그 결과를 근거로 만들어졌다는 뜻이다
	 * ({@code ChatMetricAssembler} 는 결과를 찾았을 때만 출처로 남긴다). 답변이 폐기돼도
	 * 수치는 화면에 남으므로 링크도 남긴다 — 사장님이 원본에서 확인할 길이다.
	 */
	private static List<Link> links(ChatAnswer answer) {
		return answer.sources().stream()
				.filter(s -> "SIMULATION_RESULT".equals(s.resourceType())
						&& s.referenceId() != null && !s.referenceId().isBlank())
				.map(s -> new Link("RESULT", s.referenceId(), RESULT_LINK_LABEL))
				.distinct()
				.toList();
	}
}
