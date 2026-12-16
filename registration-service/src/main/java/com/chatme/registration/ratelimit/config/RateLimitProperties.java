package com.chatme.registration.ratelimit.config;

import java.util.Objects;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * RateLimitProperties
 */
@ConfigurationProperties(prefix = "registration.rate-limit")
public record RateLimitProperties(LeakyBucketConfig sessionCreation) {

    public RateLimitProperties {
        Objects.requireNonNull(sessionCreation, "Session creation rate limit configuration is required");
    }
}
