package com.ssafy.apseogage.financial.settlement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.ai.summary.domain.MetricUnit;
import com.ssafy.apseogage.financial.ai.summary.domain.SummaryMetric;
import com.ssafy.apseogage.financial.common.web.RequestIdFilter;
import com.ssafy.apseogage.financial.settlement.application.SettlementExplanationService.Context;
import com.ssafy.apseogage.financial.settlement.infrastructure.AiSettlementNarrativeClient;
import com.sun.net.httpserver.HttpServer;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import tools.jackson.databind.json.JsonMapper;

class AiSettlementNarrativeClientTest {

	private HttpServer server;
	private AiSettlementNarrativeClient client;
	private int responseStatus = 200;
	private final AtomicInteger calls = new AtomicInteger();
	private final AtomicReference<String> request = new AtomicReference<>();
	private final AtomicReference<String> requestId = new AtomicReference<>();
	private final AtomicReference<String> caller = new AtomicReference<>();
	private final AtomicReference<String> method = new AtomicReference<>();

	@BeforeEach
	void start() throws Exception {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/internal/ai/narratives", exchange -> {
			calls.incrementAndGet();
			method.set(exchange.getRequestMethod());
			requestId.set(exchange.getRequestHeaders().getFirst(RequestIdFilter.HEADER));
			caller.set(exchange.getRequestHeaders().getFirst("X-Internal-Caller"));
			request.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			byte[] body = """
					{"headline":"추정 공제율은 2.0123%입니다.","body":["추정 조건입니다."],
					"limitations":[],"followUpQuestions":["이 추정 조건을 확인할까요?"],"sections":{}}
					""".getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(responseStatus, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.start();
		client = new AiSettlementNarrativeClient("http://127.0.0.1:" + server.getAddress().getPort());
	}

	@AfterEach
	void stop() { server.stop(0); MDC.remove(RequestIdFilter.MDC_KEY); }

	@Test
	void postsMinimalContextToExistingNarrativeRouteAndPreservesTraceAndPrecision() {
		MDC.put(RequestIdFilter.MDC_KEY, "settlement-test-request");
		var response = client.generate(context());
		assertThat(response.followUpQuestions()).containsExactly("이 추정 조건을 확인할까요?");
		assertThat(method.get()).isEqualTo("POST");
		assertThat(requestId.get()).isEqualTo("settlement-test-request");
		assertThat(caller.get()).isEqualTo("financial");
		var json = JsonMapper.builder().build().readTree(request.get());
		assertThat(json.propertyNames()).containsExactlyInAnyOrder("purpose", "sources", "metrics", "settlementReview");
		assertThat(json.path("purpose").asText()).isEqualTo("SETTLEMENT_ASSUMPTION_REVIEW");
		assertThat(json.path("metrics").get(0).path("value").decimalValue()).isEqualByComparingTo("2.0123");
		assertThat(json.path("settlementReview").propertyNames()).containsExactlyInAnyOrder("estimateStatus", "decisionStatus", "dayBasis", "isMock");
		assertThat(json.path("settlementReview").path("isMock").asBoolean()).isTrue();
		assertThat(calls).hasValue(1);
	}

	@Test
	void providerFailureIsNotRetriedOrReplacedWithSampleSuccess() {
		responseStatus = 503;
		assertThatThrownBy(() -> client.generate(context())).isInstanceOf(RuntimeException.class);
		assertThat(calls).hasValue(1);
		assertThat(requestId.get()).isNotBlank();
	}

	private Context context() {
		var date = LocalDate.of(2026, 8, 1);
		return new Context(List.of(new SummaryMetric("EFFECTIVE_DEDUCTION_RATE", "추정 실효 공제율", new BigDecimal("2.0123"),
				MetricUnit.PERCENT, date, date.plusDays(10))), "ESTIMATED", "MODIFIED", "CALENDAR_DAYS", true);
	}
}
