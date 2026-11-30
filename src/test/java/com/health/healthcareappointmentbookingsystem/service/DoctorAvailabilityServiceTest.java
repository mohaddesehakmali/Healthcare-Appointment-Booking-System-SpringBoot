package com.health.healthcareappointmentbookingsystem.service;

import com.health.healthcareappointmentbookingsystem.dto.dtoRequest.AvailabilityRequest;
import com.health.healthcareappointmentbookingsystem.dto.dtoResponse.TimeSlotResponse;
import com.health.healthcareappointmentbookingsystem.entity.*;
import com.health.healthcareappointmentbookingsystem.repository.AppointmentRepository;
import com.health.healthcareappointmentbookingsystem.repository.DoctorAvailabilityRepository;
import com.health.healthcareappointmentbookingsystem.repository.DoctorRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DoctorAvailabilityServiceTest {
    @Mock DoctorAvailabilityRepository availabilityRepository;
    @Mock AppointmentRepository appointmentRepository;
    @Mock DoctorRepository doctorRepository;
    @InjectMocks DoctorAvailabilityService service;

    private final LocalDate monday = LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.MONDAY));

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void splitsWorkingWindowIntoThirtyMinuteSlots() {
        when(availabilityRepository.findByDoctorIdAndDayOfWeek(20L, DayOfWeek.MONDAY))
                .thenReturn(List.of(window(LocalTime.of(9, 0), LocalTime.of(11, 0))));
        when(appointmentRepository.findByDoctorIdAndAppointmentDateTimeBetweenAndStatusIn(
                eq(20L), any(), any(), anyList())).thenReturn(List.of());

        List<TimeSlotResponse> slots = service.getAvailableSlots(20L, monday);

        assertThat(slots).extracting(TimeSlotResponse::getSlotStart).containsExactly(
                monday.atTime(9, 0), monday.atTime(9, 30), monday.atTime(10, 0), monday.atTime(10, 30));
        assertThat(slots.get(0).getSlotEnd()).isEqualTo(monday.atTime(9, 30));
    }

    @Test
    void bookedSlotsAreExcluded() {
        when(availabilityRepository.findByDoctorIdAndDayOfWeek(20L, DayOfWeek.MONDAY))
                .thenReturn(List.of(window(LocalTime.of(9, 0), LocalTime.of(10, 30))));
        Appointment booked = new Appointment();
        booked.setAppointmentDateTime(monday.atTime(9, 30));
        when(appointmentRepository.findByDoctorIdAndAppointmentDateTimeBetweenAndStatusIn(
                eq(20L), eq(monday.atStartOfDay()), eq(monday.plusDays(1).atStartOfDay()),
                eq(List.of(AppointmentStatus.PENDING, AppointmentStatus.CONFIRMED))))
                .thenReturn(List.of(booked));

        assertThat(service.getAvailableSlots(20L, monday))
                .extracting(TimeSlotResponse::getSlotStart)
                .containsExactly(monday.atTime(9, 0), monday.atTime(10, 0));
    }

    @Test
    void partialSlotAtEndOfWindowIsNotOffered() {
        when(availabilityRepository.findByDoctorIdAndDayOfWeek(20L, DayOfWeek.MONDAY))
                .thenReturn(List.of(window(LocalTime.of(9, 0), LocalTime.of(9, 45))));
        when(appointmentRepository.findByDoctorIdAndAppointmentDateTimeBetweenAndStatusIn(
                eq(20L), any(), any(), anyList())).thenReturn(List.of());

        assertThat(service.getAvailableSlots(20L, monday))
                .extracting(TimeSlotResponse::getSlotStart)
                .containsExactly(monday.atTime(9, 0));
    }

    @Test
    void dayWithoutWorkingHoursHasNoSlots() {
        when(availabilityRepository.findByDoctorIdAndDayOfWeek(20L, DayOfWeek.MONDAY)).thenReturn(List.of());

        assertThat(service.getAvailableSlots(20L, monday)).isEmpty();
        verifyNoInteractions(appointmentRepository);
    }

    @Test
    void doctorCanSaveWeeklyAvailability() {
        Doctor doctor = loggedInDoctor();
        AvailabilityRequest request = availability(LocalTime.of(9, 0), LocalTime.of(17, 0));

        service.setAvailability(request);

        ArgumentCaptor<DoctorAvailability> saved = ArgumentCaptor.forClass(DoctorAvailability.class);
        verify(availabilityRepository).save(saved.capture());
        assertThat(saved.getValue().getDoctor()).isSameAs(doctor);
        assertThat(saved.getValue().getDayOfWeek()).isEqualTo(DayOfWeek.MONDAY);
        assertThat(saved.getValue().getEndTime()).isEqualTo(LocalTime.of(17, 0));
    }

    @Test
    void endTimeMustBeAfterStartTime() {
        loggedInDoctor();

        assertThatThrownBy(() -> service.setAvailability(availability(LocalTime.of(12, 0), LocalTime.of(12, 0))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("End time must be after start time");
        verify(availabilityRepository, never()).save(any());
    }

    private Doctor loggedInDoctor() {
        User user = User.builder().id(2L).email("doctor@test.com").role(Role.DOCTOR).build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()));
        Doctor doctor = new Doctor();
        doctor.setId(20L);
        doctor.setUser(user);
        when(doctorRepository.findByUserId(2L)).thenReturn(Optional.of(doctor));
        return doctor;
    }

    private static AvailabilityRequest availability(LocalTime start, LocalTime end) {
        AvailabilityRequest request = new AvailabilityRequest();
        request.setDayOfWeek(DayOfWeek.MONDAY);
        request.setStartTime(start);
        request.setEndTime(end);
        return request;
    }

    private static DoctorAvailability window(LocalTime start, LocalTime end) {
        DoctorAvailability availability = new DoctorAvailability();
        availability.setDayOfWeek(DayOfWeek.MONDAY);
        availability.setStartTime(start);
        availability.setEndTime(end);
        return availability;
    }
}
