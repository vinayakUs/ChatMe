package com.chatme.registration.ratelimit.strategy.fixeddelay;

import com.chatme.registration.ratelimit.config.FixedDelayConfig;
import com.chatme.registration.session.RegistrationSession;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

public class CheckVerificationCodeSessionRateLimitStrategy extends AbstractFixedDelayStrategy {

    public CheckVerificationCodeSessionRateLimitStrategy(Clock clock, FixedDelayConfig config) {
        super(clock, config);
    }

    @Override
    protected int getAttemptedCount(RegistrationSession session) {
        return Math.toIntExact(Integer.toUnsignedLong(session.getVerificationCheckCount()));
    }

    @Override
    protected Optional<Instant> getLastAttemptTime(RegistrationSession session) {
        return session.getVerificationCheckCount() == 0
                ? Optional.empty()
                : Optional.of(Instant.ofEpochMilli(session.getLastVerificationCheckEpochMillis()));
    }
}
