package com.chatme.registration.ratelimit.strategy.fixeddelay;

import com.chatme.registration.ratelimit.RateLimitExceededException;
import com.chatme.registration.ratelimit.RateLimitStrategy;
import com.chatme.registration.ratelimit.config.FixedDelayConfig;
import com.chatme.registration.session.RegistrationSession;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

abstract class AbstractFixedDelayStrategy implements RateLimitStrategy<RegistrationSession> {

    private final Clock clock;
    private final FixedDelayConfig config;

    public AbstractFixedDelayStrategy(Clock clock, FixedDelayConfig config) {
        this.clock = clock;
        this.config = config;
    }

    @Override
    public void checkRateLimit(RegistrationSession key) throws RateLimitExceededException {

        Instant nextAction = getTimeOfNextAction(key).orElseThrow(() -> new RateLimitExceededException(null));
        final Duration retryAfter = Duration.between(clock.instant(), nextAction);
        if (retryAfter.isPositive()) {
            throw new RateLimitExceededException(retryAfter);
        }
    }

    @Override
    public Optional<Instant> getTimeOfNextAction(RegistrationSession key) {

        final int count = getAttemptedCount(key);

        if (count == 0) {
            return Optional.of(Instant.ofEpochMilli(key.getCreatedEpochMillis()));
        }

        if (count > config.delays().size()) {
            return Optional.empty();
        }
        final Instant lastAttempt = getLastAttemptTime(key)
                .orElseThrow(() -> new IllegalStateException("Last attempt timestamp is missing"));

        final Duration delay = config.delays().get(count - 1);

        return Optional.of(lastAttempt.plus(delay));
    }

    protected abstract Optional<Instant> getLastAttemptTime(RegistrationSession key);

    protected abstract int getAttemptedCount(RegistrationSession key);
}
