package com.health.healthcareappointmentbookingsystem.messaging;

import com.health.healthcareappointmentbookingsystem.event.AppointmentEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Forwards appointment events to Kafka only after the booking transaction has committed,
 * so consumers never see an appointment that was rolled back.
 * The appointment id is the record key, which keeps all events of one appointment in order.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.kafka.enabled", havingValue = "true")
public class AppointmentEventKafkaPublisher {
    private final KafkaTemplate<String, AppointmentEvent> kafkaTemplate;
    private final String topic;

    public AppointmentEventKafkaPublisher(KafkaTemplate<String, AppointmentEvent> kafkaTemplate,
                                          @Value("${app.kafka.topic}") String topic) {
        this.kafkaTemplate = kafkaTemplate;
        this.topic = topic;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void publish(AppointmentEvent event) {
        kafkaTemplate.send(topic, String.valueOf(event.appointmentId()), event)
                .whenComplete((result, error) -> {
                    if (error != null) {
                        log.error("Failed to publish event for appointment {}", event.appointmentId(), error);
                    }
                });
    }
}
