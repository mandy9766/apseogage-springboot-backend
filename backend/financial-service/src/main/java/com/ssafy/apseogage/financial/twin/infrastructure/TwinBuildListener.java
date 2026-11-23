package com.ssafy.apseogage.financial.twin.infrastructure;

import com.ssafy.apseogage.financial.common.event.*;
import com.ssafy.apseogage.financial.twin.application.TwinBuildWorker;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
@Profile("batch")
@ConditionalOnProperty(name="apseogage.kafka.consumer.enabled",havingValue="true",matchIfMissing=true)
public class TwinBuildListener {
    private final ObjectMapper mapper;
    private final TwinBuildWorker worker;
    public TwinBuildListener(ObjectMapper mapper,TwinBuildWorker worker){this.mapper=mapper;this.worker=worker;}
    @KafkaListener(topics=Topics.FINANCIAL_SYNC_REQUESTED,groupId="financial-twin-build-v1",properties="auto.offset.reset=earliest")
    public void receive(String message) {
        var event=mapper.readValue(message,EventEnvelope.class);
        if(!"TWIN_BUILD".equals(mapper.valueToTree(event.payload()).path("jobType").asString()))return;
        worker.process(event);
    }
}
