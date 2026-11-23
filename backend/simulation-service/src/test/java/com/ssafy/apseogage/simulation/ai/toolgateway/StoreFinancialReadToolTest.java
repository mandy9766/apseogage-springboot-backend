package com.ssafy.apseogage.simulation.ai.toolgateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityStatus;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolBasis;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.infrastructure.StoreFinancialReadTool;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * {@code STORE_FINANCIAL_READ} → {@code FIN-I02} 호출 규약.
 *
 * <p><b>Docker 가 필요하지 않다.</b> JDK 내장 {@link HttpServer} 로 Financial 을 흉내낸다.
 *
 * <p>여기서 확인할 것은 세 가지다.
 * <ol>
 *   <li><b>범위를 LLM 이 고를 수 없다</b> — 헤더로만 나가고 파라미터로는 나가지 않는다
 *       ({@code FR-AI-016}, {@code NFR-007})
 *   <li><b>데이터 없음과 장애를 구분한다</b> — {@code 409} 는 빈 결과, {@code 5xx} 는 예외
 *   <li><b>계약 응답을 그대로 통과시키지 않는다</b> — 고른 필드만 프롬프트로 간다
 *       ({@code NFR-034})
 * </ol>
 */
class StoreFinancialReadToolTest {

	private static final long USER_ID = 10L;
	private static final long BUSINESS_ID = 20L;
	private static final long STORE_ID = 30L;

	private static final String PATH = "/internal/stores/30/financial-context";

	private static final String OK_BODY = """
			{
			  "period": { "from": "2026-06-01", "to": "2026-08-31" },
			  "basis": {
			    "twinVersionId": 4417,
			    "versionNo": 18,
			    "asOf": "2026-09-01T09:00:00+09:00",
			    "sourceSyncedAt": "2026-09-01T08:55:00+09:00"
			  },
			  "monthly": [
			    {
			      "month": "2026-08",
			      "cashIn": 40000000, "cashOut": 38760000, "netCashFlow": 1240000,
			      "sales": 32400000, "materialCost": 8262000,
			      "laborCost": 5400000, "rent": 2200000,
			      "materialCostRatio": 25.5
			    }
			  ],
			  "currentCashBalance": 8700000,
			  "coverage": { "unclassifiedTransactionCount": 3, "unmatchedSettlementCount": 0 }
			}
			""";

	private HttpServer server;
	private String baseUrl;
	private final AtomicReference<Headers> lastHeaders = new AtomicReference<>();
	private final AtomicReference<String> lastQuery = new AtomicReference<>();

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

	/** 지정한 상태·본문으로 응답하는 Financial 을 붙이고 Tool 을 만든다. */
	private StoreFinancialReadTool respondWith(int status, String json) {
		server.createContext(PATH, exchange -> {
			lastHeaders.set(exchange.getRequestHeaders());
			lastQuery.set(exchange.getRequestURI().getQuery());
			byte[] payload = json == null ? new byte[0] : json.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(status, payload.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(payload);
			}
		});
		server.start();
		return new StoreFinancialReadTool(baseUrl);
	}

	private static AiRequestContext context() {
		Map<CapabilityCode, CapabilityStatus> capabilities = new EnumMap<>(CapabilityCode.class);
		capabilities.put(CapabilityCode.STORE_FINANCIAL_READ, CapabilityStatus.AVAILABLE);
		return new AiRequestContext(USER_ID, BUSINESS_ID, STORE_ID, null,
				ToolBasis.ofTwin(18L), false, capabilities);
	}

	private static Map<String, String> period(String from, String to) {
		return Map.of("from", from, "to", to);
	}

	@Nested
	@DisplayName("담당 Tool")
	class Code {

		@Test
		@DisplayName("STORE_FINANCIAL_READ 를 담당한다")
		void code() {
			assertThat(new StoreFinancialReadTool("http://unused").code())
					.isEqualTo(ToolCode.STORE_FINANCIAL_READ);
		}
	}

	@Nested
	@DisplayName("범위는 헤더로만 나간다 (FR-AI-016)")
	class Scope {

		@Test
		@DisplayName("문맥 헤더 네 개를 모두 붙인다")
		void sendsContextHeaders() {
			StoreFinancialReadTool tool = respondWith(200, OK_BODY);

			tool.read(context(), period("2026-06-01", "2026-08-31"));

			Headers headers = lastHeaders.get();
			assertThat(headers.getFirst("X-User-Id")).isEqualTo("10");
			assertThat(headers.getFirst("X-Business-Id")).isEqualTo("20");
			assertThat(headers.getFirst("X-Store-Id")).isEqualTo("30");
			assertThat(headers.getFirst("X-Internal-Caller")).isEqualTo("simulation");
		}

		@Test
		@DisplayName("질의 문자열에 범위가 없다 — 기간만 나간다")
		void queryCarriesOnlyPeriod() {
			StoreFinancialReadTool tool = respondWith(200, OK_BODY);

			tool.read(context(), period("2026-06-01", "2026-08-31"));

			assertThat(lastQuery.get()).isEqualTo("from=2026-06-01&to=2026-08-31");
			assertThat(lastQuery.get()).doesNotContain("businessId", "userId");
		}
	}

	@Nested
	@DisplayName("Safe Context 로 옮긴다 (NFR-034)")
	class Payload {

