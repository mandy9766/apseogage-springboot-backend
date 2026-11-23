package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.assertThat;
import com.ssafy.apseogage.financial.twin.application.TwinBuildWorker;
import com.ssafy.apseogage.financial.twin.infrastructure.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

class TwinBuildActivationTest {
    @ParameterizedTest @ValueSource(strings={"api","test","local"})
    void workerListenerAndRecoveryAreAbsentOutsideBatch(String profile) {
        try(var context=new AnnotationConfigApplicationContext()) {
            context.getEnvironment().setActiveProfiles(profile);
            context.register(TwinBuildWorker.class,TwinBuildListener.class,TwinBuildRecoveryScheduler.class);context.refresh();
            assertThat(context.getBeansOfType(TwinBuildWorker.class)).isEmpty();
            assertThat(context.getBeansOfType(TwinBuildListener.class)).isEmpty();
            assertThat(context.getBeansOfType(TwinBuildRecoveryScheduler.class)).isEmpty();
        }
    }
}
