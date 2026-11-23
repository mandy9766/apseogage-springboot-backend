package com.ssafy.apseogage.simulation.ai.chat.infrastructure;

import com.ssafy.apseogage.simulation.ai.chat.application.AnswerNarrator;
import com.ssafy.apseogage.simulation.ai.chat.application.ConversationalNarrator;
import com.ssafy.apseogage.simulation.ai.chat.domain.ConversationalContext;
import com.ssafy.apseogage.simulation.ai.summary.domain.GeneratedSummary;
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
 * 인사·능력 안내의 문장을 {@code AI-I02} 로 만든다 ({@code S15P21A308-453}).
 *
 * <h2>보내지 않는 것</h2>
 *
 * <ul>
 *   <li><b>{@code metrics}</b> — 담을 자리가 없다. 인용할 수치가 없으므로 모델이
 *       숫자를 쓰면 지어낸 것이고, 호출자의 가드가 폐기한다
 *   <li><b>원문 거래·계좌번호</b> — {@link ConversationalContext} 에 자리가 없다
 *       ({@code NFR-034}, {@code FR-AI-019})
 * </ul>
 *
 * <p><b>짧은 상한을 쓴다.</b> 조회가 없어 만들 문장도 짧고, 무엇보다 이 호출이
 * 실패해도 호출자가 템플릿으로 답한다 — 오래 기다릴 이유가 없다.
 */
@Component
@ConditionalOnExpression("!'${apseogage.ai.base-url:}'.isBlank()")
public class AiServiceConversationalNarrator implements ConversationalNarrator {

	private static final Logger log =
			LoggerFactory.getLogger(AiServiceConversationalNarrator.class);

	/** 조회가 없고 폴백이 있으므로 데이터 답변(20초)보다 짧게 잡는다. */
	private static final Duration TIMEOUT = Duration.ofSeconds(8);

	private final RestClient restClient;
	private final String baseUrl;

	public AiServiceConversationalNarrator(@Value("${apseogage.ai.base-url}") String baseUrl) {
		this.baseUrl = baseUrl;
		SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(Duration.ofSeconds(2));
		factory.setReadTimeout(TIMEOUT);
		this.restClient = RestClient.builder().requestFactory(factory).build();
	}

	@Override
	public GeneratedSummary narrate(ConversationalContext context) {
		Response body;
		try {
			body = restClient.post()
					.uri(baseUrl + "/internal/ai/narratives")
					.contentType(MediaType.APPLICATION_JSON)
					.header(RequestIdFilter.HEADER, currentRequestId())
					.header("X-Internal-Caller", "simulation")
					.body(request(context))
					.retrieve()
					.body(Response.class);
		} catch (RuntimeException e) {
			// 응답 본문을 메시지에 담지 않는다 — 프롬프트가 되돌아올 수 있다 (NFR-034).
			throw new AnswerNarrator.NarrationException(
					"대화 문장 생성 호출 실패: " + e.getClass().getSimpleName(), e);
		}

		if (body == null) {
			throw new AnswerNarrator.NarrationException("대화 문장 생성 응답이 비어 있다");
		}

		log.debug("대화 문장 수신. purpose={} body={} followUps={}",
				context.purpose(),
				body.body() == null ? 0 : body.body().size(),
				body.followUpQuestions() == null ? 0 : body.followUpQuestions().size());

		// limitations 는 요구하지 않는다 — 인용한 자료가 없으니 자료의 한계도 없다.
		return new GeneratedSummary(
				body.headline(), body.body(), List.of(), body.followUpQuestions());
	}

	private static Map<String, Object> request(ConversationalContext context) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("purpose", context.purpose());
		// 종류까지 보낸다. purpose 두 개로는 작별과 불만을 구분할 수 없다
		// (S15P21A308-454).
		body.put("intent", context.intent().name());
		body.put("question", context.question());
		// 무엇을 말할지는 서버가 정한다. 모델은 문장만 만든다.
		body.put("answerable", context.answerable());
		body.put("unavailable", context.unavailable());
		body.put("suggestedQuestions", context.suggested());
		return body;
	}

	private static String currentRequestId() {
		String id = MDC.get(RequestIdFilter.MDC_KEY);
		return id == null ? "" : id;
	}

	/** {@code AI-I02} 응답. */
	private record Response(
			String headline,
			List<String> body,
			List<String> followUpQuestions) {
	}
}
