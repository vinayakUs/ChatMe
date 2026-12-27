package com.chatme.registration.session;

import java.time.Instant;
import java.util.Optional;
import com.google.protobuf.ByteString;

public interface SessionRepository {

    RegistrationSession createSession(String e164, SessionMetadata metadata, Instant expiration);

    Optional<RegistrationSession> getSession(ByteString sessionId);
}
