package com.ssafy.apseogage.simulation.scenario;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.ssafy.apseogage.simulation.scenario.application.*;
import com.ssafy.apseogage.simulation.scenario.presentation.InternalScenarioDraftController;
import com.ssafy.apseogage.simulation.scenario.domain.ScenarioSnapshot;
import com.ssafy.apseogage.simulation.common.web.*;
import com.ssafy.apseogage.simulation.common.error.GlobalExceptionHandler;
import java.time.*;import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.http.MediaType;
import tools.jackson.databind.json.JsonMapper;
class InternalScenarioDraftControllerTest {
    ScenarioDraftAdmission admission=mock(ScenarioDraftAdmission.class);ScenarioDraftWorkspace workspace=mock(ScenarioDraftWorkspace.class);MockMvc mvc;
    @BeforeEach void setup(){mvc=MockMvcBuilders.standaloneSetup(new InternalScenarioDraftController(admission,workspace,JsonMapper.builder().build()))
        .setCustomArgumentResolvers(new InternalContextResolver()).setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC())).addFilters(new RequestIdFilter()).build();}
    MockHttpServletRequestBuilder scope(MockHttpServletRequestBuilder r){return r.header("X-User-Id","7").header("X-Business-Id","77").header("X-Store-Id","42").header("X-Internal-Caller","gateway-api");}
    @Test void createAndReplayHavePublicBodyEtagAndLocation() throws Exception {
        var created=new ScenarioDraftAdmission.Created("scn_one","plan",1,14,12,OffsetDateTime.parse("2026-09-17T12:00:00+09:00"));
        for(boolean reused:List.of(false,true)){
            when(admission.create(any(),any(),any())).thenReturn(new ScenarioDraftAdmission.Result(created,reused));
            mvc.perform(scope(post("/internal/scenarios")).header("Idempotency-Key",UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"plan\"}"))
                .andExpect(status().is(reused?200:201)).andExpect(header().string("ETag","\"1\""))
                .andExpect(header().string("Location","/internal/scenarios/scn_one"))
                .andExpect(jsonPath("$.status").value("DRAFT")).andExpect(jsonPath("$.cards").isEmpty());
        }
    }
    @Test void detailNeverSerializesInternalSnapshotFields() throws Exception {
        var input=new ScenarioSnapshot.VersionInput(3,88,"plan",12,null,null,null,null,null,null,null,null,OffsetDateTime.now(),7);
        when(workspace.read(any(),eq("scn_one"))).thenReturn(new ScenarioDraftWorkspace.Detail(ScenarioSnapshot.builder().scenarioId("scn_one").name("plan").status("DRAFT").input(input).build(),14));
        mvc.perform(scope(get("/internal/scenarios/scn_one"))).andExpect(status().isOk()).andExpect(header().string("ETag","\"3\""))
            .andExpect(jsonPath("$.twinVersion").value(14)).andExpect(jsonPath("$.input").doesNotExist())
            .andExpect(jsonPath("$.createdByUserId").doesNotExist()).andExpect(jsonPath("$.baseTwinVersionId").doesNotExist());
    }
    @Test void discardIs204AndDoesNotInventIfMatchRequirement() throws Exception {
        mvc.perform(scope(delete("/internal/scenarios/scn_one"))).andExpect(status().isNoContent());verify(workspace).discard(any(),eq("scn_one"),isNull());
    }
    @Test void discardPassesOptionalIfMatchVersion() throws Exception {
        mvc.perform(scope(delete("/internal/scenarios/scn_one")).header("If-Match","\"3\""))
            .andExpect(status().isNoContent());
        verify(workspace).discard(any(),eq("scn_one"),eq(3L));
    }
    @Test void onlyExplicitDraftListingIsAvailableInThisSlice() throws Exception {
        mvc.perform(scope(get("/internal/scenarios")).param("status","SAVED")).andExpect(status().isBadRequest());verifyNoInteractions(workspace);
    }
    @Test void copyReturnsOnlyTheDraftReceipt() throws Exception {
        var input=new ScenarioSnapshot.VersionInput(1,88,"copy",12,null,null,null,null,null,null,null,null,OffsetDateTime.now(),7);
        var copied=ScenarioSnapshot.builder().scenarioId("scn_copy").sourceScenarioId("scn_source").name("copy").status("DRAFT").input(input).build();
        when(workspace.copy(any(),eq("scn_source"),eq("copy"),eq(false))).thenReturn(copied);
        mvc.perform(scope(post("/internal/scenarios/scn_source/copy")).contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"copy\",\"useLatestTwin\":false}"))
            .andExpect(status().isCreated()).andExpect(header().string("Location","/internal/scenarios/scn_copy"))
            .andExpect(header().string("ETag","\"1\"")).andExpect(jsonPath("$.sourceScenarioId").value("scn_source"))
            .andExpect(jsonPath("$.evaluation").isEmpty()).andExpect(jsonPath("$.input").doesNotExist());
    }
    @Test void latestTwinCopyIsRejectedBeforeWorkspaceMutation() throws Exception {
        mvc.perform(scope(post("/internal/scenarios/scn_source/copy")).contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"copy\",\"useLatestTwin\":true}"))
            .andExpect(status().isBadRequest());
        verify(workspace,never()).copy(any(),any(),any(),anyBoolean());
    }
}
