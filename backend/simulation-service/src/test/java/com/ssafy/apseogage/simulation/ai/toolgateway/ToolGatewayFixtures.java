package com.ssafy.apseogage.simulation.ai.toolgateway;

import com.ssafy.apseogage.simulation.ai.toolgateway.domain.AiRequestContext;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityCode;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.CapabilityStatus;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ReadOnlyTool;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolBasis;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Tool Gateway 테스트 공통 픽스처.
 *
 * <p>{@code infra/seed/} 가 비어 있고 {@code simulation_result} 에 쓰는 코드도 아직 없다
 * (BE-023). 게이트 기계는 DB 를 타지 않으므로 여기서 인메모리로 만든다.
 */
final class ToolGatewayFixtures {

	static final long USER_ID = 7L;
	static final long BUSINESS_ID = 77L;
	static final long OTHER_BUSINESS_ID = 99L;
	static final long STORE_ID = 42L;
	static final long SCENARIO_ID = 5L;
	static final long TWIN_VERSION = 14L;
	static final long SCENARIO_VERSION = 5L;

	private ToolGatewayFixtures() {
	}

	static ToolBasis basis() {
		return new ToolBasis(TWIN_VERSION, SCENARIO_VERSION);
	}

	/** 내 가게·계획은 쓸 수 있고 외부 상권은 동의하지 않은 기본 대화. */
	static AiRequestContext context() {
		return context(false, allAvailable());
	}

	static AiRequestContext context(boolean allowExternalSources,
			Map<CapabilityCode, CapabilityStatus> capabilities) {
		return new AiRequestContext(USER_ID, BUSINESS_ID, STORE_ID, SCENARIO_ID,
				basis(), allowExternalSources, capabilities);
	}

	static Map<CapabilityCode, CapabilityStatus> allAvailable() {
		Map<CapabilityCode, CapabilityStatus> map = new EnumMap<>(CapabilityCode.class);
		for (CapabilityCode code : CapabilityCode.values()) {
			map.put(code, CapabilityStatus.AVAILABLE);
		}
		return map;
	}

	static Map<CapabilityCode, CapabilityStatus> statuses(CapabilityCode code,
			CapabilityStatus status) {
		Map<CapabilityCode, CapabilityStatus> map = allAvailable();
		map.put(code, status);
		return map;
	}

	/** 지정한 결과를 그대로 돌려주는 Tool. */
	static ReadOnlyTool tool(ToolCode code, Map<String, Object> payload) {
		return new FakeTool(code, () -> payload);
	}

	/** 호출되면 예외를 던지는 Tool. 부분 실패 격리를 검증한다. */
	static ReadOnlyTool failingTool(ToolCode code) {
		return new FakeTool(code, () -> {
			throw new IllegalStateException("조회 실패");
		});
	}

	/** 풀리기 전까지 응답하지 않는 Tool. Timeout 을 검증한다. */
	static ReadOnlyTool blockingTool(ToolCode code, CountDownLatch release) {
		return new FakeTool(code, () -> {
			try {
				release.await(5, TimeUnit.SECONDS);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			return Map.of("late", true);
		});
	}

	private record FakeTool(ToolCode code, Supplier<Map<String, Object>> payload)
			implements ReadOnlyTool {

		@Override
		public Map<String, Object> read(AiRequestContext context, Map<String, String> params) {
			return payload.get();
		}
	}
}
