package com.chatme.registration.ratelimit.strategy.fixeddelay;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import com.chatme.registration.ratelimit.RateLimitExceededException;
import com.chatme.registration.ratelimit.RateLimitStrategy;
import com.chatme.registration.ratelimit.config.VerificationCheckConfig;
import com.chatme.registration.session.RegistrationSession;

public class CheckVerificationCodeSessionRateLimitStrategy implements RateLimitStrategy<RegistrationSession> {

    private final Clock clock;
    private final VerificationCheckConfig config;

    public CheckVerificationCodeSessionRateLimitStrategy(Clock clock, VerificationCheckConfig config) {

        this.clock = clock;
        this.config = config;
    }

    @Override
    public void checkRateLimit(RegistrationSession session) throws RateLimitExceededException {

        final Instant next = getTimeOfNextAction(session).orElseThrow(() -> new RateLimitExceededException(null));

        final Instant now = clock.instant();

        if (next.isAfter(now)) {
            throw new RateLimitExceededException(Duration.between(now, next));
        }
    }

    @Override
    public Optional<Instant> getTimeOfNextAction(RegistrationSession session) {

        if (Integer.toUnsignedLong(session.getVerificationCheckCount()) >= config.maxAttempts()) {

            return Optional.empty();
        }

        final Instant now = clock.instant();

        if (session.getVerificationCheckCount() == 0) {
            return Optional.of(now);
        }

        final Instant next = Instant.ofEpochMilli(session.getLastVerificationCheckEpochMillis())
                .plus(config.minDelay());

        return Optional.of(next.isAfter(now) ? next : now);
    }
}
