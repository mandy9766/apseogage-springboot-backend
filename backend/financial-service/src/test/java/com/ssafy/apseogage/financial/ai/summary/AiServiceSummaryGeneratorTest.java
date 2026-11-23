package com.ssafy.apseogage.financial.ai.summary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.ai.summary.application.SummaryGenerationException;
import com.ssafy.apseogage.financial.ai.summary.domain.GeneratedSummary;
import com.ssafy.apseogage.financial.ai.summary.domain.SafeContext;
import com.ssafy.apseogage.financial.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.financial.ai.summary.infrastructure.AiServiceSummaryGenerator;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * {@code AI-I02} 호출 규약.
 *
 * <p><b>Docker 가 필요하지 않다.</b> JDK 내장 {@link HttpServer} 로 AI Service 를 흉내낸다 —
 * 실제 컨테이너를 띄우면 이 테스트가 확인하려는 것(요청 모양·실패 처리)과 무관한
 * 이유로 깨진다.
 *
 * <p>여기서 확인할 것은 두 가지다.
 * <ol>
 *   <li><b>Safe Context 밖의 것을 보내지 않는다</b> (NFR-034)
 *   <li><b>실패를 감추지 않는다</b> — 예외로 던져 호출자가 {@code UNAVAILABLE} 로 바꾼다
 * </ol>
 */
class AiServiceSummaryGeneratorTest {

	private static final LocalDate FROM = LocalDate.of(2026, 8, 1);
	private static final LocalDate TO = LocalDate.of(2026, 8, 31);

	private HttpServer server;
	private String baseUrl;
	private final AtomicReference<String> lastBody = new AtomicReference<>();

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

	/** 지정한 상태·본문으로 응답하는 핸들러를 붙이고 생성기를 만든다. */
	private AiServiceSummaryGenerator respondWith(int status, String json) {
		server.createContext("/internal/ai/narratives", exchange -> {
			lastBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			byte[] payload = json == null ? new byte[0] : json.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(status, payload.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(payload);
			}
		});
		server.start();
		return new AiServiceSummaryGenerator(baseUrl);
	}

	private static SafeContext context() {
		return new SafeContext(
				YearMonth.of(2026, 8),
				List.of(
						SummaryMetric.money("NET_CASH_FLOW", "순현금흐름", 1_240_000L, FROM, TO),
						SummaryMetric.percent("MATERIAL_COST_RATIO", "재료비 비중", 25.5, FROM, TO)),
				3, 0, 45, "HIGH");
	}

	@Nested
	@DisplayName("정상 호출")
	class Success {

		@Test
		@DisplayName("문장을 받아 GeneratedSummary 로 돌려준다")
		void returnsSummary() {
			AiServiceSummaryGenerator generator = respondWith(200, """
					{
					  "headline": "8월은 순현금흐름이 1,240,000원 늘었습니다.",
					  "body": ["재료비 비중은 25.5%입니다."],
					  "limitations": ["미분류 거래 3건은 반영되지 않았습니다."],
					  "followUpQuestions": ["재료비 항목을 볼까요?"]
					}
					""");

			GeneratedSummary result = generator.generate(context());

			assertThat(result.headline()).contains("1,240,000원");
			assertThat(result.body()).hasSize(1);
			assertThat(result.limitations()).hasSize(1);
			assertThat(result.isBlank()).isFalse();
		}

		@Test
		@DisplayName("요청에 purpose · metrics · coverage 가 담긴다")
		void sendsSafeContext() {
			AiServiceSummaryGenerator generator = respondWith(200,
					"{\"headline\":\"x\",\"body\":[],\"limitations\":[],\"followUpQuestions\":[]}");

			generator.generate(context());

			String sent = lastBody.get();
			assertThat(sent).contains("DIAGNOSTICS_SUMMARY");
			assertThat(sent).contains("NET_CASH_FLOW", "1240000");
			assertThat(sent).contains("MATERIAL_COST_RATIO");
			assertThat(sent).contains("unclassifiedTransactionCount");
		}

