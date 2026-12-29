package com.chatme.registration.sender;

import java.time.Duration;
import java.util.Objects;

import com.google.protobuf.ByteString;

public record AttemptData(
        ByteString senderData,
        String remoteId,
        Duration ttl) {

    public AttemptData {
        Objects.requireNonNull(senderData);
        Objects.requireNonNull(remoteId);
        Objects.requireNonNull(ttl);

        if (ttl.toMillis() <= 0) {
            throw new IllegalArgumentException(
                    "Verification TTL must be at least 1ms");
        }
    }

    @Override
    public String toString() {
        return "AttemptData[ttl=" + ttl + "]";
    }
}