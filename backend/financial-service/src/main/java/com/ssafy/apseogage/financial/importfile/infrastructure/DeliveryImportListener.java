package com.ssafy.apseogage.financial.importfile.infrastructure;

import com.ssafy.apseogage.financial.common.event.*;
import com.ssafy.apseogage.financial.importfile.application.DeliveryImportWorker;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
@Profile("batch")
public class DeliveryImportListener {
    private final ObjectMapper mapper;
    private final DeliveryImportWorker worker;
    public DeliveryImportListener(ObjectMapper mapper,DeliveryImportWorker worker) { this.mapper=mapper; this.worker=worker; }
    // An accepted Outbox event may be published before this group's first startup.
    // Replays are guarded by the durable Job/event identity and processed_event.
    @KafkaListener(topics=Topics.FINANCIAL_SYNC_REQUESTED,groupId="financial-delivery-import-v1",
        properties="auto.offset.reset=earliest")
    public void receive(String message) {
        var event=mapper.readValue(message,EventEnvelope.class);
        var payload=mapper.valueToTree(event.payload());
        // Existing sync variants belong to their own processor. Unknown import variants fail closed.
        if(!"IMPORT".equals(payload.path("jobType").asText())) return;
        worker.process(event);
    }
}
