package com.health.healthcareappointmentbookingsystem.messaging;

import com.health.healthcareappointmentbookingsystem.entity.AppointmentStatus;
import com.health.healthcareappointmentbookingsystem.event.AppointmentEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.concurrent.CompletableFuture;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AppointmentEventKafkaPublisherTest {
    @Mock KafkaTemplate<String, AppointmentEvent> kafkaTemplate;

    @Test
    void sendsEventToTopicKeyedByAppointmentId() {
        AppointmentEvent event = new AppointmentEvent(42L, 10L, 20L, AppointmentStatus.CONFIRMED,
                LocalDateTime.of(2030, 1, 7, 9, 30), Instant.now());
        when(kafkaTemplate.send(anyString(), anyString(), any())).thenReturn(new CompletableFuture<>());

        new AppointmentEventKafkaPublisher(kafkaTemplate, "appointment-events").publish(event);

        verify(kafkaTemplate).send("appointment-events", "42", event);
    }
}
