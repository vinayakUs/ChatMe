package com.chatme.registration.ratelimit.strategy.fixeddelay;

import com.chatme.registration.ratelimit.config.FixedDelayConfig;
import com.chatme.registration.session.FailedSendAttempt;
import com.chatme.registration.session.FailureReason;
import com.chatme.registration.session.RegistrationSession;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.Optional;
import java.util.stream.Stream;

public class SendSmsSessionRateLimitStrategy extends AbstractFixedDelayStrategy {

    public SendSmsSessionRateLimitStrategy(Clock clock, FixedDelayConfig config) {
        super(clock, config);
    }

    @Override
    protected Optional<Instant> getLastAttemptTime(RegistrationSession key) {
        final Stream<Instant> successfulAttempts = key.getRegistrationAttemptsList().stream()
                .map(attempt -> Instant.ofEpochMilli(attempt.getCreatedEpochMillis()));
        final Stream<Instant> failedAttempts = key.getFailedAttemptsList().stream()
                .filter(data -> isCountableFailure(data))
                .map(failed -> Instant.ofEpochMilli(failed.getCreatedEpochMillis()));
        return Stream.concat(successfulAttempts, failedAttempts).max(Comparator.naturalOrder());
    }

    @Override
    protected int getAttemptedCount(RegistrationSession key) {

        final long failedAttempts = key.getFailedAttemptsList().stream()
                .filter(x -> isCountableFailure(x))
                .count();
        return Math.toIntExact(failedAttempts + key.getRegistrationAttemptsCount());
    }

    private boolean isCountableFailure(FailedSendAttempt attempt) {
        return attempt.getFailureReason() != FailureReason.UNAVAILABLE;
    }
}
