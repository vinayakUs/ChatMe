package com.chatme.registration.session;

import java.nio.ByteBuffer;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import org.bson.BsonBinarySubType;
import org.bson.Document;
import org.bson.types.Binary;

import com.google.protobuf.ByteString;
import com.mongodb.client.MongoCollection;

@Repository
public class MongoSessionRepository implements SessionRepository {
    private final Clock clock;
    private final MongoCollection<Document> collection;
    private static final String COLLECTION_NAME = "registration_sessions";

    public MongoSessionRepository(Clock clock, MongoTemplate mongoTemplate) {
        this.clock = clock;
        this.collection = mongoTemplate.getCollection(COLLECTION_NAME);
    }

    @Override
    public RegistrationSession createSession(String e164, SessionMetadata metadata, Instant expiration) {
        final UUID sessionId = UUID.randomUUID();

        final byte[] sessionIdBytes = ByteBuffer.allocate(16)
                .putLong(sessionId.getMostSignificantBits())
                .putLong(sessionId.getLeastSignificantBits())
                .array();
        final Instant now = clock.instant();
        RegistrationSession session = RegistrationSession.newBuilder()
                .setId(ByteString.copyFrom(sessionIdBytes))
                .setE164(e164)
                .setCreatedEpochMillis(now.toEpochMilli())
                .setExpirationEpochMillis(expiration.toEpochMilli())
                .setMetadata(metadata)
                .build();

        final Document document = new Document()
                .append("_id", new Binary(BsonBinarySubType.UUID_STANDARD, sessionIdBytes))
                .append("data", new Binary(session.toByteArray()))
                .append("version", 1L)
                .append("expiresAt", Date.from(expiration));

        if (!collection.insertOne(document).wasAcknowledged()) {
            throw new IllegalStateException("Registration session write was not acknowledged");
        }

        return session;
    }
}
