package com.ssafy.apseogage.simulation.ai.chat.infrastructure;

import com.ssafy.apseogage.simulation.ai.chat.application.AnswerPlanner;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatIntent;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatQuestion;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCallRequest;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.common.web.RequestIdFilter;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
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
 * AI Service 의 {@code AI-I01}(Tool 선택 제안)을 부른다.
 *
 * <p><b>Allowlist 를 요청마다 보낸다.</b> AI Service 는 Tool 목록을 갖지 않는다 —
 * 갖고 있으면 Allowlist 가 두 곳에 생기고 어긋난다. 정본은 {@link ToolCode} enum 이다.
 *
 * <p>{@code apseogage.ai.base-url} 이 비어 있으면 이 빈을 만들지 않는다. 그러면
 * 오케스트레이션이 {@code UNAVAILABLE} 로 답한다 — 주소 없이 등록하면 매 요청이
 * 연결 실패에 시간을 소모한다.
 */
@Component
@ConditionalOnExpression("!'${apseogage.ai.base-url:}'.isBlank()")
public class AiServiceAnswerPlanner implements AnswerPlanner {

	private static final Logger log = LoggerFactory.getLogger(AiServiceAnswerPlanner.class);

	/** {@code AI-11} 40초 예산 안의 Tool 선택 단계 상한 (계약 §3). */
	private static final Duration TIMEOUT = Duration.ofSeconds(8);

	/** 기준일은 KST 다. 서버 기본 시간대에 의존하면 환경마다 하루가 어긋난다. */
	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	private final RestClient restClient;
	private final String baseUrl;

	public AiServiceAnswerPlanner(@Value("${apseogage.ai.base-url}") String baseUrl) {
		this.baseUrl = baseUrl;

		SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
		// 연결은 짧게. 컨테이너가 없으면 8초를 기다릴 이유가 없다.
		factory.setConnectTimeout(Duration.ofSeconds(2));
		factory.setReadTimeout(TIMEOUT);
		this.restClient = RestClient.builder().requestFactory(factory).build();
	}

	@Override
	public Plan plan(ChatQuestion question, List<ToolCode> availableTools) {
		if (availableTools.isEmpty()) {
			// 부를 Tool 이 없으면 물어볼 것도 없다. 계약이 availableTools 를 필수로 요구한다.
			throw new PlanningException("호출 가능한 Tool 이 없다");
		}

		Response body;
		try {
			body = restClient.post()
					.uri(baseUrl + "/internal/ai/tool-plans")
					.contentType(MediaType.APPLICATION_JSON)
					// 호출 체인 전체에서 같은 requestId 를 쓴다 (API 공통규약 §13.8).
					.header(RequestIdFilter.HEADER, currentRequestId())
					.header("X-Internal-Caller", "simulation")
					.body(request(question, availableTools))
					.retrieve()
					.body(Response.class);
		} catch (RuntimeException e) {
			// 응답 본문을 메시지에 담지 않는다 — 프롬프트가 되돌아올 수 있다 (NFR-034).
			throw new PlanningException(
					"Tool 계획 호출 실패: " + e.getClass().getSimpleName(), e);
		}

		if (body == null) {
			throw new PlanningException("Tool 계획 응답이 비어 있다");
		}

		List<ToolCallRequest> calls = toRequests(body.toolCalls());

		// outOfScope 와 intent 를 함께 받는다. 둘 중 하나라도 범위 밖이라고 하면
		// 범위 밖이다 — AI Service 가 아직 intent 를 보내지 않는 배포에서도
		// 기존 거절이 유지된다 (S15P21A308-453).
		ChatIntent intent = body.outOfScope()
				? ChatIntent.OUT_OF_SCOPE
				: ChatIntent.parse(body.intent());

		log.debug("Tool 계획 수신. 제안={} 채택={} intent={}",
				body.toolCalls() == null ? 0 : body.toolCalls().size(), calls.size(), intent);

		return new Plan(calls, body.answerableWithoutTools(), intent);
	}

