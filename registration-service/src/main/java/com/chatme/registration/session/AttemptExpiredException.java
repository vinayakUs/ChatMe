package com.chatme.registration.session;

public final class AttemptExpiredException extends Exception {

    public AttemptExpiredException() {
        super("Verification attempt has expired");
    }
}