package com.health.healthcareappointmentbookingsystem.service;

import com.health.healthcareappointmentbookingsystem.dto.dtoRequest.AppointmentRequest;
import com.health.healthcareappointmentbookingsystem.entity.*;
import com.health.healthcareappointmentbookingsystem.repository.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.*;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Booking validation rules and appointment status transitions
 * (PENDING -> CONFIRMED / REJECTED / CANCELLED).
 */
@ExtendWith(MockitoExtension.class)
class AppointmentLifecycleTest {
    @Mock AppointmentRepository appointmentRepository;
    @Mock PatientRepository patientRepository;
    @Mock DoctorRepository doctorRepository;
    @Mock DoctorAvailabilityRepository availabilityRepository;
    @Mock ApplicationEventPublisher eventPublisher;
    @InjectMocks AppointmentService service;

    User patientUser;
    User doctorUser;
    Patient patient;
    Doctor doctor;

    @BeforeEach
    void setUp() {
        patientUser = User.builder().id(1L).email("patient@test.com").role(Role.PATIENT).build();
        doctorUser = User.builder().id(2L).email("doctor@test.com").role(Role.DOCTOR).build();

        patient = new Patient();
        patient.setId(10L);
        patient.setUser(patientUser);
        patient.setFullName("Jane Patient");
        patient.setDateOfBirth(LocalDate.now().minusYears(30));

        doctor = new Doctor();
        doctor.setId(20L);
        doctor.setUser(doctorUser);
        doctor.setFullName("Dr. Smith");
        doctor.setSpecialization(Specialization.CARDIOLOGY);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    // ---------- booking validation ----------

    @Test
    void bookingInThePastIsRejected() {
        loginAs(patientUser);
        when(patientRepository.findByUserId(1L)).thenReturn(Optional.of(patient));

        assertThatThrownBy(() -> service.bookAppointment(request(LocalDate.now().minusDays(1).atTime(10, 0))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("future 30-minute slot");
    }

    @Test
    void bookingOutsideHalfHourGridIsRejected() {
        loginAs(patientUser);
        when(patientRepository.findByUserId(1L)).thenReturn(Optional.of(patient));

        assertThatThrownBy(() -> service.bookAppointment(request(nextMonday().atTime(10, 15))))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(doctorRepository, appointmentRepository);
    }

    @Test
    void bookingThatEndsAfterWorkingHoursIsRejected() {
        loginAs(patientUser);
        when(patientRepository.findByUserId(1L)).thenReturn(Optional.of(patient));
        when(doctorRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(doctor));
        when(availabilityRepository.findByDoctorIdAndDayOfWeek(20L, DayOfWeek.MONDAY))
                .thenReturn(List.of(window(9, 17)));

        // 17:00 would end at 17:30, outside the 09:00–17:00 window
        assertThatThrownBy(() -> service.bookAppointment(request(nextMonday().atTime(17, 0))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not available");
    }

    @Test
    void lastSlotOfTheDayCanBeBooked() {
        loginAs(patientUser);
        when(patientRepository.findByUserId(1L)).thenReturn(Optional.of(patient));
        when(doctorRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(doctor));
        when(availabilityRepository.findByDoctorIdAndDayOfWeek(20L, DayOfWeek.MONDAY))
                .thenReturn(List.of(window(9, 17)));
        when(appointmentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var result = service.bookAppointment(request(nextMonday().atTime(16, 30)));

        assertThat(result.getStatus()).isEqualTo(AppointmentStatus.PENDING);
        assertThat(result.getDoctorName()).isEqualTo("Dr. Smith");
    }

    @Test
    void bookingForUnknownDoctorFails() {
        loginAs(patientUser);
        when(patientRepository.findByUserId(1L)).thenReturn(Optional.of(patient));
        when(doctorRepository.findByIdForUpdate(20L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.bookAppointment(request(nextMonday().atTime(10, 0))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Doctor not found");
    }

    @Test
    void userWithoutPatientProfileCannotBook() {
        loginAs(patientUser);
        when(patientRepository.findByUserId(1L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.bookAppointment(request(nextMonday().atTime(10, 0))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Patient profile not found");
    }

    @Test
    void patientWithoutBirthDateCannotBook() {
        loginAs(patientUser);
        patient.setDateOfBirth(null);
        when(patientRepository.findByUserId(1L)).thenReturn(Optional.of(patient));

        assertThatThrownBy(() -> service.bookAppointment(request(nextMonday().atTime(10, 0))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("birth date");
    }

    // ---------- confirm / reject ----------

    @Test
    void assignedDoctorCanConfirmPendingAppointment() {
        loginAs(doctorUser);
        Appointment appointment = appointment(AppointmentStatus.PENDING);
        when(appointmentRepository.findById(99L)).thenReturn(Optional.of(appointment));
        when(appointmentRepository.save(appointment)).thenReturn(appointment);

        assertThat(service.confirmAppointment(99L).getStatus()).isEqualTo(AppointmentStatus.CONFIRMED);
    }

    @Test
    void assignedDoctorCanRejectPendingAppointment() {
        loginAs(doctorUser);
        Appointment appointment = appointment(AppointmentStatus.PENDING);
        when(appointmentRepository.findById(99L)).thenReturn(Optional.of(appointment));
        when(appointmentRepository.save(appointment)).thenReturn(appointment);

        assertThat(service.rejectAppointment(99L).getStatus()).isEqualTo(AppointmentStatus.REJECTED);
    }

    @Test
    void patientCannotConfirmOwnAppointment() {
        loginAs(patientUser);
        when(appointmentRepository.findById(99L)).thenReturn(Optional.of(appointment(AppointmentStatus.PENDING)));

        assertThatThrownBy(() -> service.confirmAppointment(99L)).isInstanceOf(AccessDeniedException.class);
        verify(appointmentRepository, never()).save(any());
    }

    @ParameterizedTest
    @EnumSource(value = AppointmentStatus.class, names = {"CONFIRMED", "REJECTED", "CANCELLED"})
    void onlyPendingAppointmentsCanBeConfirmed(AppointmentStatus current) {
        loginAs(doctorUser);
        when(appointmentRepository.findById(99L)).thenReturn(Optional.of(appointment(current)));

        assertThatThrownBy(() -> service.confirmAppointment(99L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Only pending");
    }

    @Test
    void confirmingUnknownAppointmentFails() {
        when(appointmentRepository.findById(404L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.confirmAppointment(404L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Appointment not found");
    }

    // ---------- cancel ----------

    @Test
    void assignedDoctorCanCancelConfirmedAppointment() {
        loginAs(doctorUser);
        Appointment appointment = appointment(AppointmentStatus.CONFIRMED);
        when(appointmentRepository.findById(99L)).thenReturn(Optional.of(appointment));
        when(appointmentRepository.save(appointment)).thenReturn(appointment);

        assertThat(service.cancelAppointment(99L).getStatus()).isEqualTo(AppointmentStatus.CANCELLED);
    }

    @Test
    void adminCanCancelAnyAppointment() {
        loginAs(User.builder().id(7L).email("admin@test.com").role(Role.ADMIN).build());
        Appointment appointment = appointment(AppointmentStatus.PENDING);
        when(appointmentRepository.findById(99L)).thenReturn(Optional.of(appointment));
        when(appointmentRepository.save(appointment)).thenReturn(appointment);

        assertThat(service.cancelAppointment(99L).getStatus()).isEqualTo(AppointmentStatus.CANCELLED);
    }

    @ParameterizedTest
    @EnumSource(value = AppointmentStatus.class, names = {"REJECTED", "CANCELLED"})
    void closedAppointmentsCannotBeCancelled(AppointmentStatus current) {
        loginAs(patientUser);
        when(appointmentRepository.findById(99L)).thenReturn(Optional.of(appointment(current)));

        assertThatThrownBy(() -> service.cancelAppointment(99L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("may be cancelled");
    }

    // ---------- listings ----------

    @Test
    void doctorSeesOnlyPendingAppointmentsInPendingList() {
        loginAs(doctorUser);
        when(doctorRepository.findByUserId(2L)).thenReturn(Optional.of(doctor));
        when(appointmentRepository.findByDoctorIdAndStatus(20L, AppointmentStatus.PENDING))
                .thenReturn(List.of(appointment(AppointmentStatus.PENDING)));

        assertThat(service.getPendingAppointmentsForDoctor())
                .singleElement()
                .satisfies(a -> assertThat(a.getStatus()).isEqualTo(AppointmentStatus.PENDING));
    }

    @Test
    void patientListUsesOwnPatientProfile() {
        loginAs(patientUser);
        when(patientRepository.findByUserId(1L)).thenReturn(Optional.of(patient));
        when(appointmentRepository.findByPatientId(10L)).thenReturn(List.of(appointment(AppointmentStatus.CONFIRMED)));

        assertThat(service.getMyAppointmentsAsPatient()).hasSize(1);
        verify(appointmentRepository).findByPatientId(10L);
    }

    // ---------- helpers ----------

    private void loginAs(User user) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()));
    }

    private static LocalDate nextMonday() {
        return LocalDate.now().with(java.time.temporal.TemporalAdjusters.next(DayOfWeek.MONDAY));
    }

    private static AppointmentRequest request(LocalDateTime start) {
        AppointmentRequest request = new AppointmentRequest();
        request.setDoctorId(20L);
        request.setAppointmentDateTime(start);
        request.setReasonForVisit("Checkup");
        return request;
    }

    private static DoctorAvailability window(int startHour, int endHour) {
        DoctorAvailability availability = new DoctorAvailability();
        availability.setDayOfWeek(DayOfWeek.MONDAY);
        availability.setStartTime(LocalTime.of(startHour, 0));
        availability.setEndTime(LocalTime.of(endHour, 0));
        return availability;
    }

    private Appointment appointment(AppointmentStatus status) {
        Appointment appointment = new Appointment();
        appointment.setId(99L);
        appointment.setPatient(patient);
        appointment.setDoctor(doctor);
        appointment.setAppointmentDateTime(nextMonday().atTime(10, 0));
        appointment.setStatus(status);
        return appointment;
    }
}
