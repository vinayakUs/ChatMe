package com.chatme.registration.session;

public class SessionAlreadyVerifiedException extends Exception {

    public SessionAlreadyVerifiedException() {
        super("Registration session is already verified");
    }
}