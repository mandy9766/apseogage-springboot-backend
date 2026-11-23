package com.ssafy.apseogage.simulation.ai.plannarration.infrastructure;

import com.ssafy.apseogage.simulation.ai.plannarration.application.PlanNarrator;
import com.ssafy.apseogage.simulation.ai.plannarration.domain.PlanFacts;
import com.ssafy.apseogage.simulation.ai.plannarration.domain.PlanSafeContext;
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
 * AI Service 의 {@code AI-I02}(문장 생성)를 추천안 설명 용도로 부른다 ({@code AI-005}).
 *
 * <p>{@code purpose} 가 {@code PLAN_TRADEOFF} 다. 응답에서 {@code sections.tradeOff} 와
 * 최상위 {@code actions} 를 읽는다.
 *
 * <p><b>읽기 상한이 조회 경로보다 길다.</b> 이 호출은 사용자가 화면 앞에서 기다리는 자리가
 * 아니라 탐색 워커 안이다. 결과는 이미 저장됐고 설명만 덧붙이는 중이므로, 짧게 끊어 자주
 * 실패하는 것보다 한 번에 받는 편이 낫다.
 *
 * <p><b>{@code @ConditionalOnExpression} 을 쓰는 이유.</b> {@code @ConditionalOnProperty} 는
 * 빈 문자열도 "설정됨"으로 본다. 주소가 비어 있는데 빈이 만들어지면 탐색마다 연결 실패가
 * 쌓인다. 미연동은 조용한 미제공이어야 한다 ({@code FR-AI-013}).
 *
 * <h2>보내지 않는 것</h2>
 *
 * <ul>
 *   <li><b>원문 거래·계좌번호</b> — {@link PlanSafeContext} 에 담을 자리가 없다
 *   <li><b>내부 PK</b> — 지표 코드·값과 카드 제목만 보낸다
 *   <li><b>추가 금융비용·일정 지연·신규 부채</b> — 항상 0 인 미측정값이다. 주면 모델이
 *       "추가 비용 없이"라고 쓰고 교차검증은 0 과 0 이 같으니 통과시킨다
 * </ul>
 */
@Component
@ConditionalOnExpression("!'${apseogage.ai.base-url:}'.isBlank()")
public class AiServicePlanNarrator implements PlanNarrator {

	private static final Logger log = LoggerFactory.getLogger(AiServicePlanNarrator.class);

	/** 사용자가 기다리는 조회가 아니라 워커 안이다. 조회 경로(15초)보다 길게 잡는다. */
	private static final Duration TIMEOUT = Duration.ofSeconds(20);

	private static final String PURPOSE = "PLAN_TRADEOFF";

	private final RestClient restClient;
	private final String baseUrl;

	public AiServicePlanNarrator(@Value("${apseogage.ai.base-url}") String baseUrl) {
		this.baseUrl = baseUrl;
		SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(Duration.ofSeconds(2));
		factory.setReadTimeout(TIMEOUT);
		this.restClient = RestClient.builder().requestFactory(factory).build();
	}

	@Override
	public Draft narrate(PlanSafeContext safe) {
		Response body;
		try {
			body = restClient.post()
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
					"추천안 설명 생성 호출 실패: " + e.getClass().getSimpleName(), e);
		}

		if (body == null) {
			throw new SummaryGenerationException("추천안 설명 응답이 비어 있다");
		}

		Map<String, String> sections = body.sections() == null ? Map.of() : body.sections();
		List<String> actions = body.actions() == null ? List.of() : body.actions();
		log.debug("추천안 설명 문장 수신. actions={}", actions.size());

		return new Draft(sections.get("tradeOff"), actions);
	}

	/** {@code AI-I02} 요청 본문. */
	private static Map<String, Object> request(PlanSafeContext safe) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("purpose", PURPOSE);
		body.put("question", instruction(safe));
		body.put("metrics", safe.metrics().stream()
				.map(AiServicePlanNarrator::metric)
				.toList());
		body.put("sources", List.of("PLAN"));
		return body;
	}

	/**
	 * 무엇을 쓸지 알려준다.
	 *
	 * <p>바꾸는 것과 그대로 두는 것을 <b>둘 다</b> 싣는다. 바뀐 것만 주면 모델이 "다른
	 * 계획은 어떻게 되는가"를 추측해서 채운다 — 잠금 카드를 건드린다고 쓰면
	 * {@code FR-AI-006} 위반이고, 숫자가 없는 문장이라 교차검증도 잡지 못한다.
	 *
	 * <p>확정 <b>시점</b>도 여기 싣는다. {@code metrics} 는 금액·비율만 담는 구조라 날짜를
	 * 실을 자리가 없다. {@code null} 이면 <b>없다고 명시한다</b> — 빼면 모델이 "언급이
	 * 없으니 추측해도 되겠다"로 읽는다.
	 */
	private static String instruction(PlanSafeContext safe) {
		PlanFacts plan = safe.plan();
		StringBuilder sb = new StringBuilder();
		sb.append("자동 배치 탐색이 찾은 추천안 하나를 설명하라. 관점은 ")
				.append("KEEP_RESERVE".equals(plan.perspective())
						? "지키기형(최소 유지 잔액을 지키는 것을 우선한다)"
						: "최고 매출형(매출 기회를 우선한다)")
				.append(" 이다.\n");

		sb.append("\n[바꾸는 것]\n");
		for (String change : plan.changes()) {
			sb.append("- ").append(change).append('\n');
		}

		if (plan.kept().isEmpty()) {
			sb.append("\n[그대로 두는 것] 없다.\n");
		} else {
			sb.append("\n[그대로 두는 것 — 건드린다고 쓰지 마라]\n");
			for (String kept : plan.kept()) {
				sb.append("- ").append(kept).append('\n');
			}
		}

		sb.append("\n[확정 시점]\n");
		for (SummaryTimepoint t : safe.timepoints()) {
			sb.append("- ").append(t.label()).append(": ")
					.append(t.date() == null ? "없음" : t.date().toString())
					.append('\n');
		}

		sb.append("""

				[작성 규칙]
				- sections.tradeOff: 이 추천안에서 감수해야 하는 점 한 문장. 바꾸는 것 때문에
				  무엇이 늦어지거나 미뤄지는지를 적는다.
				- actions: 사용자가 실제로 해야 할 일. 1~3개. 각각 한 줄이다.
				- 확정 수치·시점에 없는 숫자와 날짜를 만들지 마라. 하나라도 있으면 전부 폐기된다.
				- 추가 금융비용·일정 지연 일수·신규 부채는 제공되지 않았다. 언급하지 마라.
				- 이 안이 최적이라거나 유일한 방법이라고 쓰지 마라. 선택은 사용자가 한다.
				- 금융상품(대출·적금·보험·카드)을 권유하지 마라.
				- 이미 실행했거나 이체를 마쳤다고 쓰지 마라. 아직 아무것도 실행되지 않았다.
				""");

		return sb.toString();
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

	/**
	 * {@code AI-I02} 응답.
	 *
	 * <p>{@code actions} 가 {@code sections} 안이 아니라 최상위에 있는 것은 계약 그대로다 —
	 * {@code sections} 는 문단 이름 → 문장 하나의 사전이고, 거기에 배열을 넣으려면 값 타입을
	 * 풀어야 해서 {@code AI-06} 의 세 문단까지 같이 느슨해진다.
	 */
	private record Response(
			String headline,
			List<String> body,
			List<String> limitations,
			List<String> followUpQuestions,
			Map<String, String> sections,
			List<String> actions) {
	}
}
