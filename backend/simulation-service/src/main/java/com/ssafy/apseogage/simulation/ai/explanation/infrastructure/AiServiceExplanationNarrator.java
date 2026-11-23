package com.ssafy.apseogage.simulation.ai.explanation.infrastructure;

import com.ssafy.apseogage.simulation.ai.explanation.application.ExplanationNarrator;
import com.ssafy.apseogage.simulation.ai.explanation.application.GeneratedExplanation;
import com.ssafy.apseogage.simulation.ai.explanation.domain.CauseContribution;
import com.ssafy.apseogage.simulation.ai.explanation.domain.ExplanationSafeContext;
import com.ssafy.apseogage.simulation.ai.summary.application.SummaryGenerationException;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryTimepoint;
import com.ssafy.apseogage.simulation.common.web.RequestIdFilter;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * AI Service 의 {@code AI-I02}(문장 생성)를 결과 설명 용도로 부른다.
 *
 * <p>{@code purpose} 가 {@code RESULT_EXPLANATION} 이다. 진단 요약·챗봇과 다른 점은
 * 응답에서 <b>이름 붙은 문단</b>({@code sections})을 읽는다는 것이다 —
 * {@code AI-06} 은 {@code when}·{@code howMuch}·{@code whatIf} 를 각각 요구한다.
 *
 * <p><b>{@code @ConditionalOnExpression} 을 쓰는 이유.</b> {@code @ConditionalOnProperty}
 * 는 빈 문자열도 "설정됨"으로 본다. 주소가 비어 있는데 빈이 만들어지면 매 요청이
 * 연결 실패로 끝난다. 미연동은 조용한 {@code UNAVAILABLE} 이어야 한다 ({@code FR-AI-013}).
 * 이 키가 {@code application.yml} 에 선언돼 있는지는 {@code AiServiceWiringTest} 가 지킨다.
 *
 * <h2>보내지 않는 것</h2>
 *
 * <ul>
 *   <li><b>원문 거래·계좌번호</b> — {@link ExplanationSafeContext} 에 담을 자리가 없다
 *       ({@code NFR-034}, {@code FR-AI-019})
 *   <li><b>내부 PK</b> — 지표 코드와 값만 보낸다
 * </ul>
 */
@Component
@ConditionalOnExpression("!'${apseogage.ai.base-url:}'.isBlank()")
public class AiServiceExplanationNarrator implements ExplanationNarrator {

	private static final Logger log =
			LoggerFactory.getLogger(AiServiceExplanationNarrator.class);

	/** 동기 조회다. 챗봇(20초)보다 짧게 잡는다 — 결과 화면은 이미 떠 있다. */
	private static final Duration TIMEOUT = Duration.ofSeconds(15);

	/**
	 * 재생성 읽기 상한.
	 *
	 * <p>재생성은 이미 만든 문장의 숫자를 고치는 일이라 1차보다 짧아도 된다. 같은 15초를
	 * 두 번 쓰면 최악 34초가 되어 결과 화면이 지나치게 오래 멈춘다.
	 */
	private static final Duration RETRY_TIMEOUT = Duration.ofSeconds(8);

	private static final String PURPOSE = "RESULT_EXPLANATION";

	private final RestClient restClient;
	private final RestClient retryClient;
	private final String baseUrl;

	public AiServiceExplanationNarrator(@Value("${apseogage.ai.base-url}") String baseUrl) {
		this.baseUrl = baseUrl;
		this.restClient = client(TIMEOUT);
		this.retryClient = client(RETRY_TIMEOUT);
	}

	private static RestClient client(Duration readTimeout) {
		SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(Duration.ofSeconds(2));
		factory.setReadTimeout(readTimeout);
		return RestClient.builder().requestFactory(factory).build();
	}

