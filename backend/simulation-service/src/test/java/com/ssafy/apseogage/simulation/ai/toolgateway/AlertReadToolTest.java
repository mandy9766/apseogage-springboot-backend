package com.ssafy.apseogage.simulation.ai.toolgateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityStatus;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolBasis;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.infrastructure.AlertReadTool;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@code ALERT_READ} → Notification {@code NOTI-I01} 호출 규약 (Spec 2026-09-26 C2).
 *
 * <p><b>Docker 가 필요하지 않다.</b> JDK 내장 {@link HttpServer} 로 Notification 을 흉내낸다.
 * {@code notification} 스키마를 읽지 않는다는 것이 이 Tool 의 전제이므로, DB 없이 HTTP
 * 만으로 동작해야 한다.
 */
class AlertReadToolTest {

	private static final String SALES_ID = "alt_01JAV8Q3M7XKPZ9WY2RTBCDEF1";
	private static final String RISK_ID = "alt_01JAV8Q3M7XKPZ9WY2RTBCDEF2";

	private static final String LIST = """
			{"content":[
			  {"alertId":"%s","type":"SALES_DROP","severity":"WARNING",
			   "title":"매출이 평소보다 줄었어요","body":"최근 4주 같은 요일의 동일 POS 채널과 비교했어요.",
			   "previousValue":{"label":"비교 기준","amount":1250000},
			   "currentValue":{"label":"현재 값","amount":850000},
			   "changeRate":-0.32000000,"causeEventIds":[],"relatedRef":null,
			   "dedupKey":"ANOMALY:ano_x","read":false,"createdAt":"2026-09-25T23:30:00Z"},
			  {"alertId":"%s","type":"SCENARIO_RISK_CHANGED","severity":"CRITICAL",
			   "title":"활성 계획의 위험도가 높아졌어요","body":"재평가 결과의 변화와 적용 기준을 확인해 주세요.",
			   "previousValue":{"label":"최저 월말 잔액","amount":10000},
			   "currentValue":{"label":"최저 월말 잔액","amount":-2000},
			   "causeEventIds":[],"relatedRef":{"type":"SIMULATION_RESULT","id":"res_x","available":null},
			   "dedupKey":"SCENARIO_RISK:x","read":true,"createdAt":"2026-09-20T01:00:00Z"}
			],"page":{"number":0,"size":5,"totalElements":2,"totalPages":1},"unreadCount":1}
			""".formatted(SALES_ID, RISK_ID);

	private static final String DETAIL = """
			{"alertId":"%s","detector":{"name":"SALES_DROP","version":"anomaly-1.0",
			 "baselineWindow":"RECENT_4W_SAME_WEEKDAY","minimumSamples":3,"sampleCount":4}}
			""".formatted(SALES_ID);

	private HttpServer server;
	private String baseUrl;
	private final List<String> paths = new CopyOnWriteArrayList<>();
	private final List<Headers> headers = new CopyOnWriteArrayList<>();

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	private AlertReadTool serve(int listStatus, String listBody) {
		server.createContext("/internal/alerts", exchange -> {
			paths.add(exchange.getRequestURI().toString());
			headers.add(exchange.getRequestHeaders());
			String path = exchange.getRequestURI().getPath();
			int status;
			String body;
			if (path.equals("/internal/alerts")) {
				status = listStatus;
				body = listBody;
			} else if (path.equals("/internal/alerts/" + SALES_ID)) {
				status = 200;
				body = DETAIL;
			} else {
				status = 404;
				body = "{}";
			}
			byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(status, bytes.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(bytes);
			}
		});
		server.start();
		return new AlertReadTool(baseUrl);
	}

	private static AiRequestContext context() {
		return new AiRequestContext(10L, 20L, 30L, null, ToolBasis.ofTwin(18L), false,
				Map.of(CapabilityCode.ALERT_READ, CapabilityStatus.AVAILABLE));
	}

	@Test
	@DisplayName("ALERT_READ 를 담당하고 파라미터가 없다 — 범위와 건수를 LLM 이 고르지 않는다")
	void codeAndParameters() {
		assertThat(new AlertReadTool("http://unused").code()).isEqualTo(ToolCode.ALERT_READ);
		assertThat(ToolCode.ALERT_READ.parameters()).isEmpty();
		assertThat(ToolCode.ALERT_READ.capability()).isEqualTo(CapabilityCode.ALERT_READ);
	}

	@Test
	@DisplayName("최근 5건을 최신순으로 읽고, 문맥은 헤더로 · caller 는 simulation · 요청 ID 는 UUID")
	void callsListWithContextHeaders() {
		serve(200, LIST).read(context(), Map.of());

		assertThat(paths.get(0)).isEqualTo("/internal/alerts?size=5&sort=createdAt,desc");
		Headers sent = headers.get(0);
		assertThat(sent.getFirst("X-User-Id")).isEqualTo("10");
		assertThat(sent.getFirst("X-Business-Id")).isEqualTo("20");
		assertThat(sent.getFirst("X-Internal-Caller")).isEqualTo("simulation");
		assertThat(UUID.fromString(sent.getFirst("X-Request-Id"))).isNotNull();
	}

	@Test
	@SuppressWarnings("unchecked")
	@DisplayName("고른 필드만 담는다 — 본문·원인 ID·dedupKey 는 나가지 않는다")
	void payloadIsMinimal() {
		Map<String, Object> payload = serve(200, LIST).read(context(), Map.of());

		List<Map<String, Object>> alerts = (List<Map<String, Object>>) payload.get("alerts");
		assertThat(alerts).hasSize(2);
		Map<String, Object> sales = alerts.get(0);
		assertThat(sales).containsOnlyKeys("type", "severity", "title", "createdAt",
				"previousValue", "currentValue", "changeRate", "baseline");
		assertThat(sales.get("previousValue")).isEqualTo(Map.of("amount", 1_250_000L));
		assertThat((java.math.BigDecimal) sales.get("changeRate")).isEqualByComparingTo("-0.32");
		assertThat(alerts.get(1)).doesNotContainKey("changeRate");
	}

	@Test
	@SuppressWarnings("unchecked")
	@DisplayName("비교 기준은 상세의 baselineWindow 코드를 숫자 없는 문구로 옮긴다 · 계획 위험은 이전 계획 결과")
	void baselineFromDetail() {
		Map<String, Object> payload = serve(200, LIST).read(context(), Map.of());

		List<Map<String, Object>> alerts = (List<Map<String, Object>>) payload.get("alerts");
		assertThat(alerts.get(0).get("baseline")).isEqualTo("최근 4주 같은 요일 평균");
		assertThat(alerts.get(1).get("baseline")).isEqualTo("이전 계획 결과");
		// 계획 위험 알림은 탐지기가 없으므로 상세를 부르지 않는다.
		assertThat(paths).containsExactly(
				"/internal/alerts?size=5&sort=createdAt,desc", "/internal/alerts/" + SALES_ID);
	}

	@Test
	@DisplayName("알림이 없으면 빈 Map — 게이트가 NO_DATA_AVAILABLE 로 바꾼다")
	void emptyListIsNoData() {
		assertThat(serve(200, "{\"content\":[],\"page\":{},\"unreadCount\":0}")
				.read(context(), Map.of())).isEmpty();
	}

	@Test
	@DisplayName("401·5xx 는 조회 실패다 — 게이트가 FAILED 로 격리하고 나머지 근거로 답한다")
	void failureThrows() {
		AlertReadTool tool = serve(401, "{\"code\":\"UNAUTHORIZED\"}");

		assertThatThrownBy(() -> tool.read(context(), Map.of()))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("401");
	}
}
