package com.chatme.registration.session;

import java.time.Instant;

public interface SessionRepository {

    RegistrationSession createSession(String e164, SessionMetadata metadata, Instant expiration);
}
