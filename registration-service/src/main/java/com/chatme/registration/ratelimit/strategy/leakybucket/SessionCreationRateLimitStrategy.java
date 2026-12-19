package com.chatme.registration.ratelimit.strategy.leakybucket;

import java.time.Clock;

import org.apache.commons.lang3.StringUtils;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import com.chatme.registration.ratelimit.config.LeakyBucketConfig;
import com.chatme.registration.ratelimit.key.SessionCreationKey;

public class SessionCreationRateLimitStrategy extends AbstractRedisLeakyBucketStrategy<SessionCreationKey> {
    private final String BUCKET_PREFIX = "session-creation";

    public SessionCreationRateLimitStrategy(
            Clock clock, StringRedisTemplate redisTemplate, LeakyBucketConfig config, RedisScript<Long> script) {
        super(clock, redisTemplate, config, script);
    }

    @Override
    protected String getBucketName(SessionCreationKey key) {
        if (key == null || StringUtils.isBlank(key.phoneNumber()) || StringUtils.isBlank(key.collationKey())) {

            throw new IllegalArgumentException("Rate limit key is required");
        }

        return BUCKET_PREFIX + ":" + key.phoneNumber() + ":" + key.collationKey();
    }

    @Override
    protected boolean shouldFailOpen() {
        return true;
    }
}
