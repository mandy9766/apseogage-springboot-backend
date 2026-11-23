package com.ssafy.apseogage.financial.settlement;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.financial.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.financial.common.web.InternalContextResolver;
import com.ssafy.apseogage.financial.settlement.application.SettlementExplanationService;
import com.ssafy.apseogage.financial.settlement.presentation.SettlementExplanationController;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class SettlementExplanationControllerTest {

	private static final String PATH = "/internal/stores/42/settlement-assumptions/ds_pos/ds_bank/ai-explanation";
	private final SettlementExplanationService service = mock(SettlementExplanationService.class);
	private MockMvc mvc;

	@BeforeEach
	void setup() {
		mvc = MockMvcBuilders.standaloneSetup(new SettlementExplanationController(service))
				.setCustomArgumentResolvers(new InternalContextResolver())
				.setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC())).build();
	}

	@Test
	void missingContextCannotTriggerAi() throws Exception {
		mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
		verifyNoInteractions(service);
	}

	@Test
	void differentStoreCannotTriggerAi() throws Exception {
		mvc.perform(get(PATH).header("X-User-Id", 1).header("X-Business-Id", 7).header("X-Store-Id", 43)
				.header(InternalContextResolver.CALLER, "gateway")).andExpect(status().isNotFound());
		verifyNoInteractions(service);
	}

	@Test
	void returnsExplicitUnavailableStateWithVersionAndEvidenceBinding() throws Exception {
		when(service.explain(7, 42, "ds_pos", "ds_bank")).thenReturn(new SettlementExplanationService.Explanation(
				"a".repeat(64), 3, "ESTIMATED", "MODIFIED", "CALENDAR_DAYS", false,
				"UNAVAILABLE", "", List.of(), List.of(), "", "추정안은 직접 확인할 수 있습니다."));
		mvc.perform(get(PATH).header("X-User-Id", 1).header("X-Business-Id", 7).header("X-Store-Id", 42)
				.header(InternalContextResolver.CALLER, "gateway")).andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("UNAVAILABLE"))
				.andExpect(jsonPath("$.expectedVersion").value(3))
				.andExpect(jsonPath("$.evidenceHash").value("a".repeat(64)));
	}
}
