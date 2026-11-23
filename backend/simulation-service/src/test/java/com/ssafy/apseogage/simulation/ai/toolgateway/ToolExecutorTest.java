package com.ssafy.apseogage.simulation.ai.toolgateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.ai.toolgateway.application.BasisGuard;
import com.ssafy.apseogage.simulation.ai.toolgateway.application.CapabilityGate;
import com.ssafy.apseogage.simulation.ai.toolgateway.application.OwnershipGuard;
import com.ssafy.apseogage.simulation.ai.toolgateway.application.ToolAuditLogger;
import com.ssafy.apseogage.simulation.ai.toolgateway.application.ToolCallValidator;
import com.ssafy.apseogage.simulation.ai.toolgateway.application.ToolExecutionPolicy;
import com.ssafy.apseogage.simulation.ai.toolgateway.application.ToolExecutor;
import com.ssafy.apseogage.simulation.ai.toolgateway.application.ToolRegistry;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityReason;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityStatus;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ReadOnlyTool;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolBasis;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCallRequest;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolOutcome;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolResult;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Tool Gateway 의 실행과 거절 경로.
 *
 * <p>Spec {@code docs/specs/2026-09-08-ai-tool-gateway.md} 의 테스트 기준을 그대로 검증한다.
 * DB · Spring 컨텍스트를 쓰지 않으므로 Docker 없이 돈다.
 */
class ToolExecutorTest {

	private final List<ToolExecutor> created = new ArrayList<>();

	@AfterEach
	void closeExecutors() {
		created.forEach(ToolExecutor::shutdown);
		created.clear();
	}

	private ToolExecutor executor(ReadOnlyTool... tools) {
		return executor(ToolExecutionPolicy.defaults(), tools);
	}

	private ToolExecutor executor(ToolExecutionPolicy policy, ReadOnlyTool... tools) {
		ToolExecutor executor = new ToolExecutor(new OwnershipGuard(), new ToolCallValidator(),
				new BasisGuard(), new CapabilityGate(), new ToolRegistry(List.of(tools)),
				new ToolAuditLogger(), policy);
		created.add(executor);
		return executor;
	}

	/** 호출 횟수를 세는 Tool. "호출하지 않았다"를 검증하려면 세야 한다. */
	private record CountingTool(ToolCode code, AtomicInteger calls, Map<String, Object> payload)
			implements ReadOnlyTool {

		static CountingTool of(ToolCode code) {
			return new CountingTool(code, new AtomicInteger(), Map.of("value", 1_420_000L));
		}

		@Override
		public Map<String, Object> read(AiRequestContext context, Map<String, String> params) {
			calls.incrementAndGet();
			return payload;
		}
	}

	@Nested
	@DisplayName("정상 흐름")
	class HappyPath {

		@Test
		@DisplayName("두 Tool 을 함께 요청하면 결과가 요청 순서대로 Tool 별로 구분된다")
		void returnsResultsPerToolInRequestOrder() {
			ToolExecutor executor = executor(
					ToolGatewayFixtures.tool(ToolCode.SCENARIO_READ, Map.of("name", "겨울 확장 계획")),
					ToolGatewayFixtures.tool(ToolCode.SIMULATION_RESULT_READ,
							Map.of("minimumBalance", 1_420_000L)));

			List<ToolResult> results = executor.execute(ToolGatewayFixtures.context(), List.of(
					ToolCallRequest.of(ToolCode.SCENARIO_READ),
					ToolCallRequest.of(ToolCode.SIMULATION_RESULT_READ)));

			assertThat(results).hasSize(2);
			assertThat(results).extracting(ToolResult::toolCode)
					.containsExactly(ToolCode.SCENARIO_READ, ToolCode.SIMULATION_RESULT_READ);
			assertThat(results).allMatch(ToolResult::usable);
			assertThat(results.get(1).payload()).containsEntry("minimumBalance", 1_420_000L);
		}

		@Test
		@DisplayName("내부 Tool 2개가 같은 공개 capability 로 매핑된다 (AI-10)")
		void mapsInternalToolsToPublicCapability() {
			ToolExecutor executor = executor(
					ToolGatewayFixtures.tool(ToolCode.SCENARIO_READ, Map.of("name", "계획")),
					ToolGatewayFixtures.tool(ToolCode.SIMULATION_RESULT_READ, Map.of("v", 1L)));

			List<ToolResult> results = executor.execute(ToolGatewayFixtures.context(), List.of(
					ToolCallRequest.of(ToolCode.SCENARIO_READ),
					ToolCallRequest.of(ToolCode.SIMULATION_RESULT_READ)));

			assertThat(results).extracting(ToolResult::capability)
					.containsOnly(CapabilityCode.PLAN_RESULT_READ);
		}