		@Test
		@DisplayName("월별 수치를 그대로 전달한다")
		void monthlyFigures() {
			StoreFinancialReadTool tool = respondWith(200, OK_BODY);

			Map<String, Object> payload = tool.read(context(), period("2026-06-01", "2026-08-31"));

			@SuppressWarnings("unchecked")
			List<Map<String, Object>> monthly = (List<Map<String, Object>>) payload.get("monthly");

			assertThat(monthly).hasSize(1);
			assertThat(monthly.get(0))
					.containsEntry("month", "2026-08")
					.containsEntry("netCashFlow", 1_240_000L)
					.containsEntry("sales", 32_400_000L)
					.containsEntry("laborCost", 5_400_000L)
					.containsEntry("rent", 2_200_000L)
					.containsEntry("materialCostRatio", 25.5);
		}

		@Test
		@DisplayName("근거는 버전 번호만 담는다 — 내부 PK 를 프롬프트로 보내지 않는다")
		void basisWithoutInternalPk() {
			StoreFinancialReadTool tool = respondWith(200, OK_BODY);

			Map<String, Object> payload = tool.read(context(), period("2026-06-01", "2026-08-31"));

			assertThat(payload).containsEntry("twinVersion", 18L);
			assertThat(payload).doesNotContainKey("twinVersionId");
			assertThat(payload.toString()).doesNotContain("4417");
		}

		@Test
		@DisplayName("완전성 수치를 0이어도 담는다")
		void coverageAlwaysPresent() {
			StoreFinancialReadTool tool = respondWith(200, OK_BODY);

			Map<String, Object> payload = tool.read(context(), period("2026-06-01", "2026-08-31"));

			assertThat(payload)
					.containsEntry("unclassifiedTransactionCount", 3)
					.containsEntry("unmatchedSettlementCount", 0);
		}

		@Test
		@DisplayName("계약이 필드를 늘려도 그 필드가 프롬프트로 새지 않는다")
		void ignoresUnknownFields() {
			// Financial 이 나중에 거래 목록을 응답에 넣더라도 여기서 고른 필드만 나간다.
			String withExtra = OK_BODY.replace("\"currentCashBalance\": 8700000,",
					"""
							"currentCashBalance": 8700000,
							"transactions": [{"accountNumber": "110-123-456789"}],
							""");
			StoreFinancialReadTool tool = respondWith(200, withExtra);

			Map<String, Object> payload = tool.read(context(), period("2026-06-01", "2026-08-31"));

			assertThat(payload).doesNotContainKey("transactions");
			assertThat(payload.toString()).doesNotContain("110-123-456789");
		}
	}

	@Nested
	@DisplayName("데이터 없음과 장애를 구분한다 (FIN-I02 §4)")
	class Failures {

		@Test
		@DisplayName("409 TWIN_NOT_READY 는 빈 결과다 — 장애가 아니다")
		void twinNotReadyIsEmpty() {
			StoreFinancialReadTool tool = respondWith(409,
					"{\"code\":\"TWIN_NOT_READY\",\"message\":\"확정 Twin 이 없습니다.\"}");

			assertThat(tool.read(context(), period("2026-06-01", "2026-08-31"))).isEmpty();
		}

		@Test
		@DisplayName("404 도 빈 결과다")
		void notFoundIsEmpty() {
			StoreFinancialReadTool tool = respondWith(404,
					"{\"code\":\"RESOURCE_NOT_FOUND\",\"message\":\"찾을 수 없습니다.\"}");

			assertThat(tool.read(context(), period("2026-06-01", "2026-08-31"))).isEmpty();
		}

		@Test
		@DisplayName("5xx 는 예외다 — 게이트가 FAILED 로 격리한다")
		void serverErrorThrows() {
			StoreFinancialReadTool tool = respondWith(500, "{\"code\":\"INTERNAL_ERROR\"}");

			assertThatThrownBy(() -> tool.read(context(), period("2026-06-01", "2026-08-31")))
					.isInstanceOf(IllegalStateException.class);
		}

		@Test
		@DisplayName("실패 메시지에 응답 본문을 담지 않는다")
		void doesNotLeakBody() {
			StoreFinancialReadTool tool = respondWith(500,
					"{\"detail\":\"현금 잔액 8700000, 계좌 110-123-456789\"}");

			assertThatThrownBy(() -> tool.read(context(), period("2026-06-01", "2026-08-31")))
					.hasMessageNotContaining("110-123-456789")
					.hasMessageNotContaining("8700000");
		}
	}

	@Nested
	@DisplayName("기간은 LLM 이 고른다 — 부르기 전에 걸러낸다")
	class PeriodGuard {

		/** 서버를 붙이지 않는다. 호출이 일어나면 연결 실패로 드러난다. */
		private StoreFinancialReadTool withoutServer() {
			return new StoreFinancialReadTool(baseUrl);
		}

		@Test
		@DisplayName("13개월이면 부르지 않고 빈 결과다")
		void tooLong() {
			assertThat(withoutServer().read(context(), period("2025-08-01", "2026-08-31")))
					.isEmpty();
		}

		@Test
		@DisplayName("기간이 뒤집혀 있으면 부르지 않는다")
		void inverted() {
			assertThat(withoutServer().read(context(), period("2026-08-31", "2026-06-01")))
					.isEmpty();
		}

		@Test
		@DisplayName("형식이 틀리면 부르지 않는다")
		void malformed() {
			assertThat(withoutServer().read(context(), period("2026-6-1", "2026-08-31")))
					.isEmpty();
		}

		@Test
		@DisplayName("파라미터가 없으면 부르지 않는다")
		void missing() {
			assertThat(withoutServer().read(context(), Map.of())).isEmpty();
		}

		@Test
		@DisplayName("정확히 12개월은 부른다")
		void exactlyTwelveMonths() {
			StoreFinancialReadTool tool = respondWith(200, OK_BODY);

			assertThat(tool.read(context(), period("2025-09-01", "2026-08-31"))).isNotEmpty();
		}
	}
}
