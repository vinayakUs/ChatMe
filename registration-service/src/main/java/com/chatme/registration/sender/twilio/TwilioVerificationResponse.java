package com.chatme.registration.sender.twilio;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
record TwilioVerificationResponse(
        String sid,
        String status) {
}