		@Test
		@DisplayName("결과마다 조회에 사용한 기준 버전이 붙는다 (FR-AI-014)")
		void stampsBasisOnEveryResult() {
			ToolExecutor executor = executor(
					ToolGatewayFixtures.tool(ToolCode.SCENARIO_READ, Map.of("name", "계획")));

			List<ToolResult> results = executor.execute(ToolGatewayFixtures.context(),
					List.of(ToolCallRequest.of(ToolCode.SCENARIO_READ)));

			assertThat(results.getFirst().basis())
					.isEqualTo(ToolGatewayFixtures.basis());
		}

		@Test
		@DisplayName("요청이 없으면 빈 결과다")
		void returnsEmptyForNoRequest() {
			assertThat(executor().execute(ToolGatewayFixtures.context(), List.of())).isEmpty();
		}
	}

	@Nested
	@DisplayName("거절 — 실행 전에 막는다")
	class Rejection {

		@Test
		@DisplayName("고정 기준 버전과 다른 expectedBasis 는 VERSION_CONFLICT 다")
		void rejectsBasisMismatch() {
			CountingTool tool = CountingTool.of(ToolCode.SCENARIO_READ);
			ToolExecutor executor = executor(tool);

			ToolCallRequest stale = new ToolCallRequest(ToolCode.SCENARIO_READ, Map.of(),
					new ToolBasis(ToolGatewayFixtures.TWIN_VERSION - 1,
							ToolGatewayFixtures.SCENARIO_VERSION));

			assertThatThrownBy(() -> executor.execute(ToolGatewayFixtures.context(), List.of(stale)))
					.isInstanceOf(BusinessException.class)
					.extracting(e -> ((BusinessException) e).errorCode())
					.isEqualTo(ErrorCode.VERSION_CONFLICT);

			assertThat(tool.calls()).hasValue(0);
		}

		@Test
		@DisplayName("같은 기준 버전을 주장하면 통과한다")
		void acceptsMatchingBasis() {
			ToolExecutor executor = executor(
					ToolGatewayFixtures.tool(ToolCode.SCENARIO_READ, Map.of("name", "계획")));

			ToolCallRequest fresh = new ToolCallRequest(ToolCode.SCENARIO_READ, Map.of(),
					ToolGatewayFixtures.basis());

			assertThat(executor.execute(ToolGatewayFixtures.context(), List.of(fresh)))
					.singleElement()
					.matches(ToolResult::usable);
		}

		@Test
		@DisplayName("배치 안의 한 요청이 Schema 위반이면 어떤 Tool 도 실행되지 않는다")
		void validatesWholeBatchBeforeExecuting() {
			CountingTool valid = CountingTool.of(ToolCode.SCENARIO_READ);
			CountingTool invalid = CountingTool.of(ToolCode.STORE_FINANCIAL_READ);
			ToolExecutor executor = executor(valid, invalid);

			assertThatThrownBy(() -> executor.execute(ToolGatewayFixtures.context(), List.of(
					ToolCallRequest.of(ToolCode.SCENARIO_READ),
					ToolCallRequest.of(ToolCode.STORE_FINANCIAL_READ, Map.of("from", "어제")))))
					.isInstanceOf(BusinessException.class);

			assertThat(valid.calls()).as("검증은 조회 전에 끝난다").hasValue(0);
			assertThat(invalid.calls()).hasValue(0);
		}

		@Test
		@DisplayName("LLM 이 제안한 businessId 는 버려지고 컨텍스트 범위로 실행된다")
		void executesWithContextScopeOnly() {
			CountingTool tool = CountingTool.of(ToolCode.STORE_FINANCIAL_READ);
			ToolExecutor executor = executor(tool);

			List<ToolResult> results = executor.execute(ToolGatewayFixtures.context(),
					List.of(ToolCallRequest.of(ToolCode.STORE_FINANCIAL_READ, Map.of(
							"businessId", String.valueOf(ToolGatewayFixtures.OTHER_BUSINESS_ID),
							"from", "2026-09-01",
							"to", "2026-09-30"))));

			assertThat(results).singleElement().matches(ToolResult::usable);
			assertThat(tool.calls()).as("거절이 아니라 폐기다 — 정상 실행된다").hasValue(1);
		}
	}