	@Override
	public GeneratedExplanation narrate(ExplanationSafeContext safe) {
		Response body;
		try {
			// 재생성은 짧은 상한을 쓴다 — 결과 화면이 두 배로 멈추지 않게 한다.
			body = (safe.isRetry() ? retryClient : restClient).post()
					.uri(baseUrl + "/internal/ai/narratives")
					.contentType(MediaType.APPLICATION_JSON)
					.header(RequestIdFilter.HEADER, currentRequestId())
					.header("X-Internal-Caller", "simulation")
					.body(request(safe))
					.retrieve()
					.body(Response.class);
		} catch (RuntimeException e) {
			// 응답 본문을 메시지에 담지 않는다 — 프롬프트가 되돌아올 수 있다 (NFR-034).
			throw new SummaryGenerationException(
					"결과 설명 생성 호출 실패: " + e.getClass().getSimpleName(), e);
		}

		if (body == null) {
			throw new SummaryGenerationException("결과 설명 응답이 비어 있다");
		}

		Map<String, String> sections =
				body.sections() == null ? Map.of() : body.sections();

		log.debug("결과 설명 문장 수신. sections={} limitations={}",
				sections.keySet(),
				body.limitations() == null ? 0 : body.limitations().size());

		return new GeneratedExplanation(
				sections.get("when"),
				sections.get("howMuch"),
				sections.get("whatIf"),
				body.limitations());
	}

