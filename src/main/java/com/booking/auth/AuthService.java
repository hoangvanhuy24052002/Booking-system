package com.booking.auth;

import com.booking.auth.dto.AuthDtos.AuthResponse;
import com.booking.auth.dto.AuthDtos.LoginRequest;
import com.booking.auth.dto.AuthDtos.RegisterRequest;
import com.booking.auth.dto.AuthDtos.UserResponse;
import com.booking.common.ConflictException;
import com.booking.common.NotFoundException;
import com.booking.security.JwtService;
import com.booking.user.Role;
import com.booking.user.User;
import com.booking.user.UserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    /** New accounts are always plain users; admins come from configuration. */
    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String email = normalize(request.email());
        if (userRepository.existsByEmail(email)) {
            throw new ConflictException("An account with this email already exists");
        }
        String fullName = request.fullName() == null || request.fullName().isBlank() ? null : request.fullName().trim();
        User user;
        try {
            user = userRepository.saveAndFlush(
                    new User(email, passwordEncoder.encode(request.password()), fullName, Role.USER));
        } catch (DataIntegrityViolationException e) {
            // Two sign-ups with the same email at the same moment: the unique index decides
            throw new ConflictException("An account with this email already exists");
        }
        return issueToken(user);
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        User user = userRepository.findByEmail(normalize(request.email()))
                .orElseThrow(InvalidCredentialsException::new);
        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new InvalidCredentialsException();
        }
        return issueToken(user);
    }

    @Transactional(readOnly = true)
    public UserResponse me(Long userId) {
        return userRepository.findById(userId).map(UserResponse::from)
                .orElseThrow(() -> new NotFoundException("Account not found"));
    }

    private AuthResponse issueToken(User user) {
        JwtService.IssuedToken token = jwtService.generateToken(user.getId(), user.getEmail(), user.getRole());
        return AuthResponse.bearer(token.token(), token.expiresAt(), UserResponse.from(user));
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
