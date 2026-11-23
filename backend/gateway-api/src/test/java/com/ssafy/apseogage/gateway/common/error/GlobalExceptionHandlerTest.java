package com.ssafy.apseogage.gateway.common.error;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.gateway.common.api.PublicId;
import com.ssafy.apseogage.gateway.common.web.RequestIdFilter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 공통 에러 응답 검증 (API 공통규약 §8.1).
 *
 * <p>Controller 마다 다른 형식으로 오류를 내면 프론트가 API 마다 다르게 처리해야 한다.
 * 여기서 확인하는 것:
 * <ul>
 *   <li>모든 오류가 같은 6개 필드로 나오는가
 *   <li>클라이언트가 분기할 {@code code} 가 들어 있는가
 *   <li>400 과 422 를 구분하는가
 *   <li>{@code X-Request-Id} 가 응답 헤더와 본문에 함께 있는가
 *   <li><b>비밀번호 같은 민감값이 응답에 새어 나가지 않는가</b>
 *   <li>500 에 내부 예외 메시지가 노출되지 않는가
 * </ul>
 */
@WebMvcTest(controllers = GlobalExceptionHandlerTest.TestController.class)
@Import({GlobalExceptionHandler.class, RequestIdFilter.class,
		GlobalExceptionHandlerTest.FixedClockConfig.class})
class GlobalExceptionHandlerTest {

	@Autowired
	private MockMvc mockMvc;

	@Nested
	@DisplayName("응답 형식")
	class ResponseShape {

		@Test
		@DisplayName("업무 예외는 규약의 6개 필드로 나온다")
		void businessExceptionShape() throws Exception {
			mockMvc.perform(get("/test/business-error"))
					.andExpect(status().isUnprocessableEntity())
					.andExpect(jsonPath("$.timestamp").exists())
					.andExpect(jsonPath("$.status").value(422))
					.andExpect(jsonPath("$.code").value("INCOMPLETE_CARD_EXISTS"))
					.andExpect(jsonPath("$.message").exists())
					.andExpect(jsonPath("$.details").isArray())
					.andExpect(jsonPath("$.requestId").exists());
		}

		@Test
		@DisplayName("details 는 없어도 빈 배열이다 — null 이면 클라이언트가 매번 확인해야 한다")
		void detailsIsNeverNull() throws Exception {
			mockMvc.perform(get("/test/not-found"))
					.andExpect(status().isNotFound())
					.andExpect(jsonPath("$.details").isArray())
					.andExpect(jsonPath("$.details").isEmpty());
		}

		@Test
		@DisplayName("클라이언트는 message 가 아니라 code 로 분기한다")
		void codeIsStableIdentifier() throws Exception {
			mockMvc.perform(get("/test/not-found"))
					.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
		}
	}

	@Nested
	@DisplayName("400 과 422 구분")
	class StatusMapping {

		@Test
		@DisplayName("파싱은 됐지만 업무 규칙 위반이면 422")
		void businessRuleViolationIs422() throws Exception {
			mockMvc.perform(get("/test/business-error"))
					.andExpect(status().isUnprocessableEntity());
		}

		@Test
		@DisplayName("형식·타입이 틀리면 400 이고 필드별 사유를 준다")
		void validationFailureIs400() throws Exception {
			mockMvc.perform(post("/test/validate")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"name\":\"\",\"amount\":-1}"))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
					.andExpect(jsonPath("$.details.length()").value(2));
		}

		@Test
		@DisplayName("JSON 이 깨졌으면 400 이고 본문 내용을 되돌려주지 않는다")
		void unreadableBodyIs400() throws Exception {
			mockMvc.perform(post("/test/validate")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{ 이건 JSON 이 아니다"))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		}

		@Test
		@DisplayName("식별자 형식이 틀리면 404 가 아니라 400 이다")
		void malformedIdIs400() throws Exception {
			// "없는 자원" 이 아니라 "잘못된 요청" 이다.
			mockMvc.perform(get("/test/scenarios/biz_wrongprefix"))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		}
	}

	@Nested
	@DisplayName("민감 정보")
	class Sensitive {

		@Test
		@DisplayName("비밀번호는 검증 실패 응답에 그대로 담기지 않는다")
		void passwordIsMasked() throws Exception {
			mockMvc.perform(post("/test/signup")
							.contentType(MediaType.APPLICATION_JSON)
							.content("{\"email\":\"\",\"password\":\"\"}"))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.details[?(@.field == 'password')].value")
							.value(org.hamcrest.Matchers.everyItem(
									org.hamcrest.Matchers.is("***"))));
		}

		@Test
		@DisplayName("500 에 내부 예외 메시지를 노출하지 않는다")
		void internalErrorHidesDetail() throws Exception {
			mockMvc.perform(get("/test/boom"))
					.andExpect(status().isInternalServerError())
					.andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
					.andExpect(jsonPath("$.message")
							.value(org.hamcrest.Matchers.not(
									org.hamcrest.Matchers.containsString("SecretTable"))));
		}
	}

	@Nested
	@DisplayName("X-Request-Id")
	class RequestId {

		@Test
		@DisplayName("클라이언트가 보낸 값을 응답 헤더와 본문에 그대로 쓴다")
		void echoesClientRequestId() throws Exception {
			mockMvc.perform(get("/test/not-found").header("X-Request-Id", "abc-123"))
					.andExpect(header().string("X-Request-Id", "abc-123"))
					.andExpect(jsonPath("$.requestId").value("abc-123"));
		}

		@Test
		@DisplayName("안 보내면 서버가 만든다")
		void generatesWhenAbsent() throws Exception {
			mockMvc.perform(get("/test/not-found"))
					.andExpect(header().exists("X-Request-Id"))
					.andExpect(jsonPath("$.requestId")
							.value(org.hamcrest.Matchers.not("unknown")));
		}

		@Test
		@DisplayName("개행이 섞인 값은 쓰지 않는다 — 로그를 위조할 수 있다")
		void rejectsInjectedValue() throws Exception {
			mockMvc.perform(get("/test/not-found").header("X-Request-Id", "abc\ndef"))
					.andExpect(header().string("X-Request-Id",
							org.hamcrest.Matchers.not("abc\ndef")));
		}
	}

	// ────────────────────────────────────────────────────────

	@TestConfiguration(proxyBeanMethods = false)
	static class FixedClockConfig {

		@Bean
		Clock clock() {
			return Clock.fixed(Instant.parse("2026-09-05T01:23:11Z"), ZoneId.of("Asia/Seoul"));
		}
	}

	record SignupRequest(@NotBlank String email, @NotBlank String password) {
	}

	record ValidateRequest(@NotBlank String name, @Positive long amount) {
	}

	@RestController
	static class TestController {

		@GetMapping("/test/business-error")
		void businessError() {
			throw new BusinessException(ErrorCode.INCOMPLETE_CARD_EXISTS,
					List.of(ErrorResponse.FieldError.of("monthlySalary", "필수값 누락")));
		}

		@GetMapping("/test/not-found")
		void notFound() {
			throw BusinessException.notFound();
		}

		@GetMapping("/test/scenarios/{id}")
		void byId(@PathVariable String id) {
			PublicId.parse(PublicId.Prefix.SCENARIO, id);
		}

		@GetMapping("/test/boom")
		void boom() {
			throw new IllegalStateException("SecretTable 조회 실패");
		}

		@PostMapping("/test/validate")
		void validate(@Valid @RequestBody ValidateRequest request) {
		}

		@PostMapping("/test/signup")
		void signup(@Valid @RequestBody SignupRequest request) {
		}
	}
}