		@Test
		@DisplayName("1년 요약은 DIAGNOSTICS_YEAR_SUMMARY 로 부른다 — 재생성도 같다")
		void yearPurpose() {
			AiServiceSummaryGenerator generator = respondWith(200,
					"{\"headline\":\"x\",\"body\":[],\"limitations\":[],\"followUpQuestions\":[]}");
			SafeContext month = context();
			SafeContext year = new SafeContext(month.month(), month.metrics(), 3, 0, 45, "HIGH",
					List.of(), false, com.ssafy.apseogage.financial.ai.summary.domain.SummaryPeriod.YEAR);

			generator.generate(year.retryWith(List.of("YEAR_CASH_IN")));

			assertThat(lastBody.get()).contains("\"purpose\":\"DIAGNOSTICS_YEAR_SUMMARY\"");
		}

		@Test
		@DisplayName("Safe Context 밖의 것을 보내지 않는다 (NFR-034)")
		void sendsNothingElse() {
			AiServiceSummaryGenerator generator = respondWith(200,
					"{\"headline\":\"x\",\"body\":[],\"limitations\":[],\"followUpQuestions\":[]}");

			generator.generate(context());

			String sent = lastBody.get();
			// SafeContext 에 담을 필드가 없는 것들. 타입이 이미 막지만 전송 단계에서도 확인한다.
			assertThat(sent).doesNotContain("accountNumber", "account_number");
			assertThat(sent).doesNotContain("counterparty", "cardNumber");
			assertThat(sent).doesNotContain("rawTransaction", "transactions");
			// 요청 본문의 키는 계약이 정한 4개뿐이다.
			assertThat(sent).doesNotContain("businessId", "storeId", "userId");
		}

		@Test
		@DisplayName("코드 없는 재생성도 수정 지시를 보낸다 — 내부 flag 는 싣지 않는다")
		void retryWithoutCodesSendsInstruction() {
			AiServiceSummaryGenerator generator = respondWith(200,
					"{\"headline\":\"x\",\"body\":[],\"limitations\":[],\"followUpQuestions\":[]}");

			generator.generate(context().retryWith(List.of()));

			String sent = lastBody.get();
			assertThat(sent).contains("확정 수치의 값을 그대로 옮겨 적어라");
			// retry 는 호출 상태이지 LLM 입력이 아니다. 본문 키는 계약이 정한 것뿐이다.
			assertThat(sent).doesNotContain("retry");
		}

		@Test
		@DisplayName("호출자 이름을 헤더에 붙인다 (규약 §13.2)")
		void sendsCallerHeader() throws IOException {
			AtomicReference<String> caller = new AtomicReference<>();
			server.createContext("/internal/ai/narratives", exchange -> {
				caller.set(exchange.getRequestHeaders().getFirst("X-Internal-Caller"));
				byte[] payload = "{\"headline\":\"x\",\"body\":[],\"limitations\":[],\"followUpQuestions\":[]}"
						.getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().add("Content-Type", "application/json");
				exchange.sendResponseHeaders(200, payload.length);
				try (OutputStream out = exchange.getResponseBody()) {
					out.write(payload);
				}
			});
			server.start();

			new AiServiceSummaryGenerator(baseUrl).generate(context());

			assertThat(caller.get()).isEqualTo("financial");
		}
	}

	@Nested
	@DisplayName("실패를 감추지 않는다 — 예외로 던진다")
	class Failure {

		@Test
		@DisplayName("503 AI_UNAVAILABLE (키 미설정 등)")
		void serviceUnavailable() {
			AiServiceSummaryGenerator generator = respondWith(503,
					"{\"code\":\"AI_UNAVAILABLE\",\"message\":\"...\"}");

			assertThatThrownBy(() -> generator.generate(context()))
					.isInstanceOf(SummaryGenerationException.class);
		}

		@Test
		@DisplayName("429 AI_RATE_LIMITED")
		void rateLimited() {
			AiServiceSummaryGenerator generator = respondWith(429,
					"{\"code\":\"AI_RATE_LIMITED\",\"message\":\"...\"}");

			assertThatThrownBy(() -> generator.generate(context()))
					.isInstanceOf(SummaryGenerationException.class);
		}

