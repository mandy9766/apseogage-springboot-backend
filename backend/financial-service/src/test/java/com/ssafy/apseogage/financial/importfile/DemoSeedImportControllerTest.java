package com.ssafy.apseogage.financial.importfile;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.financial.common.web.*;
import com.ssafy.apseogage.financial.importfile.application.DemoSeedImportService;
import com.ssafy.apseogage.financial.importfile.domain.ImportViews.Acceptance;
import com.ssafy.apseogage.financial.importfile.domain.ImportViews.DemoSeedStatus;
import com.ssafy.apseogage.financial.importfile.presentation.InternalDemoSeedImportController;
import java.time.Clock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class DemoSeedImportControllerTest {
    final DemoSeedImportService service=mock(DemoSeedImportService.class);
    final String key="00000000-0000-0000-0000-000000000001";
    MockMvc mvc;
    @BeforeEach void setup() { mvc=MockMvcBuilders.standaloneSetup(new InternalDemoSeedImportController(service)).setCustomArgumentResolvers(new InternalContextResolver()).setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC())).addFilters(new RequestIdFilter()).build(); }
    private static MockHttpServletRequestBuilder scoped(String path) {
        return post(path).header("X-User-Id",1).header("X-Business-Id",2).header("X-Store-Id",3).header("X-Internal-Caller","gateway-api");
    }
    @Test void newAndAlreadyAppliedImportsUseTheImportAcceptanceShape() throws Exception {
        when(service.importPos(any(),eq(key),anyString())).thenReturn(new Acceptance("job_pos","IMPORT","QUEUED",false),new Acceptance("job_pos","IMPORT","SUCCEEDED",true));
        mvc.perform(scoped("/internal/demo-seed-imports/pos").header("Idempotency-Key",key)).andExpect(status().isAccepted())
            .andExpect(jsonPath("$.jobId").value("job_pos")).andExpect(jsonPath("$.status").value("QUEUED")).andExpect(jsonPath("$.replay").doesNotExist());
        mvc.perform(scoped("/internal/demo-seed-imports/pos").header("Idempotency-Key",key)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUCCEEDED"));
        when(service.importSettlements(any(),eq(key),anyString())).thenReturn(new Acceptance("job_stl","IMPORT","QUEUED",false));
        mvc.perform(scoped("/internal/demo-seed-imports/settlements").header("Idempotency-Key",key)).andExpect(status().isAccepted()).andExpect(jsonPath("$.jobId").value("job_stl"));
    }
    @Test void missingOrMalformedKeyIsRejectedBeforeTheService() throws Exception {
        mvc.perform(scoped("/internal/demo-seed-imports/pos")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mvc.perform(scoped("/internal/demo-seed-imports/settlements").header("Idempotency-Key","not-a-uuid")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mvc.perform(post("/internal/demo-seed-imports/pos").header("Idempotency-Key",key)).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }
    @Test void statusAlwaysCarriesSeedVersionEvenWhenDisabled() throws Exception {
        when(service.status(any())).thenReturn(new DemoSeedStatus(true,"2.2.20260925"),new DemoSeedStatus(false,null));
        var request=get("/internal/demo-seed").header("X-User-Id",1).header("X-Business-Id",2).header("X-Store-Id",3).header("X-Internal-Caller","gateway-api");
        mvc.perform(request).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(true)).andExpect(jsonPath("$.seedVersion").value("2.2.20260925"));
        mvc.perform(request).andExpect(status().isOk()).andExpect(content().json("{\"enabled\":false,\"seedVersion\":null}",org.springframework.test.json.JsonCompareMode.STRICT));
        mvc.perform(get("/internal/demo-seed")).andExpect(status().isUnauthorized());
    }
    @Test void bankCollectionOrderAndMissingRouteKeepTheirCodes() throws Exception {
        when(service.importSettlements(any(),anyString(),anyString())).thenThrow(new BusinessException(ErrorCode.SEED_SOURCE_NOT_COLLECTED));
        mvc.perform(scoped("/internal/demo-seed-imports/settlements").header("Idempotency-Key",key)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SEED_SOURCE_NOT_COLLECTED"));
        when(service.importPos(any(),anyString(),anyString())).thenThrow(BusinessException.notFound());
        mvc.perform(scoped("/internal/demo-seed-imports/pos").header("Idempotency-Key",key)).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }
}
