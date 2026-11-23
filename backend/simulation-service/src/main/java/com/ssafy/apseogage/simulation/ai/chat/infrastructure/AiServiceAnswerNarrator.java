package com.ssafy.apseogage.simulation.ai.chat.infrastructure;

import com.ssafy.apseogage.simulation.ai.chat.application.AnswerNarrator;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatSafeContext;
import com.ssafy.apseogage.simulation.ai.summary.domain.GeneratedSummary;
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
 * AI Service 의 {@code AI-I02}(문장 생성)를 챗봇 용도로 부른다.
 *
 * <p>{@code purpose} 가 {@code CHAT_ANSWER} 이고 {@code question} 을 함께 보낸다 —
 * 진단 요약({@code DIAGNOSTICS_SUMMARY})과 달리 답할 대상이 질문이다.
 *
 * <h2>보내지 않는 것</h2>
 *
 * <ul>
 *   <li><b>맥락({@code history})</b> — 이전 턴의 숫자가 재인용되면 그 숫자는 이번
 *       {@code metrics} 에 없어서 답변 전체가 폐기된다 (Spec 설계 8)
 *   <li><b>원문 거래·계좌번호</b> — {@link ChatSafeContext} 에 담을 자리가 없다
 *       ({@code NFR-034}, {@code FR-AI-019})
 * </ul>
 */
@Component
@ConditionalOnExpression("!'${apseogage.ai.base-url:}'.isBlank()")
public class AiServiceAnswerNarrator implements AnswerNarrator {

	private static final Logger log = LoggerFactory.getLogger(AiServiceAnswerNarrator.class);

	/** {@code AI-11} 40초 예산 안의 LLM 단계 상한 (API 공통규약 §13.5). */
	private static final Duration TIMEOUT = Duration.ofSeconds(20);

	/**
	 * 재생성 읽기 상한.
	 *
	 * <p>계약은 "답변 생성(LLM 2차, <b>자기검증 재생성 포함</b>) 25초"다 (`AI-11` §3).
	 * 1차와 같은 20초를 두 번 쓰면 그 안에 들어갈 수 없다. 재생성은 이미 만든 문장의
	 * 숫자를 고치는 일이라 1차보다 짧아도 된다.
	 */
	private static final Duration RETRY_TIMEOUT = Duration.ofSeconds(10);

	private static final String PURPOSE = "CHAT_ANSWER";

	private final RestClient restClient;
	private final RestClient retryClient;
	private final String baseUrl;

	public AiServiceAnswerNarrator(@Value("${apseogage.ai.base-url}") String baseUrl) {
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
	public GeneratedSummary narrate(ChatSafeContext context) {
		Response body;
		try {
			// 재생성은 짧은 상한을 쓴다 — 계약의 생성 단계 25초 안에 1차와 함께 들어가야 한다.
			body = (context.isRetry() ? retryClient : restClient).post()
					.uri(baseUrl + "/internal/ai/narratives")
					.contentType(MediaType.APPLICATION_JSON)
					.header(RequestIdFilter.HEADER, currentRequestId())
					.header("X-Internal-Caller", "simulation")
					.body(request(context))
					.retrieve()
					.body(Response.class);
		} catch (RuntimeException e) {
			// 응답 본문을 메시지에 담지 않는다 — 프롬프트가 되돌아올 수 있다 (NFR-034).
			throw new NarrationException(
					"문장 생성 호출 실패: " + e.getClass().getSimpleName(), e);
		}

		if (body == null) {
			throw new NarrationException("문장 생성 응답이 비어 있다");
		}

		log.debug("답변 문장 수신. body={} followUps={} retry={}",
				body.body() == null ? 0 : body.body().size(),
				body.followUpQuestions() == null ? 0 : body.followUpQuestions().size(),
				context.isRetry());

		return new GeneratedSummary(
				body.headline(), body.body(), body.limitations(), body.followUpQuestions());
	}

	/**
	 * {@code AI-I02} 요청 본문.
	 *
	 * <p>재생성이면 질문에 <b>어긋난 지표 코드</b>를 덧붙인다. 값은 넣지 않는다 —
	 * 값을 주면 모델이 그것을 문장에 박아 통과시키므로 검증이 무의미해진다 (Spec 설계 6).
	 */
	private static Map<String, Object> request(ChatSafeContext context) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("purpose", PURPOSE);
		body.put("question", question(context));
		body.put("priorQuestions", context.priorQuestions());
		body.put("metrics", context.metrics().stream()
				.map(AiServiceAnswerNarrator::metric)
				.toList());
		// 확정 시점. 이것을 보내지 않으면 모델이 날짜를 말할 방법이 없다
		// (S15P21A308-454). 값이 null 인 시점도 보낸다 — "발생하지 않는다" 와
		// "조회하지 않았다" 는 다르고, 전자는 답변에 쓸 수 있는 사실이다.
		body.put("timepoints", context.timepoints().stream()
				.map(AiServiceAnswerNarrator::timepoint)
				.toList());
		body.put("sources", context.sources());
		return body;
	}

	private static String question(ChatSafeContext context) {
		if (!context.isRetry()) {
			return context.question();
		}
		return context.question()
				+ "\n\n[다시 작성] 앞선 답변에서 다음 지표의 값이 확정 수치와 달랐다: "
				+ String.join(", ", context.mismatched())
				+ ". 확정 수치의 값을 그대로 옮겨 적어라.";
	}

	private static Map<String, Object> metric(SummaryMetric m) {
		return Map.of(
				"code", m.code(),
				"label", m.label(),
				"value", m.value(),
				"unit", m.unit().name(),
				"period", Map.of("from", m.from().toString(), "to", m.to().toString()));
	}

	private static Map<String, Object> timepoint(SummaryTimepoint t) {
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("code", t.code());
		out.put("label", t.label());
		// null 을 그대로 보낸다. 프롬프트가 "해당 없음" 으로 옮긴다.
		out.put("date", t.date() == null ? null : t.date().toString());
		return out;
	}

	private static String currentRequestId() {
		String id = MDC.get(RequestIdFilter.MDC_KEY);
		return id == null ? "" : id;
	}

	/** {@code AI-I02} 응답. */
	private record Response(
			String headline,
			List<String> body,
			List<String> limitations,
			List<String> followUpQuestions) {
	}
}
