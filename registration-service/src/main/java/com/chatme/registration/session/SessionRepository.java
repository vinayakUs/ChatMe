package com.chatme.registration.session;

import com.google.protobuf.ByteString;
import java.time.Instant;
import java.util.Optional;
import java.util.function.Function;

public interface SessionRepository {

    RegistrationSession createSession(String e164, SessionMetadata metadata, Instant expiration);

    Optional<RegistrationSession> getSession(ByteString sessionId);

    // Optional<VersionedSession> getVersionedSession(ByteString sessionId);

    // boolean updateSession(RegistrationSession session, long expectedVersion);
    RegistrationSession updateSession(
        ByteString sessionId,
        Function<RegistrationSession, RegistrationSession> sessionUpdater
    ) throws SessionNotFoundException, SessionExpiredException;

}
