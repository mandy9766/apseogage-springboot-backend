package com.ssafy.apseogage.simulation.baseline;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.ssafy.apseogage.simulation.baseline.application.*;
import com.ssafy.apseogage.simulation.baseline.presentation.BaselineTwinUpdatedListener;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import tools.jackson.databind.ObjectMapper;

class BaselineListenerTest {
    @ParameterizedTest @CsvSource({"missing,missing,true","false,true,true","true,true,true","true,false,false","false,false,false","missing,false,false"})
    void baselineUsesKafkaGateIndependentlyOfActiveReevaluation(String automatic,String kafka,boolean present) {
        var runner=new ApplicationContextRunner().withBean(BaselineCalculationService.class,()->mock(BaselineCalculationService.class))
                .withBean(ObjectMapper.class,ObjectMapper::new).withUserConfiguration(BaselineTwinUpdatedListener.class);
        if(!automatic.equals("missing"))runner=runner.withPropertyValues("apseogage.reevaluation.automatic.enabled="+automatic);
        if(!kafka.equals("missing"))runner=runner.withPropertyValues("apseogage.kafka.consumer.enabled="+kafka);
        runner.run(context -> assertThat(context.getBeansOfType(BaselineTwinUpdatedListener.class)).hasSize(present?1:0));
    }
}
