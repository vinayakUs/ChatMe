package com.chatme.registration.ratelimit.strategy.leakybucket;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.slf4j.Logger;
import com.chatme.registration.ratelimit.RateLimitExceededException;
import com.chatme.registration.ratelimit.RateLimitStrategy;
import com.chatme.registration.ratelimit.config.LeakyBucketConfig;

abstract class AbstractRedisLeakyBucketStrategy<T> implements RateLimitStrategy<T> {

    private static final Logger log = LoggerFactory.getLogger(AbstractRedisLeakyBucketStrategy.class);

    private final Clock clock;
    private final StringRedisTemplate redisTemplate;
    private final LeakyBucketConfig config;

    private final RedisScript<Long> script;

    public AbstractRedisLeakyBucketStrategy(
            Clock clock, StringRedisTemplate redisTemplate, LeakyBucketConfig config, RedisScript<Long> script) {
        this.clock = clock;
        this.redisTemplate = redisTemplate;
        this.config = config;
        this.script = script;
    }

    protected abstract String getBucketName(T key);

    protected abstract boolean shouldFailOpen();

    @Override
    public void checkRateLimit(T key) throws RateLimitExceededException {
        String bucketName = getBucketName(key);

        try {
            Duration retryAfter = executeScript(bucketName, clock.instant(), true);
            if (retryAfter.isPositive()) {
                throw new RateLimitExceededException(retryAfter);
            }
        } catch (RedisConnectionFailureException ex) {
            if (!shouldFailOpen()) {
                throw ex;
            }
            log.warn(
                    "Redis unavailable. Allowing request for strategy {}",
                    getClass().getSimpleName());
        }
    }

    @Override
    public Optional<Instant> getTimeOfNextAction(T key) {
        String bucketName = getBucketName(key);
        Instant now = clock.instant();
        Duration retryAfter = executeScript(bucketName, now, false);
        return Optional.of(now.plus(retryAfter));
    }

    private Duration executeScript(String bucketName, Instant now, boolean consumePermit) {

        Long retryAfterMillis = redisTemplate.execute(
                script,
                List.of(bucketName),
                String.valueOf(config.maxCapacity()),
                String.valueOf(config.permitRegenerationPeriod().toMillis()),
                String.valueOf(config.minDelay().toMillis()),
                String.valueOf(now.toEpochMilli()),
                String.valueOf(consumePermit));

        if (retryAfterMillis == null || retryAfterMillis < 0) {
            throw new IllegalStateException("Invalid rate limit script response");
        }

        return Duration.ofMillis(retryAfterMillis);
    }
}