	/** {@code AI-I02} 요청 본문. */
	private static Map<String, Object> request(ExplanationSafeContext safe) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("purpose", PURPOSE);
		body.put("question", instruction(safe));
		body.put("metrics", safe.metrics().stream()
				.map(AiServiceExplanationNarrator::metric)
				.toList());
		body.put("sources", List.of("PLAN"));
		return body;
	}

	/**
	 * 무엇을 쓸지 알려준다.
	 *
	 * <p>확정 <b>시점</b>을 여기 싣는다. {@code metrics} 는 금액·비율만 담는 구조라
	 * 날짜를 실을 자리가 없는데, "언제 부족해지는가"가 이 설명의 절반이다. 날짜를 주지
	 * 않으면 모델이 지어내고, 지어낸 날짜는 교차검증에서 걸려 설명 전체가 폐기된다.
	 *
	 * <p>시점이 {@code null} 이면 <b>없다고 명시한다.</b> 빼버리면 모델이 "언급이
	 * 없으니 추측해도 되겠다"로 읽는다 — 자금 부족이 없는 결과가 가장 흔한데
	 * 거기서 날짜를 지어내면 매번 폐기된다.
	 *
	 * <p>원인이 비어 있으면 <b>원인을 말하지 말라고 지시한다</b> ({@code OQ-032}).
	 * 근거 없는 원인은 교차검증으로도 잡히지 않는다 — 숫자가 없는 문장이기 때문이다.
	 */
	static String instruction(ExplanationSafeContext safe) {
		StringBuilder sb = new StringBuilder();
		sb.append("저장된 시뮬레이션 결과를 설명하라. 위험 판정은 ")
				.append(safe.riskVerdict())
				.append(" 이다.\n");

		// 날짜가 있는 시점만 싣는다. "없음" 을 줄마다 적어 주면 모델이 그 목록을 그대로
		// 옮겨 "자금 부족 시작은 없음, 자금 부족 회복은 없음…" 을 썼다
		// (Spec 2026-09-26-ai-answer-polish 3). 없는 일은 아래에서 한 줄로 묶어 알린다 —
		// 아예 빼면 모델이 "언급이 없으니 추측해도 된다" 로 읽는다.
		sb.append("\n[확정 시점]\n");
		for (SummaryTimepoint t : safe.timepoints()) {
			if (t.date() != null) {
				sb.append("- ").append(t.label()).append(": ").append(t.date()).append('\n');
			}
		}
		boolean gap = present(safe, "FIRST_CASH_GAP_AT");
		boolean breach = present(safe, "FIRST_RESERVE_BREACH_AT");
		if (!gap && !breach) {
			sb.append("- 계산 기간 내내 잔액이 모자라거나 최소 유지 잔액 아래로 내려가는 날이 없다.\n");
		} else if (!gap) {
			sb.append("- 잔액이 모자라는 날은 없다. 최소 유지 잔액 아래로만 내려간다.\n");
		}
		if (gap && !present(safe, "CASH_GAP_RECOVERY_AT")) {
			sb.append("- 모자란 잔액은 계산 기간 안에 다시 채워지지 않는다.\n");
		}
		if (breach && !present(safe, "RESERVE_RECOVERY_AT")) {
			sb.append("- 최소 유지 잔액은 계산 기간 안에 되찾지 못한다.\n");
		}

		if (safe.causes().isEmpty()) {
			sb.append("\n[원인] 제공되지 않는다. 원인을 추측하거나 언급하지 마라.\n");
		} else {
			sb.append("\n[원인]\n");
			for (CauseContribution c : safe.causes()) {
				sb.append("- ").append(c.label())
						.append(": ").append(c.impactAmount()).append("원\n");
			}
		}

		if (safe.suggestion() == null) {
			sb.append("\n[개선안] 제공되지 않는다. sections.whatIf 를 빈 문자열로 두어라.\n");
		} else {
			// Engine 이 저장한 후보를 그대로 옮긴 것이다 (BR-013). 바꿀 것은 문구 그대로,
			// 금액은 확정 수치에 실린 값이라 둘 다 인용해도 교차검증을 통과한다.
			sb.append("\n[개선안]\n")
					.append("- 바꿀 것: ").append(safe.suggestion().change()).append('\n')
					.append("- 적용 시 월별 최저 잔액: ")
					.append(safe.suggestion().improvedMinimumBalance()).append("원\n");
		}

		sb.append("""

				[작성 규칙]
				- 말투: 사장님께 말하듯 "~예요/~어요" 로 짧게 쓴다. 필드 이름을 나열하지 않는다.
				- sections.when: 한두 문장. 위 확정 시점만 인용하고, 날짜는 "10월 12일" 처럼
				  월·일로 쓴다. 가장 빠듯한 날을 먼저 말한다.
				  **날짜가 있는 시점은 하나도 빠뜨리지 마라.** 잔액이 모자라는 것과 최소 유지
				  잔액 아래로 내려가는 것은 다른 일이다 — 시작한 날과 다시 채워지는(되찾는) 날을
				  한 문장으로 자연스럽게 잇는다.
				  일어나지 않는 일은 한 문장으로만 말한다
				  (예: "기간 내내 최소 유지 잔액 아래로 내려가지 않아요.").
				  "자금 부족 시작은 없음, 자금 부족 회복은 없음" 처럼 항목을 하나씩 나열하지 마라.
				- sections.howMuch: 한두 문장. 돈이 얼마나 빠듯한지. 위 확정 수치만 인용한다.
				  **부족액 하나만 쓰지 마라.** 최저 잔액과 안전마진을 함께 인용해 얼마나 가까이
				  갔는지 보여라 (예: "가장 적을 때도 ○원이 남아 최소 유지 잔액보다 ○원 여유가
				  있어요."). 최대 부족액이 0원이면 부족액 숫자는 쓰지 않아도 된다.
				  안전마진이 음수면 부호를 붙인 값 그대로 쓴다.
				- sections.whatIf: 위 [개선안] 이 있으면 그것만 인용해 한 문장으로 쓴다.
				  제공되지 않았으면 빈 문자열로 둔다. 다른 개선안을 지어내지 마라.
				- 확정 수치·시점에 없는 숫자와 날짜를 만들지 마라. 하나라도 있으면 전부 폐기된다.
				- 앞으로의 전망을 예측하지 마라.
				""");

		if (safe.isRetry()) {
			// 어긋난 지표의 **코드만** 싣는다. 값을 보내면 모델이 그대로 박아 넣어
			// 검증이 "맞는지"가 아니라 "지시를 따랐는지"를 보는 것이 된다.
			sb.append("\n[다시 작성] 앞선 설명에서 다음 지표의 값이 확정 수치와 달랐다: ")
					.append(String.join(", ", safe.mismatched()))
					.append(". 확정 수치의 값을 그대로 옮겨 적어라.\n");
		}

		return sb.toString();
	}

	/** 그 시점에 날짜가 있는가 — 그 일이 계산 기간 안에 일어나는가. */
	private static boolean present(ExplanationSafeContext safe, String code) {
		return safe.timepoints().stream()
				.anyMatch(t -> t.code().equals(code) && t.date() != null);
	}

	private static Map<String, Object> metric(SummaryMetric m) {
		return Map.of(
				"code", m.code(),
				"label", m.label(),
				"value", m.value(),
				"unit", m.unit().name(),
				"period", Map.of("from", m.from().toString(), "to", m.to().toString()));
	}

	private static String currentRequestId() {
		String id = MDC.get(RequestIdFilter.MDC_KEY);
		return id == null ? "" : id;
	}

	/** {@code AI-I02} 응답. {@code sections} 는 이 purpose 에서만 쓴다. */
	private record Response(
			String headline,
			List<String> body,
			List<String> limitations,
			List<String> followUpQuestions,
			Map<String, String> sections) {
	}
}
