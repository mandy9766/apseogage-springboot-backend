package com.ssafy.apseogage.simulation.reevaluation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.ArgumentMatchers.any;

import com.ssafy.apseogage.simulation.reevaluation.application.TwinUpdatedReevaluation;
import com.ssafy.apseogage.simulation.reevaluation.presentation.FinancialTwinUpdatedListener;
import com.ssafy.apseogage.simulation.run.application.SimulationJobExecutor;
import com.ssafy.apseogage.simulation.run.presentation.SimulationJobListener;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;

class AutomaticReevaluationGateTest {
    @ParameterizedTest
    @CsvSource({"missing,missing,false,true", "false,true,false,true", "true,true,true,true",
            "true,false,false,false", "false,false,false,false", "missing,false,false,false", "true,missing,true,true"})
    void automaticReevaluationNeedsExplicitOptInAndSharedConsumerGate(
            String automatic, String consumer, boolean automaticPresent, boolean jobPresent) {
        var context = new ApplicationContextRunner()
                .withPropertyValues("apseogage.automatic-reevaluation.service-token=synthetic-system-token-0123456789-ab")
                .withPropertyValues("apseogage.reevaluation.automatic.allowed-business-ids=41",
                        "apseogage.reevaluation.automatic.consumer-group-id=simulation-twin-canary-test-v1")
                .withBean(TwinUpdatedReevaluation.class, () -> mock(TwinUpdatedReevaluation.class))
                .withBean(SimulationJobExecutor.class, () -> mock(SimulationJobExecutor.class))
                .withBean(ObjectMapper.class, ObjectMapper::new)
                .withUserConfiguration(FinancialTwinUpdatedListener.class, SimulationJobListener.class);
        if (!"missing".equals(automatic)) context = context.withPropertyValues("apseogage.reevaluation.automatic.enabled=" + automatic);
        if (!"missing".equals(consumer)) context = context.withPropertyValues("apseogage.kafka.consumer.enabled=" + consumer);
        context.run(result -> {
            assertThat(result.getBeansOfType(FinancialTwinUpdatedListener.class)).hasSize(automaticPresent ? 1 : 0);
            assertThat(result.getBeansOfType(SimulationJobListener.class)).hasSize(jobPresent ? 1 : 0);
        });
    }

    private ApplicationContextRunner canaryContext() {
        return new ApplicationContextRunner()
                .withPropertyValues("apseogage.reevaluation.automatic.enabled=true",
                        "apseogage.automatic-reevaluation.service-token=synthetic-system-token-0123456789-ab",
                        "apseogage.reevaluation.automatic.allowed-business-ids=41, 43",
                        "apseogage.reevaluation.automatic.consumer-group-id=simulation-twin-canary-test-v1")
                .withBean(TwinUpdatedReevaluation.class, () -> mock(TwinUpdatedReevaluation.class))
                .withBean(ObjectMapper.class, ObjectMapper::new)
                .withUserConfiguration(FinancialTwinUpdatedListener.class);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "*", "0", "-1", "41,", "41,,43", "41,no", "9223372036854775808"})
    void invalidScopeCannotEnableAutomaticReevaluation(String ids) {
        canaryContext().withPropertyValues("apseogage.reevaluation.automatic.allowed-business-ids=" + (ids == null ? "" : ids))
                .run(context -> assertThat(context).hasFailed());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "simulation-twin-live", "simulation-twin-canary-", "simulation-twin-canary-bad group"})
    void unsafeConsumerGroupCannotStart(String group) {
        canaryContext().withPropertyValues("apseogage.reevaluation.automatic.consumer-group-id=" + group)
                .run(context -> assertThat(context).hasFailed());
    }

    @ParameterizedTest
    @ValueSource(longs = {41, 43, 42})
    void onlyAllowedBusinessesReachAdmissionAndIdempotencyClaim(long businessId) {
        canaryContext().run(context -> {
            var listener = context.getBean(FinancialTwinUpdatedListener.class);
            listener.onMessage(new ConsumerRecord<>("FINANCIAL_TWIN_UPDATED", 0, 0, Long.toString(businessId), """
                    {"eventId":"e71e6eb0-2b48-443f-ae1a-a2587e87b413","eventType":"FINANCIAL_TWIN_UPDATED",
                     "schemaVersion":1,"occurredAt":"2026-09-19T00:00:00Z","businessId":%d,
                     "payload":{"storeId":1,"twinVersion":2,"changeReason":"SETTLEMENT_MATCHED"}}
                    """.formatted(businessId)));
            var admission = context.getBean(TwinUpdatedReevaluation.class);
            if (businessId == 42) verifyNoInteractions(admission);
            else verify(admission).onTwinUpdated(any(), any());
        });
    }

    @Test
    void listenerUsesDedicatedGroupInsteadOfSharedLiveOffsets() throws Exception {
        var annotation = FinancialTwinUpdatedListener.class.getMethod("onMessage", ConsumerRecord.class)
                .getAnnotation(KafkaListener.class);
        canaryContext().run(context -> assertThat(context.getEnvironment().resolvePlaceholders(annotation.groupId()))
                .isEqualTo("simulation-twin-canary-test-v1"));
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1})
    void malformedBusinessScopeStillFailsInsteadOfBeingAcknowledgedAsExcluded(long businessId) {
        canaryContext().run(context -> assertThatThrownBy(() ->
                context.getBean(FinancialTwinUpdatedListener.class).onMessage(new ConsumerRecord<>(
                        "FINANCIAL_TWIN_UPDATED", 0, 0, Long.toString(businessId), """
                        {"eventId":"e71e6eb0-2b48-443f-ae1a-a2587e87b413","eventType":"FINANCIAL_TWIN_UPDATED",
                         "schemaVersion":1,"occurredAt":"2026-09-19T00:00:00Z","businessId":%d,
                         "payload":{"storeId":1,"twinVersion":2}}
                        """.formatted(businessId))))
                .isInstanceOf(IllegalArgumentException.class));
    }
    @org.junit.jupiter.api.Test
    void explicitOptInWithoutSystemCredentialFailsStartup() {
        new ApplicationContextRunner()
                .withPropertyValues("apseogage.reevaluation.automatic.enabled=true",
                        "apseogage.reevaluation.automatic.allowed-business-ids=41",
                        "apseogage.reevaluation.automatic.consumer-group-id=simulation-twin-canary-test-v1")
                .withBean(TwinUpdatedReevaluation.class, () -> mock(TwinUpdatedReevaluation.class))
                .withBean(ObjectMapper.class, ObjectMapper::new)
                .withUserConfiguration(FinancialTwinUpdatedListener.class)
                .run(context -> assertThat(context).hasFailed());
    }
}
