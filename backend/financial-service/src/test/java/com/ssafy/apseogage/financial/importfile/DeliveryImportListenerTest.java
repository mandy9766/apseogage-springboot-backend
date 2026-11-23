package com.ssafy.apseogage.financial.importfile;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import com.ssafy.apseogage.financial.common.event.EventEnvelope;
import com.ssafy.apseogage.financial.common.event.Topics;
import com.ssafy.apseogage.financial.importfile.application.DeliveryImportWorker;
import com.ssafy.apseogage.financial.importfile.infrastructure.DeliveryImportListener;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.testcontainers.kafka.KafkaContainer;
import tools.jackson.databind.ObjectMapper;

class DeliveryImportListenerTest {
    @Test
    void firstConsumerStartProcessesImportAlreadyPublishedByOutbox() throws Exception {
        try (var kafka = new KafkaContainer("apache/kafka:4.1.2")) {
            kafka.start();
            var mapper = new ObjectMapper();
            var event = new EventEnvelope(UUID.randomUUID(), Topics.FINANCIAL_SYNC_REQUESTED, 1,
                Instant.now(), 47L, Map.of("jobId", "job_test", "importId", "imp_test",
                    "jobType", "IMPORT", "storeId", 42));
            // A durable intake can be published before the new consumer group first joins.
            try (var producer = new KafkaProducer<String, String>(Map.of(
                    "bootstrap.servers", kafka.getBootstrapServers(),
                    "key.serializer", StringSerializer.class.getName(),
                    "value.serializer", StringSerializer.class.getName()))) {
                producer.send(new ProducerRecord<>(Topics.FINANCIAL_SYNC_REQUESTED,
                    event.kafkaKey(), mapper.writeValueAsString(event))).get();
            }
            var worker = mock(DeliveryImportWorker.class);
            try (var context = new AnnotationConfigApplicationContext()) {
                context.getEnvironment().setActiveProfiles("batch");
                context.register(KafkaConfiguration.class);
                context.registerBean("kafkaListenerContainerFactory", ConcurrentKafkaListenerContainerFactory.class,
                    () -> {
                        var factory = new ConcurrentKafkaListenerContainerFactory<String, String>();
                        factory.setConsumerFactory(new DefaultKafkaConsumerFactory<>(Map.of(
                            "bootstrap.servers", kafka.getBootstrapServers(),
                            "key.deserializer", StringDeserializer.class.getName(),
                            "value.deserializer", StringDeserializer.class.getName(),
                            "enable.auto.commit", false,
                            "auto.offset.reset", "latest")));
                        return factory;
                    });
                context.registerBean(DeliveryImportListener.class, () -> new DeliveryImportListener(mapper, worker));
                context.refresh();
                verify(worker, timeout(15000)).process(argThat(received -> received.eventId().equals(event.eventId())));
            }
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableKafka
    static class KafkaConfiguration {}
}
