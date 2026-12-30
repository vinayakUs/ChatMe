package com.chatme.registration.ratelimit.config;

import java.time.Duration;
import java.util.Objects;

public record VerificationCheckConfig(
        int maxAttempts,
        Duration minDelay) {

    public VerificationCheckConfig {

        Objects.requireNonNull(minDelay);

        if (maxAttempts <= 0) {
            throw new IllegalArgumentException(
                    "maxAttempts must be greater than zero");
        }

        if (minDelay.isNegative()) {
            throw new IllegalArgumentException(
                    "minDelay cannot be negative");
        }
    }
}