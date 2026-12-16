package com.chatme.registration.ratelimit.config;

import java.time.Duration;
import java.util.Objects;

/**
 * LeakyBucketConfig
 */
public record LeakyBucketConfig(int maxCapacity, Duration permitRegenerationPeriod, Duration minDelay) {
    public LeakyBucketConfig {
        Objects.requireNonNull(permitRegenerationPeriod);
        Objects.requireNonNull(minDelay);
        if (maxCapacity <= 0) {
            throw new IllegalArgumentException("maxCapacity must be > 0");
        }
        if (permitRegenerationPeriod.toMillis() <= 0) {
            throw new IllegalArgumentException("permitRegenerationPeriod must be at least 1ms");
        }
        if (minDelay.isNegative()) {
            throw new IllegalArgumentException("minDelay cannot be negative");
        }
    }
}
