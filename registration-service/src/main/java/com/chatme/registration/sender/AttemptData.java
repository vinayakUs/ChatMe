package com.chatme.registration.sender;

import java.util.Objects;
import java.util.Optional;

/**
 * Contains provider-specific information returned after
 * successfully requesting a verification code.
 *
 * @param remoteId optional provider-specific delivery attempt identifier
 * @param senderData opaque data required to verify the code later
 */
public record AttemptData(
        Optional<String> remoteId,
        byte[] senderData) {

    public AttemptData {
        Objects.requireNonNull(remoteId);
        Objects.requireNonNull(senderData);
    }
}