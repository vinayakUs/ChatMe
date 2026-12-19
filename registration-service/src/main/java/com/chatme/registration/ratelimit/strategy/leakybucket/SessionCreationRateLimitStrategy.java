package com.chatme.registration.ratelimit.strategy.leakybucket;

import java.time.Clock;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import com.chatme.registration.ratelimit.config.LeakyBucketConfig;

public class SessionCreationRateLimitStrategy extends AbstractRedisLeakyBucketStrategy<String> {
    private final String BUCKET_PREFIX = "session-creation";

    public SessionCreationRateLimitStrategy(
            Clock clock, StringRedisTemplate redisTemplate, LeakyBucketConfig config, RedisScript<Long> script) {
        super(clock, redisTemplate, config, script);
    }

    @Override
    protected String getBucketName(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("Rate limit key is required");
        }

        return BUCKET_PREFIX + key;
    }

    @Override
    protected boolean shouldFailOpen() {
        return true;
    }
}
