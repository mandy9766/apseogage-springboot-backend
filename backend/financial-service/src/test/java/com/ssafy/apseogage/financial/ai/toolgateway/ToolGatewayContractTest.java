package com.ssafy.apseogage.financial.ai.toolgateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.ai.toolgateway.domain.CapabilityCode;
import com.ssafy.apseogage.financial.ai.toolgateway.domain.CapabilityReason;
import com.ssafy.apseogage.financial.ai.toolgateway.domain.CapabilityStatus;
import com.ssafy.apseogage.financial.ai.toolgateway.domain.SourceType;
import com.ssafy.apseogage.financial.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.financial.ai.toolgateway.domain.ToolOutcome;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import java.util.Arrays;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * 복제한 Tool Gateway 의 <b>계약값</b>을 잠근다 (Spec E2).
 *
 * <p>게이트 기계는 {@code simulation-service} 에서 복제했다. Gradle 모듈이 분리돼 있어
 * 이 테스트에서 simulation 클래스를 import 할 수 없으므로, <b>기대값을 문자 리터럴로 고정</b>한다.
 * 한쪽만 enum 을 늘리면 이 테스트가 실패해 개발자가 다른 쪽을 보게 된다.
 *
 * <p>두 서비스를 실제로 대조하는 것은 {@code docs/reviews/tools/validate-ai-contract-parity.cjs}
 * 가 한다 — 파일 두 개를 텍스트로 읽어 비교한다.
 *
 * <p>{@link ToolCode} 는 서비스마다 다른 것이 정상이므로 비교하지 않는다. 대신 불변식을 검사한다.
 */
class ToolGatewayContractTest {

	private static Stream<String> names(Class<? extends Enum<?>> type) {
		return Arrays.stream(type.getEnumConstants()).map(Enum::name);
	}

	@Nested
	@DisplayName("공개 계약값은 simulation 과 같아야 한다 (프런트가 같은 값으로 분기한다)")
	class PublicContractValues {

		@Test
		@DisplayName("CapabilityReason 6종")
		void capabilityReasonValues() {
			assertThat(names(CapabilityReason.class)).containsExactlyInAnyOrder(
					"EXTERNAL_SOURCE_CONSENT_REQUIRED",
					"CAPABILITY_NOT_INTEGRATED",
					"NO_DATA_AVAILABLE",
					"DATA_SOURCE_DISCONNECTED",
					"DATA_STALE",
					"EXTERNAL_PROVIDER_UNAVAILABLE");
		}

		@Test
		@DisplayName("CapabilityStatus 4종")
		void capabilityStatusValues() {
			assertThat(names(CapabilityStatus.class)).containsExactlyInAnyOrder(
					"AVAILABLE", "DEGRADED", "UNAVAILABLE", "DISABLED_BY_USER");
		}

		@Test
		@DisplayName("CapabilityCode 5종과 sourceType 매핑")
		void capabilityCodeValues() {
			assertThat(names(CapabilityCode.class)).containsExactlyInAnyOrder(
					"PLAN_RESULT_READ", "STORE_FINANCIAL_READ", "COMMERCIAL_AREA_READ",
					// Simulation 과 같은 복제다 (validate-ai-contract-parity). Financial 에는 이 둘을 쓰는 Tool 이 없다.
					"ALERT_READ", "WHAT_IF_SIMULATION");

			assertThat(CapabilityCode.PLAN_RESULT_READ.sourceType()).isEqualTo(SourceType.PLAN);
			assertThat(CapabilityCode.STORE_FINANCIAL_READ.sourceType())
					.isEqualTo(SourceType.STORE);
			assertThat(CapabilityCode.COMMERCIAL_AREA_READ.sourceType())
					.isEqualTo(SourceType.EXTERNAL);
		}

		@Test
		@DisplayName("ToolOutcome 3종")
		void toolOutcomeValues() {
			assertThat(names(ToolOutcome.class))
					.containsExactlyInAnyOrder("SUCCEEDED", "UNAVAILABLE", "FAILED");
		}

		@Test
		@DisplayName("AI 사용량 제한은 공통 RATE_LIMITED 와 별도 코드다 (규약 §8.4)")
		void aiRateLimitedIsSeparate() {
			assertThat(ErrorCode.AI_RATE_LIMITED.status().value()).isEqualTo(429);
			assertThat(ErrorCode.AI_RATE_LIMITED).isNotEqualTo(ErrorCode.RATE_LIMITED);
		}
	}

	@Nested
	@DisplayName("ToolCode 불변식 — financial 고유 목록이어도 규칙은 같다")
	class ToolCodeInvariants {

		@Test
		@DisplayName("financial 은 TWIN_SUMMARY_READ 하나만 허용한다")
		void onlyTwinSummaryRead() {
			assertThat(names(ToolCode.class)).containsExactly("TWIN_SUMMARY_READ");
		}

		@Test
		@DisplayName("어떤 Tool 도 범위를 파라미터로 선언하지 않는다 (FR-AI-016 · NFR-007)")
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
			assertThat(ToolCode.RESERVED_PARAMETERS).containsExactlyInAnyOrder(
					"businessId", "storeId", "userId", "scenarioId",
					"twinVersion", "scenarioVersion");
		}

		@ParameterizedTest
		@DisplayName("쓰기 Tool 이름을 제안해도 거절된다 — Registry 에 없다")
		@ValueSource(strings = {
				"TRANSFER_FUNDS", "ACCOUNT_UPDATE", "TRANSACTION_RECLASSIFY",
				"TWIN_REBUILD", "SCENARIO_ACTIVATE"})
		void rejectsWriteToolNames(String wireName) {
			assertThatThrownBy(() -> ToolCode.resolve(wireName))
					.isInstanceOf(BusinessException.class)
					.extracting(e -> ((BusinessException) e).errorCode())
					.isEqualTo(ErrorCode.VALIDATION_ERROR);
		}

		@ParameterizedTest
		@DisplayName("모르는 이름 · 빈 값 · 대소문자 불일치는 거절된다")
		@ValueSource(strings = {"UNKNOWN_TOOL", "", "   ", "twin_summary_read",
				"TWIN_SUMMARY_READ "})
		void rejectsUnknownNames(String wireName) {
			assertThatThrownBy(() -> ToolCode.resolve(wireName))
					.isInstanceOf(BusinessException.class);
		}

		@Test
		@DisplayName("거절 메시지에 내부 Tool 이름을 나열하지 않는다")
		void doesNotLeakToolNames() {
			assertThatThrownBy(() -> ToolCode.resolve("UNKNOWN_TOOL"))
					.hasMessageNotContaining("TWIN_SUMMARY_READ");
		}

		@Test
		@DisplayName("month 는 YYYY-MM 만 받는다")
		void monthAcceptsYearMonthOnly() {
			ToolCode.Param month = ToolCode.TWIN_SUMMARY_READ.parameter("month").orElseThrow();

			assertThat(month.required()).isTrue();
			assertThat(month.rule().accepts("2026-08")).isTrue();
			assertThat(month.rule().accepts("2026-13")).isFalse();
			assertThat(month.rule().accepts("2026-08-01")).isFalse();
			assertThat(month.rule().accepts("지난달")).isFalse();
			assertThat(month.rule().accepts(null)).isFalse();
		}
	}
}
