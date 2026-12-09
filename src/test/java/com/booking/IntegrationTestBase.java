package com.booking;

import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Real PostgreSQL in Docker (Testcontainers), started once and shared by every integration test class.
 * The same Spring context is reused too, so the suite stays fast.
 */
@SpringBootTest(properties = {
        "app.jwt.secret=" + TestSecrets.JWT_SECRET,
        "app.admin.email=" + TestSecrets.ADMIN_EMAIL,
        "app.admin.password=" + TestSecrets.ADMIN_PASSWORD,
        "app.demo-data.enabled=false",
        // enough connections for every racing thread to be inside the database at the same time
        "spring.datasource.hikari.maximum-pool-size=40"
})
@AutoConfigureMockMvc
@Import(TestData.class)
public abstract class IntegrationTestBase {

    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    static {
        POSTGRES.start();
    }
}
