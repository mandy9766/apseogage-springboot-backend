package com.ssafy.apseogage.financial.settlement;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.financial.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.financial.common.web.InternalContextResolver;
import com.ssafy.apseogage.financial.settlement.application.SettlementAssumptionService;
import com.ssafy.apseogage.financial.settlement.presentation.SettlementAssumptionController;
import java.time.Clock;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

class SettlementAssumptionControllerTest {

	private static final String PATH = "/internal/stores/42/settlement-assumptions/ds_pos/ds_bank";
	private SettlementAssumptionService service;
	private MockMvc mvc;

	@BeforeEach
	void setup() {
		service = mock(SettlementAssumptionService.class);
		mvc = MockMvcBuilders.standaloneSetup(new SettlementAssumptionController(service))
				.setCustomArgumentResolvers(new InternalContextResolver()).setValidator(new LocalValidatorFactoryBean())
				.setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC())).build();
	}

	@Test
	void missingInternalContextReturnsUnauthorized() throws Exception {
		mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
		verifyNoInteractions(service);
	}

	@Test
	void mismatchedStoreReturns404BeforeReadingData() throws Exception {
		mvc.perform(headers(get(PATH), 43)).andExpect(status().isNotFound());
		verifyNoInteractions(service);
	}

	@Test
	void malformedStoreHeaderReturns404() throws Exception {
		mvc.perform(get(PATH).header("X-User-Id", 1).header("X-Business-Id", 7)
				.header("X-Store-Id", "invalid").header(InternalContextResolver.CALLER, "gateway"))
				.andExpect(status().isNotFound());
		verifyNoInteractions(service);
	}

	@Test
	void decisionResponseCarriesSavedVersion() throws Exception {
		when(service.decide(anyLong(), anyLong(), anyString(), anyString(), any(), anyLong()))
				.thenReturn(new SettlementAssumptionService.Decision(1, "DEFERRED", null, null, "a".repeat(64), Instant.EPOCH));
		mvc.perform(headers(patch(PATH), 42).contentType(MediaType.APPLICATION_JSON)
				.content("{\"expectedVersion\":0,\"evidenceHash\":\"" + "a".repeat(64) + "\",\"status\":\"DEFERRED\"}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1))
				.andExpect(jsonPath("$.status").value("DEFERRED"));
	}

	@ParameterizedTest
	@ValueSource(strings = {"\"expectedVersion\":0.5", "\"expectedVersion\":9223372036854775808", "\"expectedVersion\":0,\"lagCalendarDays\":2.5"})
	void integerInputsAreNotSilentlyTruncated(String fields) throws Exception {
		mvc.perform(headers(patch(PATH), 42).contentType(MediaType.APPLICATION_JSON)
				.content("{" + fields + ",\"evidenceHash\":\"" + "a".repeat(64) + "\",\"status\":\"MODIFIED\"}"))
				.andExpect(status().isBadRequest());
		verifyNoInteractions(service);
	}

	private MockHttpServletRequestBuilder headers(MockHttpServletRequestBuilder request, long storeId) {
		return request.header("X-User-Id", 1).header("X-Business-Id", 7).header("X-Store-Id", storeId).header(InternalContextResolver.CALLER, "gateway");
	}
}
