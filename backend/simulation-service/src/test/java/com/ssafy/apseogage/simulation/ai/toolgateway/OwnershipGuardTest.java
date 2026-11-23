package com.ssafy.apseogage.simulation.ai.toolgateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.simulation.ai.toolgateway.application.OwnershipGuard;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.SanitizedToolCall;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCallRequest;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 범위 폐기 (FR-AI-016 인수조건, NFR-007).
 *
 * <p>"답변은 권한이 확인된 현재 사업장의 조회 Tool 결과만 사용하고
 * 다른 사업장 데이터가 섞이지 않는다."
 */
class OwnershipGuardTest {

	private final OwnershipGuard guard = new OwnershipGuard();

	@Test
	@DisplayName("LLM 이 다른 businessId 를 제안하면 버리고 컨텍스트 값으로 실행한다")
	void dropsProposedBusinessId() {
		Map<String, String> proposed = new LinkedHashMap<>();
		proposed.put("businessId", String.valueOf(ToolGatewayFixtures.OTHER_BUSINESS_ID));
		proposed.put("from", "2026-09-01");
		proposed.put("to", "2026-09-30");

		SanitizedToolCall call = guard.enforce(ToolGatewayFixtures.context(),
				ToolCallRequest.of(ToolCode.STORE_FINANCIAL_READ, proposed));

		assertThat(call.parameters())
				.as("범위는 파라미터로 넘어가지 않는다")
				.containsOnlyKeys("from", "to");
		assertThat(call.droppedParameters()).containsExactly("businessId");
	}

	@Test
	@DisplayName("범위·기준 버전 예약 이름을 모두 버린다")
	void dropsEveryReservedParameter() {
		Map<String, String> proposed = new LinkedHashMap<>();
		for (String reserved : ToolCode.RESERVED_PARAMETERS) {
			proposed.put(reserved, "1");
		}
		proposed.put("metric", "footTraffic");

		SanitizedToolCall call = guard.enforce(ToolGatewayFixtures.context(),
				ToolCallRequest.of(ToolCode.COMMERCIAL_AREA_READ, proposed));

		assertThat(call.parameters()).containsOnlyKeys("metric");
		assertThat(call.droppedParameters())
				.containsExactlyInAnyOrderElementsOf(ToolCode.RESERVED_PARAMETERS);
	}

	@Test
	@DisplayName("예약 이름이 없으면 파라미터를 그대로 둔다")
	void keepsNonReservedParameters() {
		SanitizedToolCall call = guard.enforce(ToolGatewayFixtures.context(),
				ToolCallRequest.of(ToolCode.STORE_FINANCIAL_READ,
						Map.of("from", "2026-09-01", "to", "2026-09-30")));

		assertThat(call.parameters()).containsExactlyInAnyOrderEntriesOf(
				Map.of("from", "2026-09-01", "to", "2026-09-30"));
		assertThat(call.droppedAny()).isFalse();
	}

	@Test
	@DisplayName("파라미터가 없는 Tool 도 통과한다")
	void handlesToolWithoutParameters() {
		SanitizedToolCall call = guard.enforce(ToolGatewayFixtures.context(),
				ToolCallRequest.of(ToolCode.SCENARIO_READ));

		assertThat(call.parameters()).isEmpty();
		assertThat(call.droppedAny()).isFalse();
	}
}
