package com.ssafy.apseogage.gateway.scenario;
import static org.mockito.Mockito.*;import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.ssafy.apseogage.gateway.auth.application.*;import com.ssafy.apseogage.gateway.auth.web.*;
import com.ssafy.apseogage.gateway.common.error.*;import com.ssafy.apseogage.gateway.common.web.RequestIdFilter;
import com.ssafy.apseogage.gateway.importfile.*;import com.ssafy.apseogage.gateway.twin.*;
import java.time.Clock;import java.util.*;import org.junit.jupiter.api.*;import org.springframework.test.web.servlet.*;import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;
class SimulationJobRoutingTest {
    MockMvc mvc;RestDeliveryImportClient imports;RestTwinClient twins;RestScenarioSimulationClient simulations;
    @BeforeEach void setup(){
        var p=mock(PermissionLookup.class);when(p.of(eq("usr_own"),any())).thenReturn(new UserPermissions("usr_own",7L,List.of(new UserPermissions.BusinessAccess("biz_own","n","OWNER","str_own",List.of("str_own"),0,77L,Map.of("str_own",42L)))));
        imports=mock(RestDeliveryImportClient.class);twins=mock(RestTwinClient.class);simulations=mock(RestScenarioSimulationClient.class);
        when(imports.job(any(),eq("job_one"))).thenThrow(new BusinessException(ErrorCode.JOB_NOT_FOUND));
        when(twins.job(any(),eq("job_one"))).thenThrow(new BusinessException(ErrorCode.JOB_NOT_FOUND));
        var c=new DeliveryImportGatewayController(new GatewayUserContext(p),imports,twins);c.simulationClient(simulations);
        mvc=MockMvcBuilders.standaloneSetup(c).setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC())).addFilters(new RequestIdFilter()).build();
    }
    @Test void confirmedAbsenceFallsThroughAndStoreIdsBecomePublic()throws Exception{
        var body=JsonMapper.builder().build().createObjectNode().put("jobId","job_one").put("scenarioVersion",3).put("twinVersion",14);
        when(simulations.job(any(),eq("job_one"))).thenReturn(new RestScenarioSimulationClient.ScopedJob(42,"scn_one",body));
        mvc.perform(get("/api/v1/businesses/biz_own/jobs/job_one").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.storeId").value("str_own")).andExpect(jsonPath("$.scenarioId").value("scn_one"));
    }
    @Test void unavailableFinancialAndMissingSimulationRemainUnavailable()throws Exception{
        when(twins.job(any(),eq("job_one"))).thenThrow(new BusinessException(ErrorCode.SERVICE_UNAVAILABLE));
        when(simulations.job(any(),eq("job_one"))).thenThrow(new BusinessException(ErrorCode.JOB_NOT_FOUND));
        mvc.perform(get("/api/v1/businesses/biz_own/jobs/job_one").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")).andExpect(status().isServiceUnavailable());
        verify(simulations).job(any(),eq("job_one"));
    }
    @Test void financialOutageDoesNotHideOwnedSimulation()throws Exception{
        when(imports.job(any(),eq("job_one"))).thenThrow(new BusinessException(ErrorCode.SERVICE_UNAVAILABLE));
        ownedSimulation(42);
        mvc.perform(get("/api/v1/businesses/biz_own/jobs/job_one").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.storeId").value("str_own"));
        verifyNoInteractions(twins);
    }
    @Test void retryUsesConfirmedOwnerAndPreservesKeyDuringFinancialOutage()throws Exception{
        when(imports.job(any(),eq("job_one"))).thenThrow(new BusinessException(ErrorCode.SERVICE_UNAVAILABLE));
        ownedSimulation(42);String key=UUID.randomUUID().toString();
        when(simulations.retry(any(),eq("job_one"),eq(key),eq(3L),eq(14L))).thenReturn(new RestScenarioSimulationClient.Reply(202,
            JsonMapper.builder().build().createObjectNode().put("jobId","job_retry")));
        mvc.perform(post("/api/v1/businesses/biz_own/jobs/job_one/retry").header("Idempotency-Key",key)
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isAccepted()).andExpect(header().string("Location","/api/v1/businesses/biz_own/jobs/job_retry"));
        verify(simulations).retry(argThat(s->s.storeId()==42L && s.businessId()==77L && s.userId()==7L),eq("job_one"),eq(key),eq(3L),eq(14L));
        verifyNoInteractions(twins);
    }
    @Test void foreignStoreCannotRetryEvenDuringOutage()throws Exception{
        when(imports.job(any(),eq("job_one"))).thenThrow(new BusinessException(ErrorCode.SERVICE_UNAVAILABLE));ownedSimulation(99);
        mvc.perform(post("/api/v1/businesses/biz_own/jobs/job_one/retry").header("Idempotency-Key",UUID.randomUUID().toString())
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")).andExpect(status().isNotFound());
        verify(simulations,never()).retry(any(),any(),any(),anyLong(),anyLong());
    }
    @Test void authorizationErrorNeverFallsThrough()throws Exception{
        when(imports.job(any(),eq("job_one"))).thenThrow(new BusinessException(ErrorCode.FORBIDDEN_BUSINESS));
        mvc.perform(get("/api/v1/businesses/biz_own/jobs/job_one").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isForbidden());verifyNoInteractions(twins,simulations);
    }
    @Test void confirmedAbsenceEverywhereRemainsNotFound()throws Exception{
        when(simulations.job(any(),eq("job_one"))).thenThrow(new BusinessException(ErrorCode.JOB_NOT_FOUND));
        mvc.perform(get("/api/v1/businesses/biz_own/jobs/job_one").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isNotFound());
    }
    @Test void cancelRequiresAuthenticationAndVerifiedStore()throws Exception{
        mvc.perform(post("/api/v1/businesses/biz_own/jobs/job_one/cancel")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/businesses/biz_other/jobs/job_one/cancel")
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")).andExpect(status().isNotFound());
        verifyNoInteractions(simulations);
        ownedSimulation(99);
        mvc.perform(post("/api/v1/businesses/biz_own/jobs/job_one/cancel")
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")).andExpect(status().isNotFound());
        verify(simulations,never()).cancel(any(),any());
    }
    @Test void cancelUsesOwnedScopeAndIgnoresForgedClientBodyAndHeaders()throws Exception{
        ownedSimulation(42);
        when(simulations.cancel(any(),eq("job_one"))).thenReturn(new RestScenarioSimulationClient.Reply(202,
            JsonMapper.builder().build().createObjectNode().put("jobId","job_one").put("status","RUNNING")));
        mvc.perform(post("/api/v1/businesses/biz_own/jobs/job_one/cancel")
            .contentType("application/json").content("{\"businessId\":999,\"storeId\":999}")
            .header("X-User-Id","999").header("X-Store-Id","999").header("X-Business-Id","999")
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isAccepted()).andExpect(jsonPath("$.status").value("RUNNING"));
        verify(simulations).cancel(argThat(s->s.userId()==7L && s.businessId()==77L && s.storeId()==42L),eq("job_one"));
        verifyNoInteractions(imports,twins);
    }
    private void ownedSimulation(long store){
        var body=JsonMapper.builder().build().createObjectNode().put("jobId","job_one").put("scenarioVersion",3).put("twinVersion",14);
        when(simulations.job(any(),eq("job_one"))).thenReturn(new RestScenarioSimulationClient.ScopedJob(store,"scn_one",body));
    }
    @Test void unavailableBothOwnersRemainUnavailable()throws Exception{
        when(imports.job(any(),eq("job_one"))).thenThrow(new BusinessException(ErrorCode.SERVICE_UNAVAILABLE));
        when(simulations.job(any(),eq("job_one"))).thenThrow(new BusinessException(ErrorCode.SERVICE_UNAVAILABLE));
        mvc.perform(get("/api/v1/businesses/biz_own/jobs/job_one").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own"))
            .andExpect(status().isServiceUnavailable());
    }
    @Test void retryExecutionFailureIsNotSentToAnotherOwner()throws Exception{
        ownedSimulation(42);
        when(simulations.retry(any(),any(),any(),anyLong(),anyLong())).thenThrow(new BusinessException(ErrorCode.SERVICE_UNAVAILABLE));
        mvc.perform(post("/api/v1/businesses/biz_own/jobs/job_one/retry").header("Idempotency-Key",UUID.randomUUID().toString())
            .requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")).andExpect(status().isServiceUnavailable());
        verify(imports,never()).retry(any(),any(),any());verify(twins,never()).retry(any(),any(),any());
        verify(simulations,times(1)).retry(any(),any(),any(),anyLong(),anyLong());
    }
    @Test void anotherStoreSimulationIsHidden()throws Exception{
        when(simulations.job(any(),eq("job_one"))).thenReturn(new RestScenarioSimulationClient.ScopedJob(99,"scn_one",JsonMapper.builder().build().createObjectNode()));
        mvc.perform(get("/api/v1/businesses/biz_own/jobs/job_one").requestAttr(GatewayAuthenticationFilter.USER_ID_ATTRIBUTE,"usr_own")).andExpect(status().isNotFound());
    }
}