	@Nested
	@DisplayName("비가용 — 호출하지 않고 이유를 남긴다")
	class Unavailable {

		@Test
		@DisplayName("외부 자료에 동의하지 않으면 외부 Tool 을 호출하지 않는다 (FR-AI-017)")
		void doesNotCallExternalToolWithoutConsent() {
			CountingTool external = CountingTool.of(ToolCode.COMMERCIAL_AREA_READ);
			ToolExecutor executor = executor(external);

			List<ToolResult> results = executor.execute(ToolGatewayFixtures.context(),
					List.of(ToolCallRequest.of(ToolCode.COMMERCIAL_AREA_READ,
							Map.of("metric", "footTraffic"))));

			assertThat(results).singleElement()
					.satisfies(r -> {
						assertThat(r.outcome()).isEqualTo(ToolOutcome.UNAVAILABLE);
						assertThat(r.warning().code())
								.isEqualTo(CapabilityReason.EXTERNAL_SOURCE_CONSENT_REQUIRED);
					});
			assertThat(external.calls()).hasValue(0);
		}

		@Test
		@DisplayName("동의했고 가용하면 외부 Tool 을 호출한다")
		void callsExternalToolWithConsent() {
			ToolExecutor executor = executor(ToolGatewayFixtures.tool(
					ToolCode.COMMERCIAL_AREA_READ, Map.of("footTraffic", 1200L)));

			AiRequestContext consented = ToolGatewayFixtures.context(true,
					ToolGatewayFixtures.allAvailable());

			assertThat(executor.execute(consented, List.of(ToolCallRequest.of(
					ToolCode.COMMERCIAL_AREA_READ, Map.of("metric", "footTraffic")))))
					.singleElement()
					.matches(ToolResult::usable);
		}

		@Test
		@DisplayName("capability 가 UNAVAILABLE 이면 호출하지 않는다")
		void doesNotCallUnavailableCapability() {
			CountingTool tool = CountingTool.of(ToolCode.SCENARIO_READ);
			ToolExecutor executor = executor(tool);

			AiRequestContext blocked = ToolGatewayFixtures.context(false,
					ToolGatewayFixtures.statuses(CapabilityCode.PLAN_RESULT_READ,
							CapabilityStatus.UNAVAILABLE));

			assertThat(executor.execute(blocked, List.of(ToolCallRequest.of(ToolCode.SCENARIO_READ))))
					.singleElement()
					.satisfies(r -> assertThat(r.outcome()).isEqualTo(ToolOutcome.UNAVAILABLE));
			assertThat(tool.calls()).hasValue(0);
		}

		@Test
		@DisplayName("구현체가 없으면 CAPABILITY_NOT_INTEGRATED 다 — 기동은 실패하지 않는다")
		void reportsNotIntegratedWhenImplementationMissing() {
			ToolExecutor executor = executor();

			assertThat(executor.execute(ToolGatewayFixtures.context(),
					List.of(ToolCallRequest.of(ToolCode.SCENARIO_READ))))
					.singleElement()
					.satisfies(r -> {
						assertThat(r.outcome()).isEqualTo(ToolOutcome.UNAVAILABLE);
						assertThat(r.warning().code())
								.isEqualTo(CapabilityReason.CAPABILITY_NOT_INTEGRATED);
					});
		}

		@Test
		@DisplayName("DEGRADED 는 호출하고 DATA_STALE 경고를 함께 준다")
		void callsDegradedCapabilityWithWarning() {
			ToolExecutor executor = executor(
					ToolGatewayFixtures.tool(ToolCode.SCENARIO_READ, Map.of("name", "계획")));

			AiRequestContext degraded = ToolGatewayFixtures.context(false,
					ToolGatewayFixtures.statuses(CapabilityCode.PLAN_RESULT_READ,
							CapabilityStatus.DEGRADED));

			assertThat(executor.execute(degraded, List.of(ToolCallRequest.of(ToolCode.SCENARIO_READ))))
					.singleElement()
					.satisfies(r -> {
						assertThat(r.outcome()).isEqualTo(ToolOutcome.SUCCEEDED);
						assertThat(r.warning().code()).isEqualTo(CapabilityReason.DATA_STALE);
					});
		}
	}

