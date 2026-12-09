package com.booking.auth;

import com.booking.TestSecrets;
import com.booking.auth.dto.AuthDtos.AuthResponse;
import com.booking.auth.dto.AuthDtos.LoginRequest;
import com.booking.auth.dto.AuthDtos.RegisterRequest;
import com.booking.common.ConflictException;
import com.booking.security.JwtProperties;
import com.booking.security.JwtService;
import com.booking.user.Role;
import com.booking.user.User;
import com.booking.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Duration;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock private UserRepository users;

    private final PasswordEncoder encoder = new BCryptPasswordEncoder(4); // low cost keeps the test fast
    private AuthService service;

    @BeforeEach
    void setUp() {
        JwtService jwt = new JwtService(new JwtProperties(TestSecrets.JWT_SECRET, Duration.ofHours(1)), Clock.systemUTC());
        service = new AuthService(users, encoder, jwt);
    }

    @Test
    void register_normalisesTheEmail_hashesThePassword_andIsAlwaysAPlainUser() {
        when(users.saveAndFlush(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            ReflectionTestUtils.setField(u, "id", 1L);
            return u;
        });

        AuthResponse result = service.register(new RegisterRequest("  Alice@Example.COM ", "password123", "Alice"));

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getEmail()).isEqualTo("alice@example.com");
        assertThat(saved.getValue().getRole()).isEqualTo(Role.USER);
        assertThat(encoder.matches("password123", saved.getValue().getPasswordHash())).isTrue();
        assertThat(result.accessToken()).isNotBlank();
        assertThat(result.user().role()).isEqualTo(Role.USER);
    }

    @Test
    void register_existingEmail_conflict() {
        when(users.existsByEmail("alice@example.com")).thenReturn(true);

        assertThatThrownBy(() -> service.register(new RegisterRequest("alice@example.com", "password123", null)))
                .isInstanceOf(ConflictException.class);
        verify(users, never()).saveAndFlush(any());
    }

    @Test
    void login_wrongPassword_rejected() {
        User alice = new User("alice@example.com", encoder.encode("right-password"), null, Role.USER);
        when(users.findByEmail("alice@example.com")).thenReturn(Optional.of(alice));

        assertThatThrownBy(() -> service.login(new LoginRequest("alice@example.com", "wrong-password")))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    void login_unknownEmail_sameErrorAsWrongPassword() {
        when(users.findByEmail(any())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.login(new LoginRequest("nobody@example.com", "whatever")))
                .isInstanceOf(InvalidCredentialsException.class);
    }
}
