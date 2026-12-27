package com.projectflow.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app")
public record AppProperties(Jwt jwt, boolean cookieSecure) {
    public record Jwt(String secret, Duration accessTtl, Duration refreshTtl) {}
}