	@Nested
	@DisplayName("부분 실패 — 전체를 실패시키지 않는다 (AI-11)")
	class PartialFailure {

		@Test
		@DisplayName("한 Tool 이 예외를 던져도 다른 Tool 결과는 유지된다")
		void isolatesFailingTool() {
			ToolExecutor executor = executor(
					ToolGatewayFixtures.tool(ToolCode.SCENARIO_READ, Map.of("name", "계획")),
					ToolGatewayFixtures.failingTool(ToolCode.SIMULATION_RESULT_READ));

			List<ToolResult> results = executor.execute(ToolGatewayFixtures.context(), List.of(
					ToolCallRequest.of(ToolCode.SCENARIO_READ),
					ToolCallRequest.of(ToolCode.SIMULATION_RESULT_READ)));

			assertThat(results).hasSize(2);
			assertThat(results.getFirst().usable()).isTrue();
			assertThat(results.get(1).outcome()).isEqualTo(ToolOutcome.FAILED);
			assertThat(results.get(1).warning().retryable()).isTrue();
		}

		@Test
		@DisplayName("조회 결과 0건은 오류가 아니라 NO_DATA_AVAILABLE 이다")
		void treatsEmptyResultAsWarningNotError() {
			ToolExecutor executor = executor(
					ToolGatewayFixtures.tool(ToolCode.SCENARIO_READ, Map.of()));

			assertThat(executor.execute(ToolGatewayFixtures.context(),
					List.of(ToolCallRequest.of(ToolCode.SCENARIO_READ))))
					.singleElement()
					.satisfies(r -> {
						assertThat(r.outcome()).isEqualTo(ToolOutcome.SUCCEEDED);
						assertThat(r.warning().code())
								.isEqualTo(CapabilityReason.NO_DATA_AVAILABLE);
						assertThat(r.warning().retryable()).isFalse();
					});
		}

		@Test
		@DisplayName("payload 에 null 값이 있어도 터지지 않는다 — null 은 '발생하지 않음'이다")
		void acceptsNullValuesInPayload() {
			// firstCashGapAt 이 null 이면 자금 부족이 없다는 뜻이다 (FR-SIM-009).
			// Map.copyOf 로 감싸면 이 정상 결과가 NPE 가 된다.
			Map<String, Object> withNulls = new java.util.LinkedHashMap<>();
			withNulls.put("minimumBalance", 1_420_000L);
			withNulls.put("firstCashGapAt", null);
			withNulls.put("cashGapRecoveryAt", null);

			ToolExecutor executor = executor(
					ToolGatewayFixtures.tool(ToolCode.SIMULATION_RESULT_READ, withNulls));

			assertThat(executor.execute(ToolGatewayFixtures.context(),
					List.of(ToolCallRequest.of(ToolCode.SIMULATION_RESULT_READ))))
					.singleElement()
					.satisfies(r -> {
						assertThat(r.usable()).isTrue();
						assertThat(r.payload()).containsEntry("firstCashGapAt", null);
						assertThat(r.payload()).containsEntry("minimumBalance", 1_420_000L);
					});
		}

		@Test
		@DisplayName("파라미터 값이 null 이면 500 이 아니라 거절이다")
		void rejectsNullParameterValueCleanly() {
			Map<String, String> withNull = new java.util.LinkedHashMap<>();
			withNull.put("from", null);
			withNull.put("to", "2026-09-30");

			ToolExecutor executor = executor(
					ToolGatewayFixtures.tool(ToolCode.STORE_FINANCIAL_READ, Map.of("v", 1L)));

			assertThatThrownBy(() -> executor.execute(ToolGatewayFixtures.context(),
					List.of(ToolCallRequest.of(ToolCode.STORE_FINANCIAL_READ, withNull))))
					.isInstanceOf(BusinessException.class)
					.extracting(e -> ((BusinessException) e).errorCode())
					.isEqualTo(ErrorCode.VALIDATION_ERROR);
		}

