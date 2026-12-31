package com.chatme.registration.session;

import com.google.protobuf.ByteString;
import com.google.protobuf.InvalidProtocolBufferException;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.Indexes;
import com.mongodb.client.model.Updates;
import com.mongodb.client.result.UpdateResult;
import java.nio.ByteBuffer;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import org.bson.BsonBinarySubType;
import org.bson.Document;
import org.bson.types.Binary;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class MongoSessionRepository implements SessionRepository {
    private final Clock clock;
    private final MongoCollection<Document> collection;
    private static final String COLLECTION_NAME = "registration_sessions";

    public MongoSessionRepository(Clock clock, MongoTemplate mongoTemplate) {
        this.clock = clock;
        this.collection = mongoTemplate.getCollection(COLLECTION_NAME);

        this.collection.createIndex(Indexes.ascending("expiresAt"),
                new IndexOptions().name("session_expiration_idx").expireAfter(0L, TimeUnit.SECONDS));
    }

    @Override
    public RegistrationSession createSession(String e164, SessionMetadata metadata, Instant expiration) {

        final UUID sessionId = UUID.randomUUID();

        final byte[] sessionIdBytes = ByteBuffer.allocate(16).putLong(sessionId.getMostSignificantBits())
                .putLong(sessionId.getLeastSignificantBits()).array();
        final Instant now = clock.instant();
        RegistrationSession session = RegistrationSession.newBuilder().setId(ByteString.copyFrom(sessionIdBytes))
                .setE164(e164).setCreatedEpochMillis(now.toEpochMilli())
                .setExpirationEpochMillis(expiration.toEpochMilli()).setMetadata(metadata).build();

        final Document document = new Document()
                .append("_id", new Binary(BsonBinarySubType.UUID_STANDARD, sessionIdBytes))
                .append("data", new Binary(session.toByteArray())).append("version", 1L)
                .append("expiresAt", Date.from(expiration));

        if (!collection.insertOne(document).wasAcknowledged()) {
            throw new IllegalStateException("Registration session write was not acknowledged");
        }

        return session;
    }

    @Override
    public Optional<RegistrationSession> getSession(ByteString sessionId) {
        return getVersionedSession(sessionId).map(verifiedSession -> verifiedSession.session());
    }

    private Optional<VersionedSession> getVersionedSession(ByteString sessionId) {
        Binary id = new Binary(BsonBinarySubType.UUID_STANDARD, sessionId.toByteArray());
        final Document document = collection.find(Filters.eq("_id", id)).first();
        if (document == null) {
            return Optional.empty();
        }
        final Binary data = document.get("data", Binary.class);
        final Long version = document.getLong("version");
        if (data == null || version == null) {
            throw new IllegalStateException("Registration session data or version is missing");
        }

        try {
            final RegistrationSession session = RegistrationSession.parseFrom(data.getData());
            return Optional.of(new VersionedSession(session, version));

        } catch (InvalidProtocolBufferException e) {
            throw new IllegalStateException("Failed to deserialize registration session", e);
        }
    }

    private static final int MAX_UPDATE_ATTEMPTS = 3;

    @Override
    public RegistrationSession updateSession(
            ByteString sessionId,
            Function<RegistrationSession, RegistrationSession> sessionUpdater)
            throws SessionNotFoundException, SessionExpiredException {

        final Binary id = new Binary(
                BsonBinarySubType.UUID_STANDARD,
                sessionId.toByteArray());

        for (int attempt = 0; attempt < MAX_UPDATE_ATTEMPTS; attempt++) {

            final VersionedSession current = getVersionedSession(sessionId)
                    .orElseThrow(SessionNotFoundException::new);

            final RegistrationSession originalSession = current.session();

            if (originalSession.getExpirationEpochMillis() <= clock.millis()) {
                throw new SessionExpiredException();
            }

            final RegistrationSession updatedSession = sessionUpdater.apply(originalSession);

            if (!sessionId.equals(updatedSession.getId())) {
                throw new IllegalArgumentException(
                        "Session ID cannot be changed");
            }

            final UpdateResult result = collection.updateOne(
                    Filters.and(
                            Filters.eq("_id", id),
                            Filters.eq("version", current.version()),
                            Filters.gt("expiresAt", Date.from(clock.instant()))),
                    Updates.combine(
                            Updates.set("data",
                                    new Binary(updatedSession.toByteArray())),
                            Updates.set("expiresAt",
                                    new Date(updatedSession.getExpirationEpochMillis())),
                            Updates.inc("version", 1L)));

            if (!result.wasAcknowledged()) {
                throw new IllegalStateException(
                        "Registration session update was not acknowledged");
            }

            if (result.getModifiedCount() == 1) {
                return updatedSession;
            }
        }

        throw new IllegalStateException(
                "Retries exhausted when updating session");
    }

    // @Override
    // public boolean updateSession(RegistrationSession session, long expectedVersion) {
    //     final Binary id = new Binary(BsonBinarySubType.UUID_STANDARD, session.getId().toByteArray());
    //     final UpdateResult result = collection.updateOne(
    //             Filters.and(Filters.eq("_id", id), Filters.eq("version", expectedVersion),
    //                     Filters.gt("expiresAt", Date.from(clock.instant()))),
    //             Updates.combine(Updates.set("data", new Binary(session.toByteArray())),
    //                     Updates.set("expiresAt", new Date(session.getExpirationEpochMillis())),
    //                     Updates.inc("version", 1L)));

    //     if (!result.wasAcknowledged()) {
    //         throw new IllegalStateException("Registration session update was not acknowledged");
    //     }
    //     return result.getModifiedCount() == 1;
    // }
}
