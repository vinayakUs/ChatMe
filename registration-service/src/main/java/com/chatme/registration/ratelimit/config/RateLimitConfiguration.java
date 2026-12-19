package com.chatme.registration.ratelimit.config;

import java.time.Clock;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import com.chatme.registration.ratelimit.strategy.leakybucket.SessionCreationRateLimitStrategy;

@ConfigurationProperties
public class RateLimitConfiguration {

    @Bean
    RedisScript<Long> leakyBucketConfig() {
        return RedisScript.of(new ClassPathResource("scripts/leaky_bucket.lua"), Long.class);
    }

    @Bean("sessionCreationRateLimitStrategy")
    public SessionCreationRateLimitStrategy sessionCreationRateLimitStrategy(
            Clock clock,
            StringRedisTemplate redisTemplate,
            RateLimitProperties properties,
            RedisScript<Long> leakyBucketScript) {

        return new SessionCreationRateLimitStrategy(
                clock, redisTemplate, properties.sessionCreation(), leakyBucketScript);
    }
}