		@Test
		@DisplayName("Timeout 은 FAILED 로 격리되고 다른 Tool 을 막지 않는다")
		void isolatesTimeout() throws InterruptedException {
			CountDownLatch release = new CountDownLatch(1);
			ToolExecutionPolicy impatient = new ToolExecutionPolicy(4, 32, Duration.ofMillis(80));

			ToolExecutor executor = executor(impatient,
					ToolGatewayFixtures.tool(ToolCode.SCENARIO_READ, Map.of("name", "계획")),
					ToolGatewayFixtures.blockingTool(ToolCode.SIMULATION_RESULT_READ, release));

			try {
				List<ToolResult> results = executor.execute(ToolGatewayFixtures.context(), List.of(
						ToolCallRequest.of(ToolCode.SCENARIO_READ),
						ToolCallRequest.of(ToolCode.SIMULATION_RESULT_READ)));

				assertThat(results.getFirst().usable()).isTrue();
				assertThat(results.get(1).outcome()).isEqualTo(ToolOutcome.FAILED);
			} finally {
				release.countDown();
			}
		}
	}

	/**
	 * {@code requestId} 가 Tool 실행 스레드까지 따라간다 ({@code S15P21A308-341}).
	 *
	 * <p>{@code FR-AI-015} 는 "단계별 상태·지연·오류를 <b>요청 ID로</b> 확인한다"고 하고
	 * {@code NFR-024} 의 검증 방법은 "requestId로 로그 연결"이다. Tool 은 풀 스레드에서
	 * 돌고 MDC 는 스레드 로컬이라, 옮기지 않으면 <b>정작 오래 걸린 그 단계의 로그에만</b>
	 * requestId 가 없다.
	 *
	 * <p>{@code ToolExecutor.submit} 이 이미 옮기고 있었지만 검증이 없었다. 로그 패턴이
	 * 없던 동안에는 어차피 아무 데도 안 찍혔으므로 지워져도 아무도 몰랐다
	 * ({@code RequestIdLoggingTest} 참고).
	 */
	@Nested
	@DisplayName("추적 (FR-AI-015 · NFR-024)")
	class Traceability {

		private static final String REQUEST_ID = "req-tool-exec-1";

		@AfterEach
		void clearMdc() {
			org.slf4j.MDC.clear();
		}

		/** 실행 스레드에서 본 MDC 값을 기록하는 Tool. */
		private record MdcProbe(ToolCode code, java.util.concurrent.atomic.AtomicReference<String> seen)
				implements ReadOnlyTool {

			@Override
			public Map<String, Object> read(AiRequestContext context, Map<String, String> params) {
				seen.set(org.slf4j.MDC.get(
						com.ssafy.apseogage.simulation.common.web.RequestIdFilter.MDC_KEY));
				return Map.of("value", 1L);
			}
		}

		@Test
		@DisplayName("Tool 실행 스레드가 호출자의 requestId 를 본다")
		void requestIdCrossesTheThreadBoundary() {
			var seen = new java.util.concurrent.atomic.AtomicReference<String>();
			ToolExecutor executor = executor(new MdcProbe(ToolCode.SCENARIO_READ, seen));

			org.slf4j.MDC.put(
					com.ssafy.apseogage.simulation.common.web.RequestIdFilter.MDC_KEY, REQUEST_ID);
			executor.execute(ToolGatewayFixtures.context(),
					List.of(ToolCallRequest.of(ToolCode.SCENARIO_READ)));

			assertThat(seen.get())
					.as("여기가 끊기면 가장 느린 단계의 로그에만 requestId 가 없다")
					.isEqualTo(REQUEST_ID);
		}

		@Test
		@DisplayName("풀 스레드에 앞 요청의 requestId 가 남지 않는다")
		void poolThreadDoesNotLeakPreviousRequestId() {
			var seen = new java.util.concurrent.atomic.AtomicReference<String>();
			// 스레드 1개짜리 풀 — 두 요청이 반드시 같은 스레드를 쓴다.
			ToolExecutor executor = executor(
					new ToolExecutionPolicy(1, 8, Duration.ofSeconds(2)),
					new MdcProbe(ToolCode.SCENARIO_READ, seen));

			org.slf4j.MDC.put(
					com.ssafy.apseogage.simulation.common.web.RequestIdFilter.MDC_KEY, REQUEST_ID);
			executor.execute(ToolGatewayFixtures.context(),
					List.of(ToolCallRequest.of(ToolCode.SCENARIO_READ)));

			// 필터를 타지 않은 다음 호출 — 앞 요청의 ID 를 물려받으면 로그가 남의 것이 된다.
			org.slf4j.MDC.clear();
			executor.execute(ToolGatewayFixtures.context(),
					List.of(ToolCallRequest.of(ToolCode.SCENARIO_READ)));

			assertThat(seen.get()).isNull();
		}
	}
}
