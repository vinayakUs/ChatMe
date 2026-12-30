package com.chatme.registration.sender.twilio;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.web.client.RestClient;

@Configuration
@Profile("!dev")
public class TwilioConfiguration {

    @Bean
    public TwilioVerificationCodeSender twilioVerificationCodeSender(
            RestClient restClient,
            TwilioProperties properties) {

        return new TwilioVerificationCodeSender(
                restClient,
                properties);
    }
}