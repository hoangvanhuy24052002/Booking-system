package com.booking.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Contact;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import org.springframework.context.annotation.Configuration;

/**
 * Swagger UI: /swagger-ui.html. Log in via /api/auth/login, then click "Authorize" and paste the token.
 */
@Configuration
@OpenAPIDefinition(
        info = @Info(title = "Marquee Booking API", version = "v1",
                description = "Browse showtimes, reserve and cancel seats. Admin endpoints live under /api/admin.",
                contact = @Contact(name = "Hoang Van Huy", url = "https://github.com/hoangvanhuy24052002")),
        security = @SecurityRequirement(name = "bearerAuth"))
@SecurityScheme(name = "bearerAuth", type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
public class OpenApiConfig {
}
