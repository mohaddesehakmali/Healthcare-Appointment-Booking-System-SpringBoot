package com.health.healthcareappointmentbookingsystem.security;

import com.health.healthcareappointmentbookingsystem.entity.Role;
import com.health.healthcareappointmentbookingsystem.entity.User;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.assertj.core.api.Assertions.*;

class JwtServiceTest {
    private static final String SECRET = "unit-test-secret-never-use-in-production-32-bytes-long";

    private JwtService jwtService;
    private final User jane = User.builder().id(1L).email("jane@test.com").role(Role.PATIENT).build();
    private final User john = User.builder().id(2L).email("john@test.com").role(Role.PATIENT).build();

    @BeforeEach
    void setUp() {
        jwtService = newJwtService(SECRET, 60_000);
    }

    @Test
    void tokenCarriesTheUserEmailAsSubject() {
        String token = jwtService.generateToken(jane);

        assertThat(jwtService.extractUsername(token)).isEqualTo("jane@test.com");
    }

    @Test
    void tokenIsValidForItsOwner() {
        assertThat(jwtService.isTokenValid(jwtService.generateToken(jane), jane)).isTrue();
    }

    @Test
    void tokenIsNotValidForAnotherUser() {
        assertThat(jwtService.isTokenValid(jwtService.generateToken(jane), john)).isFalse();
    }

    @Test
    void extraClaimsDoNotChangeTheSubject() {
        String token = jwtService.generateToken(Map.of("role", "PATIENT"), jane);

        assertThat(jwtService.extractUsername(token)).isEqualTo("jane@test.com");
    }

    @Test
    void expiredTokenIsRejected() {
        JwtService shortLived = newJwtService(SECRET, -1_000);
        String expired = shortLived.generateToken(jane);

        assertThatThrownBy(() -> shortLived.isTokenValid(expired, jane)).isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    void tokenSignedWithAnotherKeyIsRejected() {
        JwtService attacker = newJwtService("a-completely-different-secret-key-of-32-bytes!", 60_000);
        String forged = attacker.generateToken(jane);

        assertThatThrownBy(() -> jwtService.extractUsername(forged)).isInstanceOf(JwtException.class);
    }

    @Test
    void tamperedTokenIsRejected() {
        String token = jwtService.generateToken(jane);
        String tampered = token.substring(0, token.length() - 2) + (token.endsWith("A") ? "BB" : "AA");

        assertThatThrownBy(() -> jwtService.extractUsername(tampered)).isInstanceOf(RuntimeException.class);
    }

    private static JwtService newJwtService(String secret, long expirationMs) {
        JwtService service = new JwtService();
        ReflectionTestUtils.setField(service, "secret", secret);
        ReflectionTestUtils.setField(service, "expirationMs", expirationMs);
        return service;
    }
}
