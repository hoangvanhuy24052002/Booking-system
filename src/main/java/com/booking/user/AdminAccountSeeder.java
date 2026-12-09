package com.booking.user;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

/**
 * Creates the admin account from ADMIN_EMAIL / ADMIN_PASSWORD at startup (or promotes that user if it exists).
 * Nobody can make themselves admin through the API.
 */
@Component
@Order(1)
public class AdminAccountSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminAccountSeeder.class);

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final String email;
    private final String password;

    public AdminAccountSeeder(UserRepository users, PasswordEncoder passwordEncoder,
                              @Value("${app.admin.email:}") String email,
                              @Value("${app.admin.password:}") String password) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.email = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        this.password = password;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (email.isBlank() || password == null || password.isBlank()) {
            return;
        }
        users.findByEmail(email).ifPresentOrElse(
                User::promoteToAdmin,
                () -> users.save(new User(email, passwordEncoder.encode(password), "Admin", Role.ADMIN)));
        log.info("Admin account ready: {}", email);
    }
}
