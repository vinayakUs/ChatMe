package com.chatme.registration.session;

public class SessionExpiredException extends Exception {
    public SessionExpiredException() {
        super("Registration session has expired");
    }
}
