package com.ssafy.apseogage.notification.common.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ssafy.apseogage.notification.common.web.RequestIdFilter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * BE-001 / NFR-006 / NFR-024: 실제 서비스의 Advice·Filter를 통과하는 HTTP 경계 테스트.
 * 외부 인프라나 서비스 간 import 없이 각 모듈에서 동일한 계약을 검증한다.
 * 테스트용 Controller는 운영 API가 아니며 인증·권한·네트워크 연동을 대신 검증하지 않는다.
 */
class CommonErrorContractTest {

	private static final String REQUEST_ID = "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11";
	// 실제 개인정보가 아닌, 응답에서 검색하기 위한 테스트 전용 값.
	private static final String PASSWORD = "test-only-password";
	private static final String ACCOUNT = "1234567890123";
	private static final Instant NOW = Instant.parse("2026-09-09T01:23:11Z");

	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		MDC.remove(RequestIdFilter.MDC_KEY);
		mvc = MockMvcBuilders.standaloneSetup(new ContractController())
				.setControllerAdvice(new GlobalExceptionHandler(Clock.fixed(NOW, ZoneOffset.UTC)))
				.addFilters(new RequestIdFilter())
				.build();
	}

	@AfterEach
	void cleanUp() {
		MDC.remove(RequestIdFilter.MDC_KEY);
	}

	@ParameterizedTest
	@CsvSource({
			"UNAUTHORIZED,401", "FORBIDDEN_BUSINESS,403", "RESOURCE_NOT_FOUND,404",
			"VERSION_CONFLICT,409", "INCOMPLETE_CARD_EXISTS,422", "RATE_LIMITED,429",
			"SERVICE_UNAVAILABLE,503"
	})
	void businessErrorsKeepStatusCodeAndCommonShape(String code, int httpStatus) throws Exception {
		assertError(mvc.perform(get("/contract/business/" + code)
				.header(RequestIdFilter.HEADER, REQUEST_ID)), httpStatus, code)
				.andExpect(header().string(RequestIdFilter.HEADER, REQUEST_ID))
				.andExpect(jsonPath("$.details").isEmpty());
	}

	@Test
	void validationMasksNonEmptySecretsButKeepsUsefulOrdinaryDetails() throws Exception {
		assertError(mvc.perform(post("/contract/validate")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"password":"test-only-password","accountNumber":"1234567890123","amount":-1}
								""")), 400, "VALIDATION_ERROR")
				.andExpect(jsonPath("$.details.length()").value(3))
				// everyItem만 사용하면 빈 배열도 통과하므로 정확한 값과 개수를 검증한다.
				.andExpect(jsonPath("$.details[?(@.field == 'password')].value")
						.value(org.hamcrest.Matchers.contains("***")))
				.andExpect(jsonPath("$.details[?(@.field == 'accountNumber')].value")
						.value(org.hamcrest.Matchers.contains("***")))
				.andExpect(jsonPath("$.details[?(@.field == 'amount')].value")
						.value(org.hamcrest.Matchers.contains(-1)))
				.andExpect(content().string(not(containsString(PASSWORD))))
				.andExpect(content().string(not(containsString(ACCOUNT))));
	}

	@ParameterizedTest
	@ValueSource(strings = {
			"{\"password\":\"test-only-password\",\"accountNumber\":\"1234567890123\",",
			"{\"password\":\"test-only-password\",\"accountNumber\":\"1234567890123\",\"amount\":\"invalid\"}"
	})
	void malformedOrWrongTypeJsonNeverEchoesTheBody(String body) throws Exception {
		assertError(mvc.perform(post("/contract/validate")
						.contentType(MediaType.APPLICATION_JSON).content(body)), 400, "VALIDATION_ERROR")
				.andExpect(jsonPath("$.details[0].field").value("body"))
				.andExpect(content().string(not(containsString(PASSWORD))))
				.andExpect(content().string(not(containsString(ACCOUNT))));
	}

	@Test
	void missingParameterHasAFieldError() throws Exception {
		assertError(mvc.perform(get("/contract/count")), 400, "VALIDATION_ERROR")
				.andExpect(jsonPath("$.details[0].field").value("count"));
	}

	@ParameterizedTest
	@CsvSource({"password,test-only-password", "accountNumber,1234567890123-invalid"})
	void sensitiveTypeMismatchMasksTheRejectedValue(String field, String value) throws Exception {
		assertError(mvc.perform(get("/contract/number/" + field).param(field, value)),
				400, "VALIDATION_ERROR")
				.andExpect(jsonPath("$.details[0].field").value(field))
				.andExpect(jsonPath("$.details[0].value").value("***"))
				.andExpect(content().string(not(containsString(value))));
	}

	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	void missingRequiredHeaderIsBadRequestWithSafeDetailsAndMatchingRequestId(
			boolean suppliedRequestId) throws Exception {
		var request = get("/contract/required-header")
				.header("X-Test-Password", PASSWORD)
				.header("X-Test-Account-Number", ACCOUNT);
		if (suppliedRequestId) {
			request.header(RequestIdFilter.HEADER, REQUEST_ID);
		}

		MvcResult result = assertError(mvc.perform(request), 400, "VALIDATION_ERROR")
				.andExpect(jsonPath("$.message").value(ErrorCode.VALIDATION_ERROR.message()))
				.andExpect(jsonPath("$.details.length()").value(1))
				.andExpect(jsonPath("$.details[0].field").value("Idempotency-Key"))
				.andExpect(jsonPath("$.details[0].reason").value("필수값 누락"))
				.andExpect(jsonPath("$.details[0].value").value(org.hamcrest.Matchers.nullValue()))
				.andExpect(content().string(not(containsString("MissingRequestHeaderException"))))
				.andExpect(content().string(not(containsString(PASSWORD))))
				.andExpect(content().string(not(containsString(ACCOUNT))))
				.andReturn();
		String id = result.getResponse().getHeader(RequestIdFilter.HEADER);
		if (suppliedRequestId) {
			assertThat(id).isEqualTo(REQUEST_ID);
		} else {
			assertThat(UUID.fromString(id).toString()).isEqualTo(id);
		}
	}

	@Test
	void suppliedRequiredHeaderReachesController() throws Exception {
		mvc.perform(get("/contract/required-header")
						.header("Idempotency-Key", REQUEST_ID)
						.header(RequestIdFilter.HEADER, REQUEST_ID))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.accepted").value(true))
				.andExpect(header().string(RequestIdFilter.HEADER, REQUEST_ID));
		assertThat(MDC.get(RequestIdFilter.MDC_KEY)).isNull();
	}

	@Test
	void internalFailureDoesNotExposeExceptionText() throws Exception {
		assertError(mvc.perform(get("/contract/boom")), 500, "INTERNAL_ERROR")
				.andExpect(jsonPath("$.message").value(ErrorCode.INTERNAL_ERROR.message()))
				.andExpect(jsonPath("$.details").isEmpty())
				.andExpect(content().string(not(containsString("SecretTable"))))
				.andExpect(content().string(not(containsString(PASSWORD))))
				.andExpect(content().string(not(containsString(ACCOUNT))));
	}

	@Test
	void illegalArgumentDoesNotExposeExceptionText() throws Exception {
		assertError(mvc.perform(get("/contract/illegal")), 400, "VALIDATION_ERROR")
				.andExpect(content().string(not(containsString(PASSWORD))))
				.andExpect(content().string(not(containsString(ACCOUNT))));
	}

	@ParameterizedTest
	@ValueSource(strings = {"", " ", "bad\r\nInjected", "한글", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"})
	void unsafeRequestIdIsReplacedWithMatchingUuid(String input) throws Exception {
		MvcResult result = assertError(mvc.perform(get("/contract/business/RESOURCE_NOT_FOUND")
						.header(RequestIdFilter.HEADER, input)), 404, "RESOURCE_NOT_FOUND").andReturn();
		String generated = result.getResponse().getHeader(RequestIdFilter.HEADER);
		assertThat(generated).isNotEqualTo(input);
		assertThat(UUID.fromString(generated).toString()).isEqualTo(generated);
	}

	@Test
	void missingIdIsGeneratedPerRequestAndNotLeakedFromPreviousError() throws Exception {
		assertError(mvc.perform(get("/contract/boom").header(RequestIdFilter.HEADER, REQUEST_ID)),
				500, "INTERNAL_ERROR");
		String first = assertError(mvc.perform(get("/contract/count")), 400, "VALIDATION_ERROR")
				.andReturn().getResponse().getHeader(RequestIdFilter.HEADER);
		String second = assertError(mvc.perform(get("/contract/count")), 400, "VALIDATION_ERROR")
				.andReturn().getResponse().getHeader(RequestIdFilter.HEADER);
		assertThat(UUID.fromString(first).toString()).isEqualTo(first);
		assertThat(UUID.fromString(second).toString()).isEqualTo(second);
		assertThat(first).isNotEqualTo(REQUEST_ID).isNotEqualTo(second);
	}

	@Test
	void successfulRequestUsesTheSameIdInControllerAndResponseThenClearsMdc() throws Exception {
		mvc.perform(get("/contract/ok").header(RequestIdFilter.HEADER, REQUEST_ID))
				.andExpect(status().isOk())
				.andExpect(header().string(RequestIdFilter.HEADER, REQUEST_ID))
				.andExpect(jsonPath("$.observedRequestId").value(REQUEST_ID));
		assertThat(MDC.get(RequestIdFilter.MDC_KEY)).isNull();
	}

	@Test
	void filterClearsMdcEvenWhenTheChainThrowsBeforeAdvice() {
		MockHttpServletRequest request = new MockHttpServletRequest();
		MockHttpServletResponse response = new MockHttpServletResponse();
		request.addHeader(RequestIdFilter.HEADER, REQUEST_ID);

		assertThatThrownBy(() -> new RequestIdFilter().doFilter(request, response, (req, res) -> {
			assertThat(req.getAttribute(RequestIdFilter.ATTRIBUTE)).isEqualTo(REQUEST_ID);
			assertThat(MDC.get(RequestIdFilter.MDC_KEY)).isEqualTo(REQUEST_ID);
			throw new IOException("test-only chain failure");
		})).isInstanceOf(IOException.class).hasMessage("test-only chain failure");
		assertThat(response.getHeader(RequestIdFilter.HEADER)).isEqualTo(REQUEST_ID);
		assertThat(MDC.get(RequestIdFilter.MDC_KEY)).isNull();
	}

	private ResultActions assertError(ResultActions action, int httpStatus, String code) throws Exception {
		action.andExpect(status().is(httpStatus))
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$").value(aMapWithSize(6)))
				.andExpect(jsonPath("$.timestamp").isString())
				.andExpect(jsonPath("$.status").value(httpStatus))
				.andExpect(jsonPath("$.code").value(code))
				.andExpect(jsonPath("$.message").isNotEmpty())
				.andExpect(jsonPath("$.details").isArray());
		String id = action.andReturn().getResponse().getHeader(RequestIdFilter.HEADER);
		assertThat(id).isNotBlank().isNotEqualTo("unknown");
		action.andExpect(jsonPath("$.requestId").value(id));
		String timestamp = JsonPath.read(action.andReturn().getResponse().getContentAsString(),
				"$.timestamp");
		assertThat(Instant.parse(timestamp)).isEqualTo(NOW);
		List<Map<String, Object>> details = JsonPath.read(
				action.andReturn().getResponse().getContentAsString(), "$.details");
		for (Map<String, Object> detail : details) {
			assertThat(detail).containsOnlyKeys("field", "reason", "value");
			assertThat((String) detail.get("field")).isNotBlank();
			assertThat((String) detail.get("reason")).isNotBlank();
		}
		assertThat(MDC.get(RequestIdFilter.MDC_KEY)).isNull();
		return action;
	}

	record InvalidInput(
			@Size(min = 40) String password,
			@Pattern(regexp = "[0-9]{30}") String accountNumber,
			@Positive long amount) {
	}

	@RestController
	static class ContractController {
		@GetMapping("/contract/business/{code}")
		void business(@PathVariable("code") ErrorCode code) {
			throw new BusinessException(code);
		}

		@PostMapping("/contract/validate")
		void validate(@Valid @RequestBody InvalidInput input) {
		}

		@GetMapping("/contract/count")
		void count(@RequestParam("count") int count) {
		}

		@GetMapping("/contract/required-header")
		Map<String, Boolean> requiredHeader(@RequestHeader("Idempotency-Key") String key) {
			return Map.of("accepted", !key.isBlank());
		}

		@GetMapping("/contract/number/password")
		void password(@RequestParam("password") long password) {
		}

		@GetMapping("/contract/number/accountNumber")
		void account(@RequestParam("accountNumber") long accountNumber) {
		}

		@GetMapping("/contract/boom")
		void boom() {
			throw new IllegalStateException("SecretTable " + PASSWORD + " " + ACCOUNT);
		}

		@GetMapping("/contract/illegal")
		void illegal() {
			throw new IllegalArgumentException(PASSWORD + " " + ACCOUNT);
		}

		@GetMapping("/contract/ok")
		Map<String, String> ok() {
			return Map.of("observedRequestId", MDC.get(RequestIdFilter.MDC_KEY));
		}
	}
}
