package com.chatme.registration.session;

public final class NoVerificationCodeSentException extends Exception {

    private final RegistrationSession registrationSession;

    public NoVerificationCodeSentException(RegistrationSession session) {
        super("No verification code has been sent");
        this.registrationSession = session;
    }

    public RegistrationSession getRegistrationSession() {
        return registrationSession;
    }
}