package com.chatme.registration.session;

public class SessionNotFoundException extends Exception {

    public SessionNotFoundException() {
        super("Registration session not found");
    }
}