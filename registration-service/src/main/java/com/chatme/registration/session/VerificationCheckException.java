package com.chatme.registration.session;

public class VerificationCheckException extends Exception {

    public enum Reason {
        CODE_NOT_REQUESTED,
        INVALID_CODE,
        CODE_EXPIRED,
        ATTEMPTS_EXHAUSTED,
        CODE_UNAVAILABLE
    }

    private final Reason reason;

    public VerificationCheckException(Reason reason) {

        super("Verification check failed: " + reason);

        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}