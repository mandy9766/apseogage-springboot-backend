package com.ssafy.apseogage.simulation.ai.cardrecommendation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.ai.cardrecommendation.application.*;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.domain.*;
import com.ssafy.apseogage.simulation.ai.cardrecommendation.infrastructure.RestRecommendationTwinClient;
import com.ssafy.apseogage.simulation.ai.summary.application.SafetyPolicyGuard;
import com.ssafy.apseogage.simulation.card.infrastructure.StaticCardPresetCatalog;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import com.ssafy.apseogage.simulation.common.web.RequestIdFilter;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class RestRecommendationTwinClientTest {
	private static final TwinBasisPort.Scope SCOPE = new TwinBasisPort.Scope(10, 20, 30);
	private static final String BODY = """
		{"versionNo":14,"businessId":20,"storeId":30,"asOf":"2026-09-08T01:00:00Z",
		 "currentCashBalance":123456,"limitations":["private text"],
		 "recurringFlows":[{"direction":"IN","amount":999,"category":"private category"},
		                   {"direction":"OUT"},{"direction":"OUT"}],
		 "expectedFlows":[{"direction":"IN","sourceType":"SETTLEMENT_FILE","reconciliationStatus":"UNMATCHED"}]}
		""";
	private HttpServer server;
	private RestRecommendationTwinClient client;
	private int status = 200;
	private String body = BODY;
	private final AtomicInteger calls = new AtomicInteger();
	private final AtomicReference<List<String>> headers = new AtomicReference<>();
	private final AtomicReference<String> path = new AtomicReference<>();

	@BeforeEach
	void start() throws Exception {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			calls.incrementAndGet();
			path.set(exchange.getRequestURI().toString());
			var h = exchange.getRequestHeaders();
			headers.set(List.of(h.getFirst("X-User-Id"), h.getFirst("X-Business-Id"),
				h.getFirst("X-Store-Id"), h.getFirst("X-Internal-Caller"), h.getFirst("X-Request-Id")));
			byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().set("Content-Type", "application/json");
			exchange.sendResponseHeaders(status, bytes.length);
			exchange.getResponseBody().write(bytes);
			exchange.close();
		});
		server.start();
		client = new RestRecommendationTwinClient("http://127.0.0.1:" + server.getAddress().getPort());
		MDC.put(RequestIdFilter.MDC_KEY, "card10-test");
	}

	@AfterEach
	void stop() { server.stop(0); MDC.remove(RequestIdFilter.MDC_KEY); }

	private CardRecommendationService service(RecommendationNarrator narrator) {
		return new CardRecommendationService(new CardRecommendationAssembler(new StaticCardPresetCatalog()),
			new RecommendationTextGuard(), new SafetyPolicyGuard(), Optional.of(client), Optional.of(narrator));
	}

	private CardRecommendationInput input() {
		return new CardRecommendationInput(null, "광고 늘리기", List.of(), 14, false);
	}

	@Test
	@DisplayName("한 번 조회해 시점과 사실을 함께 얻고, 금융 수치는 프롬프트에 닿지 않는다")
	void oneVerifiedSnapshotReachesNarratorWithoutFinancialValues() {
		AtomicReference<CardRecommendationSafeContext> safe = new AtomicReference<>();
		CardRecommendation result = service(context -> {
			safe.set(context);
			return List.of(new RecommendationSuggestion("주문이 늘 수 있어요", "광고로 가게를 알릴 수 있어요",
				"REVENUE_RATE_CHANGE", "INCREASE", "BASELINE_REVENUE", "STORE_TWIN:HAS_SETTLEMENT_FLOW", List.of()));
		}).recommend(SCOPE, input());
		assertThat(result.available()).isTrue();
		assertThat(result.basis()).isEqualTo(new RecommendationBasis(14, Instant.parse("2026-09-08T01:00:00Z")));
		assertThat(calls.get()).isEqualTo(1);
		assertThat(path.get()).isEqualTo("/internal/twins/20/versions/14");
		assertThat(headers.get()).containsExactly("10", "20", "30", "simulation-service", "card10-test");
		assertThat(safe.get().twinFacts()).containsExactly("HAS_RECURRING_INFLOW", "HAS_RECURRING_OUTFLOW", "HAS_SETTLEMENT_FLOW");
		assertThat(safe.get().toString()).doesNotContain("123456", "999", "private");
	}

	@ParameterizedTest
	@ValueSource(strings = {"\"storeId\":31", "\"storeId\":null", "\"businessId\":21", "\"versionNo\":15", "\"asOf\":null"})
	@DisplayName("범위·버전·시점이 어긋나면 AI 를 부르지 않는다 — 근거 없는 추천을 만들지 않는다")
	void rejectsWrongScopeOrUnverifiedBasis(String replacement) {
		String field = replacement.substring(0, replacement.indexOf(':'));
		body = BODY.replaceAll(field + ":[^,]+", replacement);
		AtomicInteger narrated = new AtomicInteger();
		assertThatThrownBy(() -> service(context -> { narrated.incrementAndGet(); return List.of(); })
			.recommend(SCOPE, input())).isInstanceOf(BusinessException.class);
		assertThat(narrated.get()).isZero();
	}

	@Test
	@DisplayName("없는 Twin 은 404 이고 AI 에 닿지 않는다 — 남의 범위와 구분해 알려주지 않는다")
	void missingTwinIs404AndNeverCallsAi() {
		status = 404;
		assertThatThrownBy(() -> service(context -> { throw new AssertionError("AI must not run"); })
			.recommend(SCOPE, input())).isInstanceOfSatisfying(BusinessException.class,
				e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));
	}

	@Test
	@DisplayName("준비 미완료(409)는 UNAVAILABLE 이고 근거 시점을 지어내지 않는다")
	void notReadyIsUnavailableWithoutInventingBasis() {
		status = 409;
		CardRecommendation result = service(context -> { throw new AssertionError("AI must not run"); })
			.recommend(SCOPE, input());
		assertThat(result.available()).isFalse();
		assertThat(result.basis()).isNull();
	}

	@ParameterizedTest
	@ValueSource(ints = {401, 403, 429, 500, 503})
	@DisplayName("상류의 어떤 실패도 503 이다 — 상태 코드를 그대로 올리지 않는다")
	void upstreamFailureIs503(int failure) {
		status = failure;
		assertThatThrownBy(() -> client.fetch(SCOPE, 14)).isInstanceOfSatisfying(BusinessException.class,
			e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));
	}

	@Test
	@DisplayName("연결 실패도 503 이다")
	void connectionFailureIs503() {
		server.stop(0);
		assertThatThrownBy(() -> client.fetch(SCOPE, 14)).isInstanceOfSatisfying(BusinessException.class,
			e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));
	}

	@Test
	@DisplayName("범위가 비면 Financial 을 부르지 않는다 — fail-closed")
	void noUserNeverCallsFinancial() {
		assertThatThrownBy(() -> client.fetch(new TwinBasisPort.Scope(0, 20, 30), 14))
			.isInstanceOf(BusinessException.class);
		assertThat(calls.get()).isZero();
	}

	@Test
	@DisplayName("대사가 끝났거나 출처가 다른 유입은 정산 근거가 아니다")
	void matchedAndUnrelatedFlowsAreNotSettlementEvidence() {
		body = BODY.replace("UNMATCHED", "MATCHED");
		assertThat(client.fetch(SCOPE, 14).orElseThrow().facts()).doesNotContain("HAS_SETTLEMENT_FLOW");
		body = BODY.replace("SETTLEMENT_FILE", "BANK");
		assertThat(client.fetch(SCOPE, 14).orElseThrow().facts()).doesNotContain("HAS_SETTLEMENT_FLOW");
	}

	@Test
	@DisplayName("Financial 설정이 비면 포트가 없다 — 미연동 경로가 그대로 살아 있다")
	void emptyFinancialConfigurationKeepsPortOptional() {
		new ApplicationContextRunner().withUserConfiguration(RestRecommendationTwinClient.class)
			.withPropertyValues("apseogage.financial.base-url=")
			.run(context -> assertThat(context).doesNotHaveBean(TwinBasisPort.class));
		new ApplicationContextRunner().withUserConfiguration(RestRecommendationTwinClient.class)
			.withPropertyValues("apseogage.financial.base-url=http://localhost:8081")
			.run(context -> assertThat(context).hasSingleBean(TwinBasisPort.class));
	}
}
