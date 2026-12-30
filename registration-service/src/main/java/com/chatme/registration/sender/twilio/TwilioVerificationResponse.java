package com.chatme.registration.sender.twilio;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
record TwilioVerificationResponse(
        String sid,
        String status,

        @JsonProperty("send_code_attempts")
        List<SendCodeAttempt> sendCodeAttempts) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    record SendCodeAttempt(

            @JsonProperty("attempt_sid")
            String attemptSid) {
    }
}