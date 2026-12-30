package com.chatme.registration.sender;

import java.time.Clock;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration
@Profile("dev")
public class SenderConfiguration {

    @Bean
    public LocalVerificationCodeSender localVerificationCodeSender(
            Clock clock, @Value("${registration.sender.local.ttl}") Duration ttl) {
        return new LocalVerificationCodeSender(clock, ttl);
    }
}
