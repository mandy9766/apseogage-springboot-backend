package com.ssafy.apseogage.simulation.run;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.apseogage.simulation.common.error.GlobalExceptionHandler;
import com.ssafy.apseogage.simulation.common.web.InternalContextResolver;
import com.ssafy.apseogage.simulation.optimization.application.OperatingProfileService;
import com.ssafy.apseogage.simulation.optimization.presentation.OperatingProfileController;
import com.ssafy.apseogage.simulation.run.application.*;
import com.ssafy.apseogage.simulation.run.domain.JobStatus;
import com.ssafy.apseogage.simulation.run.presentation.InternalSimulationJobController;
import java.time.Clock;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class SimulationUserContextControllerTest {
    private final SimulationJobIntake intake = mock(SimulationJobIntake.class);
    private final OperatingProfileService profiles = mock(OperatingProfileService.class);
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.standaloneSetup(
                new InternalSimulationJobController(intake, mock(SimulationJobQuery.class),
                        mock(SimulationJobRetry.class), mock(SimulationJobCancel.class)),
                new OperatingProfileController(profiles))
                .setCustomArgumentResolvers(new InternalContextResolver())
                .setControllerAdvice(new GlobalExceptionHandler(Clock.systemUTC())).build();
        when(intake.accept(any())).thenReturn(new SimulationJobIntake.IntakeResult(
                "job_test", "SIMULATION", JobStatus.QUEUED, 7L, 18, Instant.now(), false, null));
        when(profiles.evaluate(any())).thenReturn(new OperatingProfileService.Outcome(null,
                new OperatingProfileService.AcceptedJob("job_opt", "OPTIMIZATION", "QUEUED", false)));
    }

    private MockHttpServletRequestBuilder request(String endpoint) {
        String body = endpoint.equals("simulation-jobs") ? """
                {"businessId":77,"storeId":42,"scenarioId":"scn_test","jobType":"SIMULATION",
                 "scenarioVersion":7,"twinVersion":18,"input":{}}
                """ : """
                {"businessId":77,"storeId":42,"scenarioId":"scn_test","autoPlace":true,
                 "expectedScenarioVersion":7,"expectedTwinVersion":18,
                 "operatingPolicy":{"profileType":"KEEP_RESERVE","reserveRatio":0.1,
                  "basis":"BASELINE_REVENUE","targetMetric":"MONTH_END_CASH_BALANCE",
                  "policyVersion":"V6_20260908"}}
                """;
        return post("/internal/" + endpoint).header("Idempotency-Key", "key-user")
                .header("X-Business-Id", "77").header("X-Store-Id", "42")
                .header("X-Internal-Caller", "gateway-api").header("X-Request-Id", "req-user")
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @ParameterizedTest
    @ValueSource(strings = {"simulation-jobs", "operating-profiles"})
    void missingActorIsUnauthorizedBeforeApplicationCall(String endpoint) throws Exception {
        mvc.perform(request(endpoint)).andExpect(status().isUnauthorized());
        verifyNoInteractions(intake, profiles);
    }

    @ParameterizedTest
    @ValueSource(strings = {"simulation-jobs", "operating-profiles"})
    void bodyCannotOverrideAuthenticatedBusiness(String endpoint) throws Exception {
        var request = request(endpoint).header("X-User-Id", "953");
        request.with(servlet -> { servlet.removeHeader("X-Business-Id"); servlet.addHeader("X-Business-Id", "99"); return servlet; });
        mvc.perform(request).andExpect(status().isNotFound());
        verifyNoInteractions(intake, profiles);
    }

    @Test
    void intakeUsesHeaderActor() throws Exception {
        mvc.perform(request("simulation-jobs").header("X-User-Id", "953")).andExpect(status().isAccepted());
        var command = ArgumentCaptor.forClass(SimulationJobIntake.IntakeCommand.class);
        verify(intake).accept(command.capture());
        assertThat(command.getValue().requestedByUserId()).isEqualTo(953L);
    }

    @Test
    void optimizationUsesHeaderActor() throws Exception {
        mvc.perform(request("operating-profiles").header("X-User-Id", "953")).andExpect(status().isAccepted());
        var command = ArgumentCaptor.forClass(OperatingProfileService.Command.class);
        verify(profiles).evaluate(command.capture());
        assertThat(command.getValue().requestedByUserId()).isEqualTo(953L);
    }
}
