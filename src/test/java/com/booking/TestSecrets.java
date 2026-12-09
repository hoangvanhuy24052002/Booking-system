package com.booking;

/** Test-only values. Never use these outside tests. */
public final class TestSecrets {

    public static final String JWT_SECRET = "Zm9yLXRlc3RzLW9ubHktbm90LWEtcmVhbC1zZWNyZXQtMTIzNDU2Nzg5MA==";
    public static final String ADMIN_EMAIL = "admin@test.local";
    public static final String ADMIN_PASSWORD = "admin-password-123";

    private TestSecrets() {
    }
}
