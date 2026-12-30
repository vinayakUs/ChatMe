package com.chatme.registration.sender;

public enum VerificationResult {
    APPROVED,
    INVALID_CODE,
    EXPIRED,
    ATTEMPTS_EXHAUSTED,
    UNAVAILABLE
}