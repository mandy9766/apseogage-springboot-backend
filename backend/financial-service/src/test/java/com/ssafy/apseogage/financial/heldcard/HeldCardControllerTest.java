package com.ssafy.apseogage.financial.heldcard;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.ssafy.apseogage.financial.common.web.InternalContextResolver;
import com.ssafy.apseogage.financial.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.financial.datasource.presentation.ProviderIdentityContext;
import com.ssafy.apseogage.financial.heldcard.application.*;
import com.ssafy.apseogage.financial.heldcard.presentation.*;
import java.time.Clock;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class HeldCardControllerTest {
    MockMvc mvc;
    @BeforeEach void setup() {
        mvc=MockMvcBuilders.standaloneSetup(new HeldCardController(mock(HeldCardSelectionService.class),mock(HeldCardConnectionService.class),mock(HeldCardStoredQueryService.class),mock(ProviderIdentityContext.class)))
            .setCustomArgumentResolvers(new InternalContextResolver()).setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC())).build();
    }
    @Test void internalContextIsRequired() throws Exception {
        mvc.perform(get("/internal/held-cards")).andExpect(status().isUnauthorized());
    }
    @Test void syntheticCandidatesDoNotCreateExternalMembership() throws Exception {
        var seed = com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedFixtureLoader.fromClasspath("2.0.0");
        var query = new com.ssafy.apseogage.financial.datasource.application.HeldCardQueryService(
                new com.ssafy.apseogage.financial.integration.infrastructure.mock.MockHeldCardAdapter(
                        new com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedDatasets(seed)),null);
        var selection = spy(new HeldCardSelectionService(query,null,null,Clock.systemUTC()));
        doReturn(new HeldCardResponses.Candidates(java.util.List.of(),"TEST_FIXTURE","2.0.0",seed.heldCards().manifestHash())).when(selection).list(any());
        var providerIdentity = mock(ProviderIdentityContext.class);
        var controller = new HeldCardController(selection,mock(HeldCardConnectionService.class),mock(HeldCardStoredQueryService.class),providerIdentity);
        controller.list(new com.ssafy.apseogage.financial.common.web.InternalContext(1,2,3L,"gateway-api"),"biz_01ARZ3NDEKTSV4RRFFQ69G5FAV");
        verifyNoInteractions(providerIdentity);
    }
    @Test void malformedMonthIsBadRequest() throws Exception {
        mvc.perform(get("/internal/data-sources/ds_01JAV8Q3M7XKPZ9WY2RTBCDEF0/held-card-bills?from=2026-99")
            .header("X-User-Id","1").header("X-Business-Id","2").header("X-Store-Id","3").header("X-Internal-Caller","gateway-api"))
            .andExpect(status().isBadRequest());
    }
}
