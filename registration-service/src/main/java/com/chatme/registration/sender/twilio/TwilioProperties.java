package com.chatme.registration.sender.twilio;

import java.time.Duration;
import java.util.Objects;

import org.apache.commons.lang3.StringUtils;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Profile;

@Profile("!dev")
@ConfigurationProperties(prefix = "registration.sender.twilio")
public record TwilioProperties(
        String accountSid,
        String authToken,
        String serviceSid,
        Duration ttl) {

    public TwilioProperties {

        if (StringUtils.isBlank(accountSid)) {
            throw new IllegalArgumentException(
                    "Twilio account SID is required");
        }

        if (StringUtils.isBlank(authToken)) {
            throw new IllegalArgumentException(
                    "Twilio auth token is required");
        }

        if (StringUtils.isBlank(serviceSid)) {
            throw new IllegalArgumentException(
                    "Twilio service SID is required");
        }

        Objects.requireNonNull(ttl, "Twilio TTL is required");

        if (ttl.toMillis() <= 0) {
            throw new IllegalArgumentException(
                    "Twilio TTL must be at least 1ms");
        }
    }

    @Override
    public String toString() {
        return "TwilioProperties[ttl=" + ttl + "]";
    }
}