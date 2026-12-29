package com.chatme.registration.ratelimit.strategy.leakybucket;

import com.chatme.registration.ratelimit.config.LeakyBucketConfig;
import java.time.Clock;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

public class SendSmsPhoneRateLimitStrategy extends AbstractRedisLeakyBucketStrategy<String> {
    private final String BUCKET_PREFIX = "send-sms";

    public SendSmsPhoneRateLimitStrategy(Clock clock, StringRedisTemplate redisTemplate, LeakyBucketConfig config,
            RedisScript<Long> script) {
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