		@Test
		@DisplayName("422 AI_SCHEMA_ERROR")
		void schemaError() {
			AiServiceSummaryGenerator generator = respondWith(422,
					"{\"code\":\"AI_SCHEMA_ERROR\",\"message\":\"...\"}");

			assertThatThrownBy(() -> generator.generate(context()))
					.isInstanceOf(SummaryGenerationException.class);
		}

		@Test
		@DisplayName("AI Service 가 아예 없으면 (연결 실패)")
		void connectionRefused() {
			// 서버를 start 하지 않는다 — 포트에 아무도 없다.
			AiServiceSummaryGenerator generator = new AiServiceSummaryGenerator(baseUrl);

			assertThatThrownBy(() -> generator.generate(context()))
					.isInstanceOf(SummaryGenerationException.class);
		}

		@Test
		@DisplayName("예외 메시지에 응답 본문을 담지 않는다 (NFR-034)")
		void doesNotLeakResponseBody() {
			String secret = "계좌번호 110-1234-5678";
			AiServiceSummaryGenerator generator = respondWith(500,
					"{\"detail\":\"" + secret + "\"}");

			assertThatThrownBy(() -> generator.generate(context()))
					.isInstanceOf(SummaryGenerationException.class)
					.hasMessageNotContaining(secret)
					.hasMessageNotContaining("110-1234");
		}
	}

	@Nested
	@DisplayName("호출자와 이어지는 계약")
	class Contract {

		@Test
		@DisplayName("빈 문장은 isBlank 로 드러난다 — 호출자가 UNAVAILABLE 로 바꾼다")
		void blankIsDetectable() {
			AiServiceSummaryGenerator generator = respondWith(200,
					"{\"headline\":\"  \",\"body\":[\"\"],\"limitations\":[],\"followUpQuestions\":[]}");

			GeneratedSummary result = generator.generate(context());

			// 여기서 예외를 던지지 않는다. AI Service 는 200 을 줬고 형식도 맞다.
			// 빈 내용 판정은 DiagnosticsSummaryService 가 한다 — 판정 지점을 하나로 둔다.
			assertThat(result.isBlank()).isTrue();
		}

		@Test
		@DisplayName("followUpQuestions 는 무시한다 — 진단 요약에는 쓰지 않는다")
		void ignoresFollowUps() {
			AiServiceSummaryGenerator generator = respondWith(200, """
					{"headline":"x","body":[],"limitations":[],
					 "followUpQuestions":["a","b","c"]}
					""");

			GeneratedSummary result = generator.generate(context());

			// GeneratedSummary 에 담을 자리가 없다. Jackson 이 실패하지 않는 것만 확인한다.
			assertThat(result.headline()).isEqualTo("x");
		}

		@Test
		@DisplayName("모르는 필드가 와도 깨지지 않는다 — 계약이 앞서 나갈 수 있다")
		void toleratesUnknownFields() {
			AiServiceSummaryGenerator generator = respondWith(200, """
					{"headline":"x","body":[],"limitations":[],"followUpQuestions":[],
					 "modelUsed":"gpt-4o-mini","tokens":123}
					""");

			assertThat(generator.generate(context()).headline()).isEqualTo("x");
		}
	}

	/** payload 를 만들 때 쓰는 헬퍼가 계약 키를 지키는지. */
	@Test
	@DisplayName("metrics 항목에 code · label · value · unit · period 가 담긴다")
	void metricShape() {
		AiServiceSummaryGenerator generator = respondWith(200,
				"{\"headline\":\"x\",\"body\":[],\"limitations\":[],\"followUpQuestions\":[]}");

		generator.generate(context());

		String sent = lastBody.get();
		for (String key : new String[] {"code", "label", "value", "unit", "period", "from", "to"}) {
			assertThat(sent).as("metrics 에 %s 가 없다", key).contains(key);
		}
		assertThat(sent).contains("KRW", "PERCENT");
	}
}
