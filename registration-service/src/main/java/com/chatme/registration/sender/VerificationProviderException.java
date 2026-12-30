package com.chatme.registration.sender;

public class VerificationProviderException extends RuntimeException {

    public VerificationProviderException(String message) {
        super(message);
    }

    public VerificationProviderException(
            String message,
            Throwable cause) {

        super(message, cause);
    }
}