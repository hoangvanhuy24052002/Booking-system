package com.booking.security;

import com.booking.user.Role;

/** The authenticated user, taken from a verified JWT. */
public record AuthUser(Long id, String email, Role role) {

    public boolean isAdmin() {
        return role == Role.ADMIN;
    }
}
