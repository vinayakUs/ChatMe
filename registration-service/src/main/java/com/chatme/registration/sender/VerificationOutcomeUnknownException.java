package com.chatme.registration.sender;

public class VerificationOutcomeUnknownException extends RuntimeException {

    public VerificationOutcomeUnknownException(String message) {
        super(message);
    }

    public VerificationOutcomeUnknownException(
            String message,
            Throwable cause) {

        super(message, cause);
    }
}