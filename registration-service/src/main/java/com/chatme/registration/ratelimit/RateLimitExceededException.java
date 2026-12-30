package com.chatme.registration.ratelimit;

import java.time.Duration;
import java.util.Optional;

/**
 * RateLimitExceededException
 */
public class RateLimitExceededException extends Exception {
    private final Duration retryAfter;

    public RateLimitExceededException(Duration retryAfter) {
        super("Rate limit exceeded");
        this.retryAfter = retryAfter;
    }

    public Optional<Duration> getRetryAfter() {
        return Optional.ofNullable(retryAfter);
    }

    public static long retrySeconds(Duration delay) {
        return delay.getSeconds() + (delay.getNano() == 0 ? 0 : 1);
    }
}
