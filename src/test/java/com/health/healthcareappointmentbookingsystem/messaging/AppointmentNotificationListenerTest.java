package com.health.healthcareappointmentbookingsystem.messaging;

import com.health.healthcareappointmentbookingsystem.entity.AppointmentStatus;
import com.health.healthcareappointmentbookingsystem.event.AppointmentEvent;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.kafka.support.serializer.JsonSerializer;

import java.time.Instant;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class AppointmentNotificationListenerTest {
    private final AppointmentEvent event = new AppointmentEvent(42L, 10L, 20L, AppointmentStatus.CONFIRMED,
            LocalDateTime.of(2030, 1, 7, 9, 30), Instant.parse("2030-01-01T08:00:00Z"));

    @Test
    void describesConfirmedAppointmentForBothParties() {
        assertThat(AppointmentNotificationListener.describe(event))
                .isEqualTo("Notify patient 10 and doctor 20: appointment 42 at 2030-01-07T09:30 was confirmed");
    }

    @Test
    void eventSurvivesKafkaJsonRoundTrip() {
        try (JsonSerializer<AppointmentEvent> serializer = new JsonSerializer<>();
             JsonDeserializer<AppointmentEvent> deserializer = new JsonDeserializer<>(AppointmentEvent.class, false)) {
            byte[] payload = serializer.serialize("appointment-events", event);
            assertThat(deserializer.deserialize("appointment-events", payload)).isEqualTo(event);
        }
    }
}
