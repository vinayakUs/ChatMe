package com.chatme.registration.sender.local;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.chatme.registration.sender.AttemptData;
import com.chatme.registration.sender.VerificationCodeSender;
import com.google.i18n.phonenumbers.Phonenumber.PhoneNumber;

public class LocalVerificationCodeSender implements VerificationCodeSender {

    private static final Logger log = LoggerFactory.getLogger(LocalVerificationCodeSender.class);

    private static final String SENDER_NAME = "local";
    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private static final int NONCE_LENGTH = 16;
    private static final int HMAC_LENGTH = 32;

    private final SecureRandom random = new SecureRandom();

    private final Duration ttl;
    private final SecretKeySpec secretKey;
    private final Consumer<String> codeOutput;

    public LocalVerificationCodeSender(Duration ttl) {

        this(ttl, code -> log.info(
                "[DEV OTP] Code: {} | Validity: {} seconds",
                code,
                ttl.toSeconds()));
    }

    LocalVerificationCodeSender(Duration ttl, Consumer<String> codeOutput) {

        if (ttl.toMillis() <= 0) {
            throw new IllegalArgumentException("Invalid OTP TTL");
        }

        this.ttl = ttl;
        this.codeOutput = Objects.requireNonNull(codeOutput);

        final byte[] secret = new byte[32];
        random.nextBytes(secret);

        this.secretKey = new SecretKeySpec(secret, HMAC_ALGORITHM);
    }

    @Override
    public String getName() {
        return SENDER_NAME;
    }

    @Override
    public Duration getAttemptTtl() {
        return ttl;
    }

    @Override
    public AttemptData sendVerificationCode(PhoneNumber phoneNumber) {

        final String code = generateCode();

        final byte[] nonce = new byte[NONCE_LENGTH];
        random.nextBytes(nonce);

        final byte[] hmac = generateHmac(nonce, code);

        final byte[] senderData = ByteBuffer
                .allocate(NONCE_LENGTH + HMAC_LENGTH)
                .put(nonce)
                .put(hmac)
                .array();

        codeOutput.accept(code);

        return new AttemptData(Optional.empty(), senderData);
    }

    @Override
    public boolean checkVerificationCode(
            String verificationCode,
            byte[] senderData) {

        if (senderData == null
                || senderData.length != NONCE_LENGTH + HMAC_LENGTH) {

            throw new IllegalStateException(
                    "Invalid local verification data");
        }

        final ByteBuffer buffer = ByteBuffer.wrap(senderData);

        final byte[] nonce = new byte[NONCE_LENGTH];
        final byte[] expectedHmac = new byte[HMAC_LENGTH];

        buffer.get(nonce);
        buffer.get(expectedHmac);

        final byte[] actualHmac = generateHmac(nonce, verificationCode);

        return MessageDigest.isEqual(expectedHmac, actualHmac);
    }

    private String generateCode() {

        return String.format(
                Locale.ROOT,
                "%06d",
                random.nextInt(1_000_000));
    }

    private byte[] generateHmac(byte[] nonce, String code) {

        try {
            final Mac mac = Mac.getInstance(HMAC_ALGORITHM);

            mac.init(secretKey);
            mac.update(nonce);

            return mac.doFinal(
                    code.getBytes(StandardCharsets.US_ASCII));

        } catch (GeneralSecurityException ex) {

            throw new IllegalStateException(
                    "Failed to generate OTP HMAC", ex);
        }
    }
}