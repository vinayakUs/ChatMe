package com.chatme.registration.sender.twilio;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import com.twilio.http.TwilioRestClient;

@Configuration
@Profile("!dev")
public class TwilioConfiguration {

    @Bean
    public TwilioRestClient twilioRestClient(
            TwilioProperties properties) {

        return new TwilioRestClient.Builder(
                properties.accountSid(),
                properties.authToken())
                .build();
    }

    @Bean
    public TwilioVerificationCodeSender twilioVerificationCodeSender(
            TwilioRestClient twilioRestClient,
            TwilioProperties properties) {

        return new TwilioVerificationCodeSender(
                twilioRestClient,
                properties);
    }
}