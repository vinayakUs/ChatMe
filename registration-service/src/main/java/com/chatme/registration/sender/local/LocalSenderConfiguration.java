package com.chatme.registration.sender.local;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration
@Profile("dev")
public class LocalSenderConfiguration {

    @Bean
    public LocalVerificationCodeSender localVerificationCodeSender(
            @Value("${registration.sender.local.ttl}") Duration ttl) {

        return new LocalVerificationCodeSender(ttl);
    }
}