package com.ssafy.apseogage.simulation.ai.toolgateway;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.ai.toolgateway.application.ToolCallValidator;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.SanitizedToolCall;
import com.ssafy.apseogage.simulation.ai.toolgateway.domain.ToolCode;
import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** 파라미터 Schema · 값 범위 검증 (AI 경계 가이드 §5). */
class ToolCallValidatorTest {

	private final ToolCallValidator validator = new ToolCallValidator();

	private static SanitizedToolCall call(ToolCode code, Map<String, String> params) {
		return new SanitizedToolCall(code, params, Set.of());
	}

	@Test
	@DisplayName("선언된 파라미터를 모두 채우면 통과한다")
	void acceptsDeclaredParameters() {
		assertThatCode(() -> validator.validate(call(ToolCode.STORE_FINANCIAL_READ,
				Map.of("from", "2026-09-01", "to", "2026-09-30"))))
				.doesNotThrowAnyException();
	}

	@Test
	@DisplayName("파라미터가 없는 Tool 은 빈 Map 으로 통과한다")
	void acceptsToolWithoutParameters() {
		assertThatCode(() -> validator.validate(call(ToolCode.SCENARIO_READ, Map.of())))
				.doesNotThrowAnyException();
	}

	@Test
	@DisplayName("선언되지 않은 파라미터는 거절한다")
	void rejectsUndeclaredParameter() {
		assertThatThrownBy(() -> validator.validate(call(ToolCode.SCENARIO_READ,
				Map.of("limit", "100"))))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.VALIDATION_ERROR);
	}

	@Test
	@DisplayName("필수 파라미터가 없으면 거절한다")
	void rejectsMissingRequiredParameter() {
		assertThatThrownBy(() -> validator.validate(call(ToolCode.STORE_FINANCIAL_READ,
				Map.of("from", "2026-09-01"))))
				.isInstanceOf(BusinessException.class);
	}

	@ParameterizedTest
	@DisplayName("날짜 형식이 아니면 거절한다")
	@ValueSource(strings = {"2026-13-01", "어제", "2026/09/01", "20260901", "", "  "})
	void rejectsNonIsoDate(String value) {
		assertThatThrownBy(() -> validator.validate(call(ToolCode.STORE_FINANCIAL_READ,
				Map.of("from", value, "to", "2026-09-30"))))
				.isInstanceOf(BusinessException.class);
	}

	@Test
	@DisplayName("빈 문자열 파라미터는 거절한다")
	void rejectsBlankValue() {
		assertThatThrownBy(() -> validator.validate(call(ToolCode.COMMERCIAL_AREA_READ,
				Map.of("metric", "   "))))
				.isInstanceOf(BusinessException.class);
	}

	@Test
	@DisplayName("과도하게 긴 값은 거절한다 — 프롬프트·로그 오염을 막는다")
	void rejectsOverlongValue() {
		assertThatThrownBy(() -> validator.validate(call(ToolCode.COMMERCIAL_AREA_READ,
				Map.of("metric", "x".repeat(201)))))
				.isInstanceOf(BusinessException.class);
	}

	@Test
	@DisplayName("거절 메시지에 파라미터 이름과 값을 넣지 않는다")
	void doesNotLeakParameterDetails() {
		assertThatThrownBy(() -> validator.validate(call(ToolCode.STORE_FINANCIAL_READ,
				Map.of("from", "SECRET-VALUE", "to", "2026-09-30"))))
				.hasMessageNotContainingAny("SECRET-VALUE", "from", "to");
	}
}
