package com.chatme.registration.sender.twilio;

import java.util.Optional;
import java.util.Set;

import com.chatme.registration.sender.SenderRejectedRequestException;
import com.twilio.exception.ApiException;

public final class TwilioExceptions {

    private static final Set<Integer> REJECTED_REQUEST_ERROR_CODES = Set.of(
            21211, // Invalid destination phone number
            21215, // Geographic permission denied
            21216, // Destination blocked by Twilio
            21408, // SMS permission disabled for region
            21610, // Unsubscribed recipient
            21612, // Destination unreachable via SMS
            21614, // Invalid mobile number
            30450, // SMS pumping protection
            60200, // Invalid parameter
            60202, // Maximum verification checks reached
            60203, // Maximum send attempts reached
            60205, // SMS unsupported for landline
            60212, // Too many concurrent requests
            60410, // Fraud protection
            60605 // Geographic restriction
    );

    private TwilioExceptions() {
    }

    public static Optional<SenderRejectedRequestException> toSenderRejectedException(final ApiException exception) {

        final Integer errorCode = exception.getCode();

        if (errorCode != null
                && REJECTED_REQUEST_ERROR_CODES.contains(errorCode)) {

            return Optional.of(new SenderRejectedRequestException(exception));
        }

        return Optional.empty();
    }
}