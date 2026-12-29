package com.chatme.registration.sender;

import java.util.Objects;

import com.chatme.registration.session.FailureReason;

public class VerificationCodeDeliveryException extends Exception {

    private final FailureReason failureReason;
    private final boolean retryable;

    public VerificationCodeDeliveryException(
            FailureReason failureReason,
            boolean retryable) {

        this(failureReason, retryable, null);
    }

    public VerificationCodeDeliveryException(
            FailureReason failureReason,
            boolean retryable,
            Throwable cause) {

        super("Verification code delivery failed: " + failureReason, cause);

        this.failureReason = Objects.requireNonNull(failureReason);
        this.retryable = retryable;
    }

    public FailureReason getFailureReason() {
        return failureReason;
    }

    public boolean isRetryable() {
        return retryable;
    }
}