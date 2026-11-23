package com.ssafy.apseogage.simulation.ai.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.apseogage.simulation.ai.chat.application.AnswerNarrator;
import com.ssafy.apseogage.simulation.ai.chat.application.AnswerPlanner;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatQuestion;
import com.ssafy.apseogage.simulation.ai.chat.domain.ChatSafeContext;
import com.ssafy.apseogage.simulation.ai.chat.infrastructure.AiServiceAnswerNarrator;
import com.ssafy.apseogage.simulation.ai.chat.infrastructure.AiServiceAnswerPlanner;
import com.ssafy.apseogage.simulation.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * {@code AI-I01}·{@code AI-I02} 호출 규약 (Java → Python).
 *
 * <p><b>왜 필요한가.</b> 수신 측 {@code app/api/schemas.py} 의 모델은
 * {@code extra="forbid"} 다. 필드 이름이 하나라도 어긋나면 <b>런타임 422</b> 가 나고,
 * 소비자는 그것을 {@code NarrationException}/{@code PlanningException} 으로 바꿔
 * <b>모든 답변이 조용히 {@code UNAVAILABLE}</b> 이 된다. 교차검증도 이걸 잡지 못한다 —
 * 대조할 문장 자체가 없기 때문이다.
 *
 * <p>financial 쪽 {@code AiServiceSummaryGeneratorTest} 와 같은 방식이다. 이 두 개만
 * 빠져 있었고, 그 공백이 배선 결함({@code AiServiceWiringTest} 참조)을 오래 숨겼다.
 *
 * <p><b>Docker 가 필요하지 않다.</b> JDK 내장 {@link HttpServer} 로 AI Service 를 흉내낸다.
 */
class AiServiceClientContractTest {

	private static final ObjectMapper JSON = new ObjectMapper();

	/**
	 * {@code NarrativeRequest} 가 허용하는 필드 전부 (`app/api/schemas.py`).
	 *
	 * <p>여기 없는 이름을 보내면 Python 이 {@code 422} 로 거절한다.
	 */
	private static final List<String> NARRATIVE_FIELDS =
			List.of("purpose", "question", "priorQuestions", "metrics", "timepoints",
					"coverage", "sources",
					// 대화 용도 전용 (S15P21A308-453·454).
					"intent", "answerable", "unavailable", "suggestedQuestions");

	/** {@code ToolPlanRequest} 가 허용하는 필드 전부. */
	private static final List<String> TOOL_PLAN_FIELDS =
			List.of("question", "asOf", "history", "availableTools");

	private HttpServer server;
	private String baseUrl;
	private final AtomicReference<String> lastBody = new AtomicReference<>();
	private final AtomicReference<String> lastCaller = new AtomicReference<>();

