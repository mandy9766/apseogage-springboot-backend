package com.ssafy.apseogage.financial.importfile;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.ssafy.apseogage.financial.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.financial.common.web.*;
import com.ssafy.apseogage.financial.importfile.application.DeliveryImportService;
import com.ssafy.apseogage.financial.importfile.domain.ImportViews.*;
import com.ssafy.apseogage.financial.importfile.presentation.InternalDeliveryImportController;
import com.ssafy.apseogage.financial.importfile.presentation.ImportMultipartExceptionHandler;
import java.time.Clock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class DeliveryImportControllerTest {
    final DeliveryImportService service=mock(DeliveryImportService.class);
    MockMvc mvc;
    @BeforeEach void setup() { mvc=MockMvcBuilders.standaloneSetup(new InternalDeliveryImportController(service)).setCustomArgumentResolvers(new InternalContextResolver()).setControllerAdvice(new ImportMultipartExceptionHandler(Clock.systemUTC()),new GlobalExceptionHandler(Clock.systemUTC())).addFilters(new RequestIdFilter()).build(); }
    @Test void missingContextAndMissingStoreFailBeforeStorage() throws Exception {
        var file=new MockMultipartFile("file","synthetic.xlsx","application/octet-stream",new byte[]{1});
        mvc.perform(multipart("/internal/imports/validate").file(file).param("importType","DELIVERY_SETTLEMENT").param("platform","COUPANG_EATS")).andExpect(status().isUnauthorized());
        mvc.perform(multipart("/internal/imports/validate").file(file).param("importType","DELIVERY_SETTLEMENT").param("platform","COUPANG_EATS").header("X-User-Id",1).header("X-Business-Id",2).header("X-Internal-Caller","gateway-api")).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }
    @Test void acceptedAndReplayHaveExactPublicBodyWithoutInternalFlags() throws Exception {
        when(service.accept(any(),anyString(),anyString(),anyString(),any())).thenReturn(new Acceptance("job_test","IMPORT","QUEUED",false),new Acceptance("job_test","IMPORT","SUCCEEDED",true));
        var request=post("/internal/imports").header("X-User-Id",1).header("X-Business-Id",2).header("X-Store-Id",3).header("X-Internal-Caller","gateway-api").header("Idempotency-Key","00000000-0000-0000-0000-000000000000").contentType("application/json").content("{\"validationId\":\"val_test\",\"errorRowPolicy\":\"ABORT_ALL\"}");
        mvc.perform(request).andExpect(status().isAccepted()).andExpect(jsonPath("$.jobId").value("job_test")).andExpect(jsonPath("$.replay").doesNotExist()).andExpect(header().exists("X-Request-Id"));
        mvc.perform(request).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUCCEEDED"));
    }
    @Test void privateJobWrapperPreservesStoreForGatewayCheck() throws Exception {
        when(service.job(any(),eq("job_test"))).thenReturn(new PrivateJob<>(3,new Job("job_test","req","IMPORT","QUEUED",0,null,"ROW",0,1,null,false,null,null,null,null,false)));
        mvc.perform(get("/internal/import-jobs/job_test").header("X-User-Id",1).header("X-Business-Id",2).header("X-Internal-Caller","gateway-api")).andExpect(status().isOk()).andExpect(jsonPath("$.storeId").value(3)).andExpect(jsonPath("$.job.totalCount").value(1));
    }
    @Test void rejectsOversizedMultipartWithoutReadingOrPersisting() throws Exception {
        var file=new MockMultipartFile("file","synthetic.xlsx","application/octet-stream",new byte[20*1024*1024+1]);
        mvc.perform(multipart("/internal/imports/validate").file(file).param("importType","DELIVERY_SETTLEMENT").param("platform","COUPANG_EATS").header("X-User-Id",1).header("X-Business-Id",2).header("X-Store-Id",3).header("X-Internal-Caller","gateway-api")).andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.code").value("FILE_TOO_LARGE"));
        verifyNoInteractions(service);
    }
    @Test void missingFilePartIsBadRequest() throws Exception {
        mvc.perform(multipart("/internal/imports/validate").param("importType","DELIVERY_SETTLEMENT").param("platform","COUPANG_EATS").header("X-User-Id",1).header("X-Business-Id",2).header("X-Store-Id",3).header("X-Internal-Caller","gateway-api")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }
    @Test void retryRejectsMissingOrMalformedStoreBeforeChildAcceptance() throws Exception {
        for(String store:java.util.List.of("","invalid","-1")) {
            var request=post("/internal/import-jobs/job_test/retry").header("X-User-Id",1).header("X-Business-Id",2).header("X-Internal-Caller","gateway-api").header("Idempotency-Key","00000000-0000-0000-0000-000000000000");
            if(!store.isEmpty()) request.header("X-Store-Id",store);
            mvc.perform(request).andExpect(status().isUnauthorized());
        }
        verifyNoInteractions(service);
    }
}
