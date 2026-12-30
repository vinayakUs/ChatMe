package com.chatme.registration.ratelimit.config;

import java.util.Objects;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * RateLimitProperties
 */
@ConfigurationProperties(prefix = "registration.rate-limit")
public record RateLimitProperties(
        LeakyBucketConfig sessionCreation,
        LeakyBucketConfig sendSmsPhone,
        FixedDelayConfig sendSmsSession,
        LeakyBucketConfig checkVerificationCodePhone,
        VerificationCheckConfig checkVerificationCodeSession) {

    public RateLimitProperties {
        Objects.requireNonNull(sessionCreation, "Session creation rate limit configuration is required");
        Objects.requireNonNull(sendSmsPhone, "SMS phone rate limit configuration is required");
        Objects.requireNonNull(sendSmsSession, "SMS phone per Session limit configuration is required");
        Objects.requireNonNull(checkVerificationCodePhone);
        Objects.requireNonNull(checkVerificationCodeSession);
    }
}
