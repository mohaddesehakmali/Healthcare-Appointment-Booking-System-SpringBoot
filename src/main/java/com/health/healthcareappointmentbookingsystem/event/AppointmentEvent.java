package com.health.healthcareappointmentbookingsystem.event;

import com.health.healthcareappointmentbookingsystem.entity.Appointment;
import com.health.healthcareappointmentbookingsystem.entity.AppointmentStatus;

import java.time.Instant;
import java.time.LocalDateTime;

/**
 * Domain event emitted whenever an appointment is created or changes status.
 * It is published to Kafka after the database transaction commits.
 */
public record AppointmentEvent(
        Long appointmentId,
        Long patientId,
        Long doctorId,
        AppointmentStatus status,
        LocalDateTime appointmentDateTime,
        Instant occurredAt) {

    public static AppointmentEvent from(Appointment appointment) {
        return new AppointmentEvent(
                appointment.getId(),
                appointment.getPatient().getId(),
                appointment.getDoctor().getId(),
                appointment.getStatus(),
                appointment.getAppointmentDateTime(),
                Instant.now());
    }
}
