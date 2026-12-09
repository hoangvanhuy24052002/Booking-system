package com.booking.security;

import com.booking.TestSecrets;
import com.booking.user.Role;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final Instant NOW = Instant.parse("2030-01-01T12:00:00Z");
    private final JwtProperties props = new JwtProperties(TestSecrets.JWT_SECRET, Duration.ofHours(1));

    @Test
    void tokenCarriesUserAndRole() {
        JwtService jwt = new JwtService(props, Clock.fixed(NOW, ZoneOffset.UTC));
        String token = jwt.generateToken(7L, "admin@test.local", Role.ADMIN).token();

        assertThat(jwt.parse(token)).contains(new AuthUser(7L, "admin@test.local", Role.ADMIN));
    }

    @Test
    void expiredTokenIsRejected() {
        String token = new JwtService(props, Clock.fixed(NOW, ZoneOffset.UTC)).generateToken(7L, "a@b.c", Role.USER).token();
        JwtService later = new JwtService(props, Clock.fixed(NOW.plus(Duration.ofHours(2)), ZoneOffset.UTC));

        assertThat(later.parse(token)).isEmpty();
    }

    @Test
    void tamperedTokenIsRejected() {
        JwtService jwt = new JwtService(props, Clock.fixed(NOW, ZoneOffset.UTC));
        String token = jwt.generateToken(7L, "a@b.c", Role.USER).token();
        String tampered = token.substring(0, token.length() - 3) + (token.endsWith("A") ? "BBB" : "AAA");

        assertThat(jwt.parse(tampered)).isEmpty();
        assertThat(jwt.parse("not-a-token")).isEmpty();
    }

    @Test
    void refusesToStartWithoutASecret() {
        assertThatThrownBy(() -> new JwtService(new JwtProperties(" ", Duration.ofHours(1)), Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class);
    }
}
