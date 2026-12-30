package com.chatme.registration.sender;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import com.chatme.registration.rpc.RegistrationServiceGrpcEndpoint;
import com.chatme.registration.session.RegistrationAttempt;
import com.google.protobuf.ByteString;

public class LocalVerificationCodeSender implements VerificationCodeSender {
    private static final String SENDER_NAME = "local";
    private final SecureRandom random = new SecureRandom();
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private final Clock clock;
    private final Duration ttl;
    private final SecretKeySpec secretKey;
    private static final int MAX_MESSAGES = 256;

    private static final Logger log = LoggerFactory.getLogger(LocalVerificationCodeSender.class);

    private final LinkedHashMap<ByteString, Message> inbox = new LinkedHashMap<>();

    public LocalVerificationCodeSender(Clock clock, Duration ttl) {

        if (ttl.toMillis() <= 0) {
            throw new IllegalArgumentException("Invalid OTP TTL");
        }

        this.clock = clock;
        this.ttl = ttl;

        final byte[] secret = new byte[32];
        random.nextBytes(secret);

        this.secretKey = new SecretKeySpec(secret, HMAC_ALGORITHM);
    }

    @Override
    public String getName() {
        return SENDER_NAME;
    }

    @Override
    public synchronized AttemptData sendVerificationCode(String e164, ByteString sessionId, ByteString attemptId)
            throws VerificationCodeDeliveryException {
        final String code = generateCode();
        log.info("[DEV OTP] Code: {} | Validity: {} seconds", code, ttl.toSeconds());

        final ByteString senderData = generateHmac(sessionId, attemptId, code);
        final String remoteId = "local-" + HexFormat.of().formatHex(attemptId.toByteArray());
        final long expiration = clock.instant().plus(ttl).toEpochMilli();
        removeExpiredMessages();
        inbox.remove(sessionId);
        if (inbox.size() >= MAX_MESSAGES) {
            inbox.remove(inbox.keySet().iterator().next());
        }

        inbox.put(sessionId, new Message(code, expiration));

        return new AttemptData(senderData, remoteId, ttl);
    }

    private String generateCode() {
      return String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
       
    }

    private ByteString generateHmac(ByteString sessionId, ByteString attemptId, String code) {

        try {
            final Mac mac = Mac.getInstance(HMAC_ALGORITHM);

            mac.init(secretKey);
            mac.update(sessionId.toByteArray());
            mac.update(attemptId.toByteArray());

            final byte[] hmac = mac.doFinal(code.getBytes(StandardCharsets.US_ASCII));

            return ByteString.copyFrom(hmac);

        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Failed to generate OTP HMAC", e);
        }
    }

    synchronized Optional<String> takeCode(ByteString sessionId) {

        removeExpiredMessages();

        final Message message = inbox.remove(sessionId);

        return message == null ? Optional.empty() : Optional.of(message.code);
    }

    private void removeExpiredMessages() {

        final long now = clock.millis();

        inbox.values().removeIf(message -> message.expiresAt <= now);
    }

    private static final class Message {

        private final String code;
        private final long expiresAt;

        private Message(String code, long expiresAt) {
            this.code = code;
            this.expiresAt = expiresAt;
        }
    }

    @Override
    public VerificationResult checkVerificationCode(ByteString sessionId, RegistrationAttempt attempt,
            String verificationCode) {

    final ByteString expectedHmac = attempt.getSenderData();

    if (expectedHmac.isEmpty()) {
        throw new IllegalStateException(
                "Missing local verification data");
    }
    final ByteString actualHmac = generateHmac(
            sessionId,
            attempt.getAttemptId(),
            verificationCode);

    final boolean matched = MessageDigest.isEqual(
            expectedHmac.toByteArray(),
            actualHmac.toByteArray());

    return matched
            ? VerificationResult.APPROVED
            : VerificationResult.INVALID_CODE;

    }
}
