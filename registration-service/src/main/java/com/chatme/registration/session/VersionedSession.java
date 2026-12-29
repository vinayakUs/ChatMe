package com.chatme.registration.session;

public record VersionedSession(RegistrationSession session, long version) {

}
