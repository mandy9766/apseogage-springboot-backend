package com.ssafy.apseogage.simulation.baseline.presentation;

import com.ssafy.apseogage.simulation.baseline.application.BaselineCalculationService;
import com.ssafy.apseogage.simulation.common.event.*;
import java.util.Map;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** Separate offset/processor from ACTIVE reevaluation; poll thread only durably accepts input references. */
@Component
@ConditionalOnProperty(name="apseogage.kafka.consumer.enabled",havingValue="true",matchIfMissing=true)
public class BaselineTwinUpdatedListener {
    private final BaselineCalculationService service;
    private final ObjectMapper mapper;
    public BaselineTwinUpdatedListener(BaselineCalculationService service,ObjectMapper mapper){this.service=service;this.mapper=mapper;}

    @KafkaListener(topics=Topics.FINANCIAL_TWIN_UPDATED,groupId="simulation-baseline-live")
    public void onMessage(ConsumerRecord<String,String> record) {
        EventEnvelope envelope;Map<String,Object> payload;
        try {
            envelope=mapper.readValue(record.value(),EventEnvelope.class);
            payload=mapper.convertValue(envelope.payload(),new TypeReference<Map<String,Object>>(){});
        } catch(RuntimeException malformed) {throw new IllegalArgumentException("Invalid baseline event envelope");}
        service.onTwinUpdated(envelope,payload);
    }
}
