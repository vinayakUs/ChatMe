package com.chatme.registration.ratelimit.config;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * FixedDelayConfig
 */
public record FixedDelayConfig(List<Duration> delays) {
    public FixedDelayConfig {
        Objects.requireNonNull(delays, "Delays are required");
        delays = List.copyOf(delays);
        for (Duration delay : delays) {
            if (delay.toMillis() <= 0) {
                throw new IllegalArgumentException("Delays must be atleast 1ms.");
            }
        }
    }
}