	@BeforeEach
	void startServer() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
	}

	@AfterEach
	void stopServer() {
		if (server != null) {
			server.stop(0);
		}
	}

	private void respond(String path, int status, String json) {
		server.createContext(path, exchange -> {
			lastBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			lastCaller.set(exchange.getRequestHeaders().getFirst("X-Internal-Caller"));
			byte[] payload = json == null ? new byte[0] : json.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(status, payload.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(payload);
			}
			exchange.close();
		});
		server.start();
	}

	private JsonNode sentBody() throws IOException {
		return JSON.readTree(lastBody.get());
	}

	private static SummaryMetric metric() {
		return SummaryMetric.money("SALES_2026_08", "2026-08 매출", 32_400_000L,
				LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 31));
	}

	// ────────────────────────────────────────────────────────────
	// AI-I02 문장 생성
	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("AI-I02 문장 생성")
	class Narratives {

		private static final String OK = """
				{"headline":"8월 매출은 3,240만원입니다.",
				 "body":["재료비 비중은 25.5%입니다."],
				 "limitations":["미분류 거래 3건이 있습니다."],
				 "followUpQuestions":["9월은 어떻게 될까요?"]}
				""";

		@Test
		@DisplayName("요청 본문의 필드가 NarrativeRequest 와 정확히 일치한다 (extra=forbid)")
		void bodyMatchesPythonSchema() throws IOException {
			respond("/internal/ai/narratives", 200, OK);
			AnswerNarrator narrator = new AiServiceAnswerNarrator(baseUrl);

			narrator.narrate(ChatSafeContext.of("8월 매출 알려줘", List.of(), List.of(metric()), List.of(), List.of("STORE")));

			assertThat(sentBody().fieldNames())
					.toIterable()
					.as("Python 이 모르는 필드를 받으면 422 다")
					.allSatisfy(name -> assertThat(NARRATIVE_FIELDS).contains(name));
		}

		@Test
		@DisplayName("purpose 는 CHAT_ANSWER 다 — Purpose Literal 밖이면 422 다")
		void purposeIsChatAnswer() throws IOException {
			respond("/internal/ai/narratives", 200, OK);
			new AiServiceAnswerNarrator(baseUrl)
					.narrate(ChatSafeContext.of("질문", List.of(), List.of(metric()), List.of(), List.of("STORE")));

			assertThat(sentBody().get("purpose").asText()).isEqualTo("CHAT_ANSWER");
		}

		@Test
		@DisplayName("metric 의 필드가 Metric 모델과 일치하고 unit 이 허용 값이다")
		void metricShape() throws IOException {
			respond("/internal/ai/narratives", 200, OK);
			new AiServiceAnswerNarrator(baseUrl)
					.narrate(ChatSafeContext.of("질문", List.of(), List.of(metric()), List.of(), List.of("STORE")));

			JsonNode m = sentBody().get("metrics").get(0);
			assertThat(m.fieldNames()).toIterable()
					.containsExactlyInAnyOrder("code", "label", "value", "unit", "period");
			assertThat(m.get("unit").asText()).isIn("KRW", "PERCENT", "COUNT", "DAYS");
			assertThat(m.get("period").fieldNames()).toIterable()
					.containsExactlyInAnyOrder("from", "to");
		}

		@Test
		@DisplayName("sources 는 PLAN·STORE·EXTERNAL 만 담는다")
		void sourcesWithinLiteral() throws IOException {
			respond("/internal/ai/narratives", 200, OK);
			new AiServiceAnswerNarrator(baseUrl)
					.narrate(ChatSafeContext.of("질문", List.of(), List.of(metric()), List.of(), List.of("STORE", "PLAN")));

			sentBody().get("sources").forEach(node ->
					assertThat(node.asText()).isIn("PLAN", "STORE", "EXTERNAL"));
		}

		@Test
		@DisplayName("재생성 요청에 어긋난 지표의 **값**을 싣지 않는다 (Spec 설계 6)")
		void retryCarriesCodesNotValues() throws IOException {
			respond("/internal/ai/narratives", 200, OK);

			ChatSafeContext retry = ChatSafeContext
					.of("8월 매출 알려줘", List.of(), List.of(metric()), List.of(), List.of("STORE"))
					.retryWith(List.of("SALES_2026_08"));

			new AiServiceAnswerNarrator(baseUrl).narrate(retry);

			String question = sentBody().get("question").asText();
			assertThat(question).contains("SALES_2026_08");
			// 값을 주면 모델이 그 값을 문장에 박아 통과시킨다 — 검증이 무의미해진다.
			assertThat(question).doesNotContain("32400000").doesNotContain("32,400,000");
		}

		@Test
		@DisplayName("코드를 특정하지 못한 재생성도 수정 지시를 싣는다")
		void emptyCodesStillSendRetryInstruction() throws IOException {
			respond("/internal/ai/narratives", 200, OK);

			new AiServiceAnswerNarrator(baseUrl).narrate(ChatSafeContext
					.of("질문", List.of(), List.of(metric()), List.of(), List.of("STORE")).retryWith(List.of()));

			assertThat(sentBody().get("question").asText()).contains("다시 작성");
			// retry 는 호출 상태다. 수신 측 스키마는 extra="forbid" 이므로 실으면 422 다.
			assertThat(sentBody().has("retry")).isFalse();
		}

		@Test
		@DisplayName("코드를 특정하지 못한 재생성도 짧은 읽기 상한을 쓴다 (AI-11 §3)")
		void emptyCodesUseShortRetryHttpTimeout() {
			// 재생성 상한(10초)이 실제로 걸리는지는 시간을 흘려보내야만 드러난다.
			// 이 테스트 하나가 10초를 쓴다 — 그 값이 계약 예산의 근거이므로 감수한다.
			CountDownLatch release = new CountDownLatch(1);
			server.createContext("/internal/ai/narratives", exchange -> {
				try {
					// 1차의 20초라면 응답을 받고, 재생성의 10초라면 끊긴다.
					release.await(18, TimeUnit.SECONDS);
					byte[] body = OK.getBytes(StandardCharsets.UTF_8);
					exchange.getResponseHeaders().add("Content-Type", "application/json");
					exchange.sendResponseHeaders(200, body.length);
					exchange.getResponseBody().write(body);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				} finally {
					exchange.close();
				}
			});
			server.start();

			try {
				assertThatThrownBy(() -> new AiServiceAnswerNarrator(baseUrl).narrate(
						ChatSafeContext.of("질문", List.of(), List.of(metric()), List.of(), List.of("STORE"))
								.retryWith(List.of())))
						.isInstanceOf(AnswerNarrator.NarrationException.class)
						.hasRootCauseInstanceOf(SocketTimeoutException.class);
			} finally {
				release.countDown();
			}
		}

		@Test
		@DisplayName("X-Internal-Caller 를 보낸다 — 감사 로그가 호출자를 식별한다")
		void sendsCallerHeader() {
			respond("/internal/ai/narratives", 200, OK);
			new AiServiceAnswerNarrator(baseUrl)
					.narrate(ChatSafeContext.of("질문", List.of(), List.of(metric()), List.of(), List.of("STORE")));

			assertThat(lastCaller.get()).isEqualTo("simulation");
		}

		@Test
		@DisplayName("422 는 NarrationException 이다 — 조용히 성공하지 않는다")
		void schemaErrorBecomesException() {
			respond("/internal/ai/narratives", 422, """
					{"code":"AI_SCHEMA_ERROR","message":"자동 정리에 실패했습니다."}""");

			assertThatThrownBy(() -> new AiServiceAnswerNarrator(baseUrl)
					.narrate(ChatSafeContext.of("질문", List.of(), List.of(metric()), List.of(), List.of("STORE"))))
					.isInstanceOf(AnswerNarrator.NarrationException.class);
		}

		@Test
		@DisplayName("503 · 429 도 NarrationException 이다")
		void unavailableBecomesException() {
			respond("/internal/ai/narratives", 503, """
					{"code":"AI_UNAVAILABLE","message":"사용할 수 없습니다."}""");

			assertThatThrownBy(() -> new AiServiceAnswerNarrator(baseUrl)
					.narrate(ChatSafeContext.of("질문", List.of(), List.of(metric()), List.of(), List.of("STORE"))))
					.isInstanceOf(AnswerNarrator.NarrationException.class);
		}

		@Test
		@DisplayName("예외 메시지에 프롬프트·응답 본문을 담지 않는다 (NFR-034)")
		void exceptionHidesBody() {
			respond("/internal/ai/narratives", 500, "{\"detail\":\"내부 프롬프트가 그대로 담긴 본문\"}");

			assertThatThrownBy(() -> new AiServiceAnswerNarrator(baseUrl)
					.narrate(ChatSafeContext.of("비밀 질문", List.of(), List.of(metric()), List.of(), List.of("STORE"))))
					.hasMessageNotContaining("내부 프롬프트")
					.hasMessageNotContaining("비밀 질문");
		}
	}

	// ────────────────────────────────────────────────────────────
	// AI-I01 Tool 계획
	// ────────────────────────────────────────────────────────────

	@Nested
	@DisplayName("AI-I01 Tool 계획")
	class ToolPlans {

		private static final String OK = """
				{"toolCalls":[{"code":"STORE_FINANCIAL_READ",
				               "parameters":[{"name":"from","value":"2026-06-01"},
				                             {"name":"to","value":"2026-08-31"}],
				               "reason":"기간 매출 조회"}],
				 "answerableWithoutTools":false,
				 "outOfScope":false}
				""";

		private static ChatQuestion question() {
			return new ChatQuestion("지난 3개월 매출 알려줘", null, false, List.of());
		}

		@Test
		@DisplayName("요청 본문의 필드가 ToolPlanRequest 와 정확히 일치한다 (extra=forbid)")
		void bodyMatchesPythonSchema() throws IOException {
			respond("/internal/ai/tool-plans", 200, OK);

			new AiServiceAnswerPlanner(baseUrl)
					.plan(question(), List.of(ToolCode.STORE_FINANCIAL_READ));

			assertThat(sentBody().fieldNames()).toIterable()
					.allSatisfy(name -> assertThat(TOOL_PLAN_FIELDS).contains(name));
		}

		@Test
		@DisplayName("asOf 를 반드시 싣는다 — 없으면 모델이 연도를 찍는다 (Spec E21)")
		void alwaysSendsAsOf() throws IOException {
			respond("/internal/ai/tool-plans", 200, OK);

			new AiServiceAnswerPlanner(baseUrl)
					.plan(question(), List.of(ToolCode.STORE_FINANCIAL_READ));

			JsonNode asOf = sentBody().get("asOf");
			assertThat(asOf).isNotNull();
			// 실제 발생한 결함: asOf 가 없으니 2026년 질문에 2023년 기간을 제안했다.
			// 조회는 200 이고 데이터만 비어 "데이터가 없다" 고 답했다.
			assertThat(LocalDate.parse(asOf.asText()))
					.as("KST 기준 오늘이어야 한다")
					.isEqualTo(LocalDate.now(java.time.ZoneId.of("Asia/Seoul")));
		}

		@Test
		@DisplayName("availableTools 는 비지 않는다 — Python 이 min_length=1 을 요구한다")
		void availableToolsNotEmpty() throws IOException {
			respond("/internal/ai/tool-plans", 200, OK);

			new AiServiceAnswerPlanner(baseUrl)
					.plan(question(), List.of(ToolCode.STORE_FINANCIAL_READ, ToolCode.SCENARIO_READ));

			JsonNode tools = sentBody().get("availableTools");
			assertThat(tools).isNotEmpty();
			assertThat(tools.get(0).fieldNames()).toIterable()
					.allSatisfy(n -> assertThat(List.of("code", "description", "parameters")).contains(n));
		}

		@Test
		@DisplayName("Allowlist 를 요청마다 보낸다 — AI Service 는 Tool 목록을 갖지 않는다")
		void allowlistTravelsWithRequest() throws IOException {
			respond("/internal/ai/tool-plans", 200, OK);

			new AiServiceAnswerPlanner(baseUrl)
					.plan(question(), List.of(ToolCode.STORE_FINANCIAL_READ));

			List<String> codes = new java.util.ArrayList<>();
			sentBody().get("availableTools").forEach(t -> codes.add(t.get("code").asText()));

			assertThat(codes).containsExactly("STORE_FINANCIAL_READ");
		}

		@Test
		@DisplayName("history 는 role·content 만 담는다")
		void historyShape() throws IOException {
			respond("/internal/ai/tool-plans", 200, OK);

			ChatQuestion withHistory = new ChatQuestion("이어서 알려줘", null, false,
					List.of(new ChatQuestion.Turn(ChatQuestion.Role.USER, "8월 매출 얼마야?")));

			new AiServiceAnswerPlanner(baseUrl)
					.plan(withHistory, List.of(ToolCode.STORE_FINANCIAL_READ));

			JsonNode turn = sentBody().get("history").get(0);
			assertThat(turn.fieldNames()).toIterable().containsExactlyInAnyOrder("role", "content");
			assertThat(turn.get("role").asText()).isIn("USER", "ASSISTANT");
		}

		@Test
		@DisplayName("모르는 Tool 이름은 버린다 — 오류가 되지 않는다 (Spec E1)")
		void unknownToolNameDropped() {
			respond("/internal/ai/tool-plans", 200, """
					{"toolCalls":[{"code":"TRANSFER_MONEY","parameters":[],"reason":"송금"},
					              {"code":"STORE_FINANCIAL_READ","parameters":[],"reason":"조회"}],
					 "answerableWithoutTools":false,"outOfScope":false}
					""");

			AnswerPlanner.Plan plan = new AiServiceAnswerPlanner(baseUrl)
					.plan(question(), List.of(ToolCode.STORE_FINANCIAL_READ));

			assertThat(plan.toolCalls())
					.as("쓰기 Tool 을 제안해도 Allowlist 에 없으면 존재하지 않는 Tool 과 같다")
					.extracting(c -> c.toolCode())
					.containsExactly(ToolCode.STORE_FINANCIAL_READ);
		}

		@Test
		@DisplayName("422 · 503 은 PlanningException 이다")
		void failureBecomesException() {
			respond("/internal/ai/tool-plans", 503, """
					{"code":"AI_UNAVAILABLE","message":"사용할 수 없습니다."}""");

			assertThatThrownBy(() -> new AiServiceAnswerPlanner(baseUrl)
					.plan(question(), List.of(ToolCode.STORE_FINANCIAL_READ)))
					.isInstanceOf(AnswerPlanner.PlanningException.class);
		}

		@Test
		@DisplayName("예외 메시지에 프롬프트·응답 본문을 담지 않는다 (NFR-034)")
		void exceptionHidesBody() {
			respond("/internal/ai/tool-plans", 500, "{\"detail\":\"프롬프트 원문이 담긴 본문\"}");

			assertThatThrownBy(() -> new AiServiceAnswerPlanner(baseUrl)
					.plan(question(), List.of(ToolCode.STORE_FINANCIAL_READ)))
					.hasMessageNotContaining("프롬프트 원문")
					.hasMessageNotContaining("지난 3개월");
		}
	}
}
