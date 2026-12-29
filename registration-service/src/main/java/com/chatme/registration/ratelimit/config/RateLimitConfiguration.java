package com.chatme.registration.ratelimit.config;

import com.chatme.registration.ratelimit.strategy.fixeddelay.SendSmsSessionRateLimitStrategy;
import com.chatme.registration.ratelimit.strategy.leakybucket.SendSmsPhoneRateLimitStrategy;
import com.chatme.registration.ratelimit.strategy.leakybucket.SessionCreationRateLimitStrategy;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

@Configuration
public class RateLimitConfiguration {

    @Bean
    RedisScript<Long> leakyBucketConfig() {
        return RedisScript.of(new ClassPathResource("scripts/leaky_bucket.lua"), Long.class);
    }

    @Bean("sessionCreationRateLimitStrategy")
    public SessionCreationRateLimitStrategy sessionCreationRateLimitStrategy(Clock clock,
            StringRedisTemplate redisTemplate, RateLimitProperties properties, RedisScript<Long> leakyBucketScript) {

        return new SessionCreationRateLimitStrategy(clock, redisTemplate, properties.sessionCreation(),
                leakyBucketScript);
    }

    @Bean("sendSmsPhoneRateLimitStrategy")
    public SendSmsPhoneRateLimitStrategy sendSmsPhoneRateLimitStrategy(Clock clock, StringRedisTemplate redisTemplate,
            RateLimitProperties properties, RedisScript<Long> leakyBucketScript) {

        return new SendSmsPhoneRateLimitStrategy(clock, redisTemplate, properties.sendSmsPhone(), leakyBucketScript);
    }

    @Bean("sendSmsSessionRateLimitStrategy")
    public SendSmsSessionRateLimitStrategy sendSmsSessionRateLimitStrategy(Clock clock,
            RateLimitProperties properties) {
        return new SendSmsSessionRateLimitStrategy(clock, properties.sendSmsSession());
    }
}
