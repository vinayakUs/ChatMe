package com.chatme.registration.ratelimit.strategy.leakybucket;

import java.time.Clock;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import com.chatme.registration.ratelimit.config.LeakyBucketConfig;

public class CheckVerificationCodePhoneRateLimitStrategy extends AbstractRedisLeakyBucketStrategy<String> {

    private static final String BUCKET_PREFIX = "check-verification-code";

    public CheckVerificationCodePhoneRateLimitStrategy(
            Clock clock, StringRedisTemplate redisTemplate, LeakyBucketConfig config, RedisScript<Long> script) {

        super(clock, redisTemplate, config, script);
    }

    @Override
    protected String getBucketName(String key) {
        return BUCKET_PREFIX + ":" + key;
    }

    @Override
    protected boolean shouldFailOpen() {
        return false;
    }
}
