package com.chatme.registration.ratelimit;

import com.chatme.registration.session.RegistrationSession;

import java.time.Duration;
import java.util.Optional;

public class RateLimitExceededException extends Exception {

    private final Duration retryAfter;
    private RegistrationSession registrationSession;

    public RateLimitExceededException(Duration retryAfter) {
        super("Rate limit exceeded");
        this.retryAfter = retryAfter;
    }

    public Optional<Duration> getRetryAfter() {
        return Optional.ofNullable(retryAfter);
    }

    public void setRegistrationSession(RegistrationSession session) {
        this.registrationSession = session;
    }

    public Optional<RegistrationSession> getRegistrationSession() {
        return Optional.ofNullable(registrationSession);
    }
}