package com.health.healthcareappointmentbookingsystem.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.health.healthcareappointmentbookingsystem.entity.Doctor;
import com.health.healthcareappointmentbookingsystem.repository.DoctorRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * End-to-end tests through the real HTTP layer, Spring Security filter chain,
 * JWT authentication and an in-memory H2 database.
 */
@SpringBootTest
@AutoConfigureMockMvc
class AppointmentApiIntegrationTest {
    private static final String PASSWORD = "password123";

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired DoctorRepository doctorRepository;

    private final LocalDate monday = LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.MONDAY));

    @Test
    void fullBookingFlowFromRegistrationToConfirmation() throws Exception {
        String doctorEmail = unique("doctor");
        String doctorToken = registerDoctor(doctorEmail);
        String patientToken = registerPatient(unique("patient"));
        Long doctorId = doctorIdFor(doctorEmail);

        // doctor publishes Monday 09:00–12:00 => six 30-minute slots
        mockMvc.perform(post("/api/availability").header("Authorization", bearer(doctorToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("dayOfWeek", "MONDAY", "startTime", "09:00", "endTime", "12:00"))))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/availability/{id}/slots", doctorId).param("date", monday.toString())
                        .header("Authorization", bearer(patientToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(6)));

        // patient books 10:00
        Map<String, Object> booking = Map.of("doctorId", doctorId,
                "appointmentDateTime", monday.atTime(10, 0).toString(), "reasonForVisit", "Annual checkup");
        MvcResult booked = mockMvc.perform(post("/api/appointments").header("Authorization", bearer(patientToken))
                        .contentType(MediaType.APPLICATION_JSON).content(json(booking)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.doctorName").value("Dr. Integration"))
                .andReturn();
        long appointmentId = read(booked).get("id").asLong();

        // the same slot cannot be booked twice and disappears from the free slots
        mockMvc.perform(post("/api/appointments").header("Authorization", bearer(patientToken))
                        .contentType(MediaType.APPLICATION_JSON).content(json(booking)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("already booked")));

        mockMvc.perform(get("/api/availability/{id}/slots", doctorId).param("date", monday.toString())
                        .header("Authorization", bearer(patientToken)))
                .andExpect(jsonPath("$", hasSize(5)));

        // a patient may not confirm; the assigned doctor can
        mockMvc.perform(patch("/api/appointments/{id}/confirm", appointmentId).header("Authorization", bearer(patientToken)))
                .andExpect(status().isForbidden());

        mockMvc.perform(patch("/api/appointments/{id}/confirm", appointmentId).header("Authorization", bearer(doctorToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));

        mockMvc.perform(get("/api/appointments/me/patient").header("Authorization", bearer(patientToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("CONFIRMED"));
    }

    @Test
    void patientCanCancelOwnAppointmentButNotAnotherPatients() throws Exception {
        String doctorEmail = unique("doctor");
        String doctorToken = registerDoctor(doctorEmail);
        String owner = registerPatient(unique("owner"));
        String stranger = registerPatient(unique("stranger"));
        Long doctorId = doctorIdFor(doctorEmail);

        mockMvc.perform(post("/api/availability").header("Authorization", bearer(doctorToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("dayOfWeek", "MONDAY", "startTime", "13:00", "endTime", "14:00"))))
                .andExpect(status().isCreated());

        MvcResult booked = mockMvc.perform(post("/api/appointments").header("Authorization", bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("doctorId", doctorId, "appointmentDateTime", monday.atTime(13, 0).toString()))))
                .andExpect(status().isCreated()).andReturn();
        long id = read(booked).get("id").asLong();

        mockMvc.perform(patch("/api/appointments/{id}/cancel", id).header("Authorization", bearer(stranger)))
                .andExpect(status().isForbidden());

        mockMvc.perform(patch("/api/appointments/{id}/cancel", id).header("Authorization", bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    void protectedEndpointRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/appointments/me/patient"))
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isIn(401, 403));
    }

    @Test
    void invalidTokenIsRejectedWith401() throws Exception {
        mockMvc.perform(get("/api/appointments/me/patient").header("Authorization", "Bearer not-a-real-token"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void doctorCannotBookAppointments() throws Exception {
        String doctorToken = registerDoctor(unique("doctor"));

        mockMvc.perform(post("/api/appointments").header("Authorization", bearer(doctorToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("doctorId", 1, "appointmentDateTime", monday.atTime(10, 0).toString()))))
                .andExpect(status().isForbidden());
    }

    @Test
    void loginReturnsTokenForCorrectPasswordOnly() throws Exception {
        String email = unique("login");
        registerPatient(email);

        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", PASSWORD))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.role").value("PATIENT"));

        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", "wrong-password"))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void registrationValidatesInput() throws Exception {
        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("fullName", "X", "email", "not-an-email", "password", "short", "role", "PATIENT"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(allOf(containsString("email"), containsString("password"))));
    }

    @Test
    void adminAccountsCannotBeSelfRegistered() throws Exception {
        Map<String, Object> request = patientRequest(unique("admin"));
        request.put("role", "ADMIN");

        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(json(request)))
                .andExpect(status().isConflict());
    }

    @Test
    void duplicateEmailIsRejected() throws Exception {
        String email = unique("dup");
        registerPatient(email);

        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json(patientRequest(email))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("already registered")));
    }

    // ---------- helpers ----------

    private String registerPatient(String email) throws Exception {
        return register(patientRequest(email));
    }

    private String registerDoctor(String email) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("fullName", "Dr. Integration");
        request.put("email", email);
        request.put("password", PASSWORD);
        request.put("role", "DOCTOR");
        request.put("phoneNumber", "+31" + Math.abs(email.hashCode()));
        request.put("specialization", "CARDIOLOGY");
        request.put("licenseNumber", "LIC-" + UUID.randomUUID());
        request.put("yearsOfExperience", 8);
        request.put("hospitalOrClinic", "Erasmus MC");
        return register(request);
    }

    private Map<String, Object> patientRequest(String email) {
        Map<String, Object> request = new HashMap<>();
        request.put("fullName", "Patient " + email);
        request.put("email", email);
        request.put("password", PASSWORD);
        request.put("role", "PATIENT");
        request.put("dateOfBirth", "1995-04-12");
        request.put("gender", "Female");
        request.put("nationalId", UUID.randomUUID().toString().substring(0, 10));
        return request;
    }

    private String register(Map<String, Object> request) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(json(request)))
                .andExpect(status().isCreated())
                .andReturn();
        return read(result).get("token").asText();
    }

    private Long doctorIdFor(String email) {
        return doctorRepository.findAll().stream()
                .filter(d -> d.getEmail().equals(email))
                .map(Doctor::getId)
                .findFirst()
                .orElseThrow();
    }

    private static String unique(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8) + "@test.com";
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    private String json(Object body) throws Exception {
        return objectMapper.writeValueAsString(body);
    }

    private JsonNode read(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }
}
