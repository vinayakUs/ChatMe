package com.chatme.registration.sender;

public class SendOutcomeUnknownException extends RuntimeException {

    public SendOutcomeUnknownException(String message) {
        super(message);
    }

    public SendOutcomeUnknownException(
            String message,
            Throwable cause) {

        super(message, cause);
    }
}