package com.health.healthcareappointmentbookingsystem.messaging;

import com.health.healthcareappointmentbookingsystem.event.AppointmentEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Notification consumer: reacts to appointment events independently of the booking API.
 * In production this would send e-mail or SMS; here it records the notification in the log.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.kafka.enabled", havingValue = "true")
public class AppointmentNotificationListener {

    @KafkaListener(topics = "${app.kafka.topic}", groupId = "notification-service")
    public void onAppointmentEvent(AppointmentEvent event) {
        log.info(describe(event));
    }

    static String describe(AppointmentEvent event) {
        String action = switch (event.status()) {
            case PENDING -> "requested";
            case CONFIRMED -> "confirmed";
            case REJECTED -> "rejected";
            case CANCELLED -> "cancelled";
        };
        return "Notify patient %d and doctor %d: appointment %d at %s was %s"
                .formatted(event.patientId(), event.doctorId(), event.appointmentId(),
                        event.appointmentDateTime(), action);
    }
}