	/**
	 * {@code AI-I01} 요청 본문.
	 *
	 * <p>맥락({@code history})은 여기에만 넘긴다. 문장 생성에는 넘기지 않는다 —
	 * 이전 턴의 숫자가 재인용되면 답변 전체가 폐기된다 (Spec 설계 8).
	 */
	private static Map<String, Object> request(ChatQuestion question, List<ToolCode> tools) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("question", question.content());
		// 기준일을 반드시 보낸다. 모델은 오늘이 언제인지 모르므로 이 값이 없으면
		// 학습 시점의 연도를 찍는다 — "지난 3개월" 이 3년 전 기간이 되고, 조회는
		// 성공하고 데이터만 비어 답할 수 있는 질문에 "데이터가 없다" 고 답한다.
		body.put("asOf", LocalDate.now(KST).toString());
		body.put("history", question.history().stream()
				.map(turn -> Map.of("role", turn.role().name(), "content", turn.content()))
				.toList());
		body.put("availableTools", tools.stream().map(AiServiceAnswerPlanner::tool).toList());
		return body;
	}

	private static Map<String, Object> tool(ToolCode code) {
		return Map.of(
				"code", code.name(),
				"description", code.description(),
				"parameters", code.parameters().stream()
						.map(p -> Map.of(
								"name", p.name(),
								"type", "string",
								"required", p.required()))
						.toList());
	}

	/**
	 * 제안을 Tool 호출 요청으로 옮긴다.
	 *
	 * <p><b>모르는 Tool 이름은 버린다.</b> {@code ToolCode.resolve} 는 예외를 던지므로
	 * 여기서 잡는다 — AI 가 이름 하나를 틀렸다고 질문 전체를 실패시킬 이유가 없다.
	 * 나머지 Tool 로 답할 수 있으면 답한다 ({@code FR-AI-017}, {@code FR-AI-018}).
	 *
	 * <p>범위 파라미터({@code businessId} 등)는 여기서 걷어내지 않는다 —
	 * {@code OwnershipGuard} 가 감사 로그를 남기며 버린다. 조용히 지우면 AI 가
	 * 그것을 계속 보내는 사실을 알 수 없다.
	 */
	private static List<ToolCallRequest> toRequests(List<Suggestion> suggestions) {
		if (suggestions == null) {
			return List.of();
		}

		List<ToolCallRequest> out = new ArrayList<>();
		for (Suggestion suggestion : suggestions) {
			ToolCode code;
			try {
				code = ToolCode.resolve(suggestion.code());
			} catch (RuntimeException e) {
				log.debug("모르는 Tool 이름을 제안했다. 버린다");
				continue;
			}
			out.add(ToolCallRequest.of(code, parameters(suggestion.parameters())));
		}
		return List.copyOf(out);
	}

	/**
	 * {@code [{name, value}]} → {@code Map}.
	 *
	 * <p>계약이 객체가 아니라 배열로 정한 이유는 구조화 출력의 {@code strict} 모드가
	 * 자유 형태 객체를 표현할 수 없기 때문이다 — 모든 객체에
	 * {@code additionalProperties: false} 와 명시된 {@code properties} 가 강제된다.
	 */
	private static Map<String, String> parameters(List<NameValue> parameters) {
		if (parameters == null) {
			return Map.of();
		}
		Map<String, String> out = new LinkedHashMap<>();
		for (NameValue parameter : parameters) {
			if (parameter.name() != null && parameter.value() != null) {
				out.put(parameter.name(), parameter.value());
			}
		}
		return out;
	}

	private static String currentRequestId() {
		String id = MDC.get(RequestIdFilter.MDC_KEY);
		return id == null ? "" : id;
	}

	/** {@code AI-I01} 응답. */
	private record Response(
			List<Suggestion> toolCalls,
			boolean answerableWithoutTools,
			boolean outOfScope,
			/** 답변의 종류. 모르는 값·누락은 {@code DATA} 로 떨어진다. */
			String intent) {
	}

	private record Suggestion(String code, List<NameValue> parameters, String reason) {
	}

	private record NameValue(String name, String value) {
	}
}
