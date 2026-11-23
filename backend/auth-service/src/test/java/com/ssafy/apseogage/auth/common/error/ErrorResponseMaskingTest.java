package com.ssafy.apseogage.auth.common.error;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * 오류 응답이 사용자가 보낸 값을 되비칠 때 개인정보는 가린다 (NFR-008 · BE-040-2).
 *
 * <p><b>왜 이 테스트가 있나.</b> 마스킹 여부를 <b>필드 이름</b>으로 판정하는데, 그 목록은
 * 코드 한 줄이라 누구든 조용히 줄일 수 있다. 목록에서 항목을 빼면 그 종류의 값이 오류
 * 본문으로 새어 나가는데, 다른 테스트는 전부 그대로 통과한다.
 *
 * <p>지금 이메일·연락처에 Bean Validation 이 걸린 DTO 는 없어서 <b>실제로 새고 있지는
 * 않다.</b> 이 테스트는 그 필드에 검증이 붙는 순간을 대비한 예방선이다 — 목록에 없어서
 * 새는 쪽이, 목록이 넓어서 과잉 마스킹되는 쪽보다 나쁘다.
 */
class ErrorResponseMaskingTest {

	private static final Instant NOW = Instant.parse("2026-09-18T00:00:00Z");

	private final GlobalExceptionHandler handler =
			new GlobalExceptionHandler(Clock.fixed(NOW, ZoneOffset.UTC));

	@ParameterizedTest(name = "{0} 값은 가린다")
	@ValueSource(strings = {
			"email", "userEmail", "ownerEmail",
			"phone", "phoneNumber", "mobile",
			"contact", "contactNumber",
			"password", "accessToken", "accountNumber", "clientSecret",
	})
	@DisplayName("개인정보·자격증명 필드의 거부된 값은 응답에 담지 않는다")
	void masksSensitiveFieldValues(String field) {
		String raw = "owner@example.com";

		Object echoed = rejectedValueOf(field, raw);

		assertThat(echoed).as("%s 의 값이 그대로 나가면 안 된다", field).isEqualTo("***");
	}

	@ParameterizedTest(name = "{0} 값은 그대로 준다")
	@CsvSource({
			"businessId, biz_01JAV8Q3M7XKPZ9WY2RTBCDEF",
			"page, -1",
			"size, 9999",
	})
	@DisplayName("민감하지 않은 필드는 무엇이 틀렸는지 보이도록 값을 남긴다")
	void keepsNonSensitiveFieldValues(String field, String raw) {
		Object echoed = rejectedValueOf(field, raw);

		assertThat(echoed).isEqualTo(raw);
	}

	/** 형식 오류 경로가 {@code masked()} 를 타는 유일한 공개 진입점이다. */
	private Object rejectedValueOf(String field, String raw) {
		MethodArgumentTypeMismatchException error =
				new MethodArgumentTypeMismatchException(raw, String.class, field, null, null);

		ResponseEntity<ErrorResponse> response =
				handler.handleTypeMismatch(error, new MockHttpServletRequest());

		return response.getBody().details().get(0).value();
	}
}
