package com.ssafy.apseogage.simulation.ai.toolgateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Allowlist 강제 (FR-AI-020, AI 경계 가이드 §5).
 *
 * <p>{@code ToolCode.resolve} 는 LLM 이 제안한 문자열이 Tool 이 되는 유일한 경계다.
 * 여기가 뚫리면 뒤의 Guard 를 아무리 쌓아도 의미가 없다.
 */
class ToolCodeResolveTest {

	@Nested
	@DisplayName("FR-AI-020 — 등록되지 않은 이름은 실행되지 않는다")
	class Allowlist {

		@Test
		@DisplayName("등록된 Tool 이름은 해석된다")
		void resolvesRegisteredTool() {
			assertThat(ToolCode.resolve("SCENARIO_READ")).isEqualTo(ToolCode.SCENARIO_READ);
		}

		@ParameterizedTest
		@DisplayName("쓰기 Tool 이름을 제안해도 거절된다 — Registry 에 없다")
		@ValueSource(strings = {
				"SCENARIO_ACTIVATE", "CARD_UPDATE", "TRANSFER_FUNDS",
				"ACCOUNT_UPDATE", "TRANSACTION_RECLASSIFY"})
		void rejectsWriteToolNames(String wireName) {
			assertThatThrownBy(() -> ToolCode.resolve(wireName))
					.isInstanceOf(BusinessException.class)
					.extracting(e -> ((BusinessException) e).errorCode())
					.isEqualTo(ErrorCode.VALIDATION_ERROR);
		}

		@ParameterizedTest
		@DisplayName("모르는 이름 · 빈 값 · 소문자는 거절된다")
		@ValueSource(strings = {"UNKNOWN_TOOL", "", "   ", "scenario_read", "SCENARIO_READ "})
		void rejectsUnknownNames(String wireName) {
			assertThatThrownBy(() -> ToolCode.resolve(wireName))
					.isInstanceOf(BusinessException.class);
		}

		@Test
		@DisplayName("null 도 거절된다")
		void rejectsNull() {
			assertThatThrownBy(() -> ToolCode.resolve(null))
					.isInstanceOf(BusinessException.class);
		}

		@Test
		@DisplayName("거절 메시지에 내부 Tool 이름을 나열하지 않는다 (AI-10)")
		void doesNotLeakToolNames() {
			assertThatThrownBy(() -> ToolCode.resolve("UNKNOWN_TOOL"))
					.hasMessageNotContainingAny("SCENARIO_READ", "SIMULATION_RESULT_READ",
							"STORE_FINANCIAL_READ", "COMMERCIAL_AREA_READ");
		}
	}

	@Nested
	@DisplayName("FR-AI-016 · NFR-007 — 범위는 파라미터로 받지 않는다")
	class ScopeIsNotAParameter {

		@Test
		@DisplayName("어떤 Tool 도 businessId · storeId · scenarioId 를 선언하지 않는다")
		void noToolDeclaresScopeParameters() {
			for (ToolCode code : ToolCode.values()) {
				assertThat(code.parameterIndex().keySet())
						.as("%s 가 범위를 파라미터로 선언하면 LLM 이 그 값을 고를 수 있다", code)
						.doesNotContainAnyElementsOf(ToolCode.RESERVED_PARAMETERS);
			}
		}

		@Test
		@DisplayName("예약 이름에 범위와 기준 버전이 모두 들어 있다")
		void reservedParametersCoverScopeAndBasis() {
			assertThat(ToolCode.RESERVED_PARAMETERS).contains(
					"businessId", "storeId", "userId", "scenarioId",
					"twinVersion", "scenarioVersion");
		}
	}
}
