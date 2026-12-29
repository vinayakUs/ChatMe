package com.chatme.registration.ratelimit;

import java.time.Instant;
import java.util.Optional;

/**
 * RateLimitStrategy
 */
public interface RateLimitStrategy<T> {
    /**
     * Checks whether the operation is permitted Consume one permit if available.
     *
     * @param key
     * @throws RateLimitExceededException
     *             contains the details
     */
    void checkRateLimit(T key) throws RateLimitExceededException;

    /**
     * Checks when the next operation is permitted Should Not consume the permit
     *
     * @param key
     * @return Instant representing eligiblity
     */
    Optional<Instant> getTimeOfNextAction(T key);
}
