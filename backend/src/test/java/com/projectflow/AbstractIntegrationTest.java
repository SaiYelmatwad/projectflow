package com.projectflow;

import com.projectflow.auth.AuthService;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * One PostgreSQL container and application context for all integration tests.
 * Redis points at a closed port, so every test also exercises the fallback path.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.data.redis.port=1",
        "spring.data.redis.password="
})
abstract class AbstractIntegrationTest {
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    private static final String JWT_SECRET = randomSecret();

    static {
        POSTGRES.start();
    }

    @Autowired AuthService auth;
    @Autowired JdbcClient jdbc;

    @DynamicPropertySource
    static void secrets(DynamicPropertyRegistry registry) {
        registry.add("app.jwt.secret", () -> JWT_SECRET);
    }

    UUID newUser() {
        String email = UUID.randomUUID() + "@example.com";
        auth.register(email, "correct-horse-battery", "Test");
        return jdbc.sql("SELECT id FROM users WHERE email = :e").param("e", email).query(UUID.class).single();
    }

    private static String randomSecret() {
        byte[] bytes = new byte[48];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }
}
