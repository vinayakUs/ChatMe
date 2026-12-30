package com.chatme.registration.service;

import com.chatme.registration.ratelimit.RateLimitExceededException;
import com.chatme.registration.ratelimit.RateLimitStrategy;
import com.chatme.registration.ratelimit.key.SessionCreationKey;
import com.chatme.registration.rpc.RegistrationSessionResponse;
import com.chatme.registration.sender.AttemptData;
import com.chatme.registration.sender.VerificationCodeDeliveryException;
import com.chatme.registration.sender.VerificationCodeSender;
import com.chatme.registration.sender.VerificationOutcomeUnknownException;
import com.chatme.registration.sender.VerificationProviderException;
import com.chatme.registration.session.FailedSendAttempt;
import com.chatme.registration.session.RegistrationAttempt;
import com.chatme.registration.session.RegistrationSession;
import com.chatme.registration.session.SessionAlreadyVerifiedException;
import com.chatme.registration.session.SessionExpiredException;
import com.chatme.registration.session.SessionMetadata;
import com.chatme.registration.session.SessionNotFoundException;
import com.chatme.registration.session.SessionRepository;
import com.chatme.registration.session.NoCodeSentException;
import com.chatme.registration.session.AttemptExpiredException;
import com.chatme.registration.session.CodeUnavailableException;
import com.chatme.registration.session.VersionedSession;
import com.google.i18n.phonenumbers.PhoneNumberUtil;
import com.google.i18n.phonenumbers.Phonenumber;
import com.google.protobuf.ByteString;
import com.mongodb.MongoException;

import java.nio.ByteBuffer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.Optional;
import java.util.UUID;


import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class RegistrationService {

    private static final int MAX_UPDATE_ATTEMPTS = 3;

    private final RateLimitStrategy<SessionCreationKey> sessionCreationRateLimiter;
    private final SessionRepository repository;
    private final Clock clock;
    private final Duration sessionTtl;
    private final Duration maxLifetime;
    private final RateLimitStrategy<String> sendSmsPhoneRateLimiter;
    private final RateLimitStrategy<RegistrationSession> sendSmsSessionRateLimiter;
    private final VerificationCodeSender verificationCodeSender;
    private final RateLimitStrategy<String> checkVerificationCodePhoneRateLimiter;

    private final RateLimitStrategy<RegistrationSession> checkVerificationCodeSessionRateLimiter;

    public RegistrationService(
            @Qualifier("sessionCreationRateLimitStrategy")
                    RateLimitStrategy<SessionCreationKey> sessionCreationRateLimiter,
            @Qualifier("sendSmsPhoneRateLimitStrategy") RateLimitStrategy<String> sendSmsPhoneRateLimiter,
            @Qualifier("sendSmsSessionRateLimitStrategy")
                    RateLimitStrategy<RegistrationSession> sendSmsSessionRateLimiter,
            @Qualifier("checkVerificationCodePhoneRateLimitStrategy")
                    RateLimitStrategy<String> checkVerificationCodePhoneRateLimiter,
            @Qualifier("checkVerificationCodeSessionRateLimitStrategy")
                    RateLimitStrategy<RegistrationSession> checkVerificationCodeSessionRateLimiter,
            SessionRepository repository,
            Clock clock,
            @Value("${registration.session.ttl}") Duration sessionTtl,
            @Value("${registration.session.max-lifetime:30m}") Duration maxLifetime,
            VerificationCodeSender verificationCodeSender) {

        if (sessionTtl.toMillis() <= 0) {
            throw new IllegalArgumentException("Session TTL must be at least 1ms");
        }

        if (maxLifetime.compareTo(sessionTtl) < 0) {
            throw new IllegalArgumentException("Maximum lifetime must cover the initial session TTL");
        }
        this.maxLifetime = maxLifetime;
        this.sessionCreationRateLimiter = sessionCreationRateLimiter;
        this.repository = repository;
        this.clock = clock;
        this.sessionTtl = sessionTtl;
        this.sendSmsPhoneRateLimiter = sendSmsPhoneRateLimiter;
        this.sendSmsSessionRateLimiter = sendSmsSessionRateLimiter;
        this.verificationCodeSender = verificationCodeSender;
        this.checkVerificationCodePhoneRateLimiter = checkVerificationCodePhoneRateLimiter;
        this.checkVerificationCodeSessionRateLimiter = checkVerificationCodeSessionRateLimiter;
    }

    public RegistrationSession createRegistrationSession(
            Phonenumber.PhoneNumber phoneNumber, String collationKey, SessionMetadata sessionMetadata)
            throws RateLimitExceededException {

        final String e164 = PhoneNumberUtil.getInstance().format(phoneNumber, PhoneNumberUtil.PhoneNumberFormat.E164);
        sessionCreationRateLimiter.checkRateLimit(new SessionCreationKey(e164, collationKey));
        return repository.createSession(e164, sessionMetadata, clock.instant().plus(sessionTtl));
    }

    public RegistrationSession sendVerificationCode(ByteString sessionId)
            throws SessionNotFoundException, RateLimitExceededException, SessionAlreadyVerifiedException,
                    SessionExpiredException, VerificationCodeDeliveryException {

        final VersionedSession current = loadVersionedSession(sessionId);
        final RegistrationSession session = current.session();
        requireActive(session, clock.instant().toEpochMilli());
        if (session.getVerified()) {
            throw new SessionAlreadyVerifiedException();
        }
        if (checkVerificationCodeSessionRateLimiter.getTimeOfNextAction(session).isEmpty()) {
            throw new RateLimitExceededException(null);
        }
        sendSmsSessionRateLimiter.checkRateLimit(session);
        sendSmsPhoneRateLimiter.checkRateLimit(session.getE164());

        final ByteString attemptId = generateAttemptId();
        final String senderName = verificationCodeSender.getName();
        final Instant startedAt = clock.instant();
        // The Redis call may have taken us past the session deadline.
        requireActive(session, startedAt.toEpochMilli());

        final AttemptData result;
        try {
            result = verificationCodeSender.sendVerificationCode(session.getE164(), sessionId, attemptId);
        } catch (VerificationCodeDeliveryException failure) {
            final FailedSendAttempt failedAttempt = FailedSendAttempt.newBuilder()
                    .setAttemptId(attemptId)
                    .setCreatedEpochMillis(startedAt.toEpochMilli())
                    .setSenderName(senderName)
                    .setFailureReason(failure.getFailureReason())
                    .build();

            RegistrationSession changes = RegistrationSession.newBuilder()
                    .addFailedAttempts(failedAttempt)
                    .build();

            updateSession(current, changes);
            throw failure;
        }

        final long expiresAt = Math.min(
                lifetimeDeadline(session), startedAt.plus(result.ttl()).toEpochMilli());

        RegistrationAttempt attempt = RegistrationAttempt.newBuilder()
                .setAttemptId(attemptId)
                .setCreatedEpochMillis(startedAt.toEpochMilli())
                .setExpirationEpochMillis(expiresAt)
                .setSenderName(senderName)
                .setSenderData(result.senderData())
                .setRemoteId(result.remoteId())
                .build();

        RegistrationSession updates = RegistrationSession.newBuilder()
                .addRegistrationAttempts(attempt)
                .build();

        return updateSession(current, updates);
    }

    public RegistrationSessionResponse buildSessionMetadata(RegistrationSession session)
            throws SessionExpiredException {

        requireActive(session, clock.millis());
        final Optional<Instant> nextSms = getNextSmsTime(session);
        final Optional<Instant> nextCheck = getNextCheckTime(session);
        final long now = clock.millis();
        requireActive(session, now);

        final RegistrationSessionResponse.Builder sessionBuilder = RegistrationSessionResponse.newBuilder()
                .setSessionId(session.getId())
                .setPhoneNo(session.getE164())
                .setVerified(session.getVerified())
                .setExpiresInSeconds(Math.ceilDiv(session.getExpirationEpochMillis() - now, 1000L));

        nextSms.filter(next -> next.toEpochMilli() < session.getExpirationEpochMillis())
                .ifPresent(next -> {
                    final long delayMillis = Math.max(0L, next.toEpochMilli() - now);
                    sessionBuilder.setMayReqSms(true).setNextSmsSeconds(Math.ceilDiv(delayMillis, 1000L));
                });

        nextCheck.ifPresent(next -> sessionBuilder.setNextCodeCheckSeconds(
                Math.ceilDiv(Math.max(0L, next.toEpochMilli() - now), 1000L)));
        return sessionBuilder.build();
    }

    public RegistrationSession checkVerificationCode(ByteString sessionId, String verificationCode)
            throws SessionNotFoundException, SessionExpiredException, NoCodeSentException,
                    AttemptExpiredException, CodeUnavailableException, RateLimitExceededException {
        final VersionedSession current = loadVersionedSession(sessionId);
        final RegistrationSession session = current.session();
        requireActive(session, clock.millis());
        if (session.getVerified()) {
            return session;
        }

        final RegistrationAttempt attempt = latestAttempt(session).orElseThrow(NoCodeSentException::new);
        requireCurrentAttempt(session, attempt);
        checkVerificationCodeSessionRateLimiter.checkRateLimit(session);
        checkVerificationCodePhoneRateLimiter.checkRateLimit(session.getE164());

        // Reserve once before calling the provider. Concurrent checks cannot share the final permit.
        final VersionedSession reserved = reserveCheck(current, attempt);
        if (reserved.session().getVerified()) {
            return reserved.session();
        }
        final boolean verified = verificationCodeSender.checkVerificationCode(sessionId, attempt, verificationCode);
        if (!verified) {
            return reserved.session();
        }
        try {
            return markVerified(reserved, attempt);
        } catch (MongoException e) {
            throw new VerificationOutcomeUnknownException("Could not confirm persistence of approval", e);
        }
    }

    public Optional<RegistrationSession> getRegistrationSession(ByteString sessionId) {
        return repository.getSession(sessionId);
    }

    private Optional<Instant> getNextSmsTime(RegistrationSession session) {
        if (session.getVerified() || checkVerificationCodeSessionRateLimiter.getTimeOfNextAction(session).isEmpty()) {
            return Optional.empty();
        }
        return sendSmsSessionRateLimiter.getTimeOfNextAction(session)
                .flatMap(next -> sendSmsPhoneRateLimiter.getTimeOfNextAction(session.getE164())
                        .map(phone -> phone.isAfter(next) ? phone : next));
    }

    private Optional<Instant> getNextCheckTime(RegistrationSession session) {
        if (session.getVerified()) {
            return Optional.empty();
        }
        return latestAttempt(session)
                .filter(attempt -> attempt.getExpirationEpochMillis() > clock.millis())
                .flatMap(attempt -> checkVerificationCodeSessionRateLimiter.getTimeOfNextAction(session)
                        .flatMap(next -> checkVerificationCodePhoneRateLimiter.getTimeOfNextAction(session.getE164())
                                .map(phone -> phone.isAfter(next) ? phone : next))
                        .filter(next -> next.toEpochMilli() < attempt.getExpirationEpochMillis()
                                && next.toEpochMilli() < session.getExpirationEpochMillis()));
    }

    private long lifetimeDeadline(RegistrationSession session) {
        return Instant.ofEpochMilli(session.getCreatedEpochMillis()).plus(maxLifetime).toEpochMilli();
    }

    private RegistrationSession updateSession(VersionedSession current, RegistrationSession changes)
            throws SessionNotFoundException, SessionExpiredException {

        for (int i = 0; i < MAX_UPDATE_ATTEMPTS; i++) {
            if (i > 0) {
                current = loadVersionedSession(current.session().getId());
            }
            requireActive(current.session(), clock.millis());
            final RegistrationSession session = current.session();
            final RegistrationSession.Builder builder = session.toBuilder().mergeFrom(changes);
            // Recompute against the latest version so a racing send cannot shorten the session.
            if (!session.getVerified() && changes.getRegistrationAttemptsCount() > 0) {
                final long codeDeadline = changes.getRegistrationAttempts(0).getExpirationEpochMillis();
                builder.setExpirationEpochMillis(Math.max(session.getExpirationEpochMillis(), codeDeadline));
            }
            final RegistrationSession updated = builder.build();

            if (repository.updateSession(updated, current.version())) {
                return updated;
            }
        }
        throw new IllegalStateException("Session update retries exhausted");
    }

    private VersionedSession loadVersionedSession(ByteString sessionId) throws SessionNotFoundException {
        return repository.getVersionedSession(sessionId).orElseThrow(SessionNotFoundException::new);
    }

    private static void requireActive(RegistrationSession session, long now) throws SessionExpiredException {
        if (session.getExpirationEpochMillis() <= now) {
            throw new SessionExpiredException();
        }
    }

    private static Optional<RegistrationAttempt> latestAttempt(RegistrationSession session) {
        return session.getRegistrationAttemptsList().stream()
                .max(Comparator.comparingLong(RegistrationAttempt::getCreatedEpochMillis)
                        .thenComparing(RegistrationAttempt::getAttemptId, ByteString.unsignedLexicographicalComparator()));
    }

    private static ByteString generateAttemptId() {
        final UUID id = UUID.randomUUID();
        return ByteString.copyFrom(ByteBuffer.allocate(16)
                .putLong(id.getMostSignificantBits())
                .putLong(id.getLeastSignificantBits())
                .array());
    }

    private void requireCurrentAttempt(RegistrationSession session, RegistrationAttempt expected)
            throws AttemptExpiredException, CodeUnavailableException {
        if (latestAttempt(session).filter(expected::equals).isEmpty()) {
            throw new CodeUnavailableException();
        }
        if (expected.getExpirationEpochMillis() <= clock.millis()) {
            throw new AttemptExpiredException();
        }
        if (!verificationCodeSender.getName().equals(expected.getSenderName())) {
            throw new VerificationProviderException("Verification sender unavailable");
        }
    }

    private VersionedSession reserveCheck(VersionedSession current, RegistrationAttempt attempt)
            throws SessionNotFoundException, SessionExpiredException, AttemptExpiredException,
                    CodeUnavailableException, RateLimitExceededException {
        for (int i = 0; i < MAX_UPDATE_ATTEMPTS; i++) {
            if (i > 0) {
                current = loadVersionedSession(current.session().getId());
            }
            final RegistrationSession session = current.session();
            requireActive(session, clock.millis());
            if (session.getVerified()) {
                return current;
            }
            requireCurrentAttempt(session, attempt);
            checkVerificationCodeSessionRateLimiter.checkRateLimit(session);
            final RegistrationSession updated = session.toBuilder()
                    .setVerificationCheckCount(session.getVerificationCheckCount() + 1)
                    .setLastVerificationCheckEpochMillis(clock.millis())
                    .build();
            if (repository.updateSession(updated, current.version())) {
                return new VersionedSession(updated, current.version() + 1);
            }
        }
        throw new IllegalStateException("Verification reservation retries exhausted");
    }

    private RegistrationSession markVerified(VersionedSession current, RegistrationAttempt attempt)
            throws SessionNotFoundException, SessionExpiredException, AttemptExpiredException,
                    CodeUnavailableException {
        final long verifiedDeadline = clock.instant().plus(sessionTtl).toEpochMilli();
        for (int i = 0; i < MAX_UPDATE_ATTEMPTS; i++) {
            if (i > 0) {
                current = loadVersionedSession(current.session().getId());
            }
            final RegistrationSession session = current.session();
            requireActive(session, clock.millis());
            if (session.getVerified()) {
                return session;
            }
            requireCurrentAttempt(session, attempt);
            final RegistrationSession updated = session.toBuilder()
                    .setVerified(true)
                    .setExpirationEpochMillis(Math.min(verifiedDeadline, lifetimeDeadline(session)))
                    .build();
            if (repository.updateSession(updated, current.version())) {
                return updated;
            }
        }
        throw new VerificationOutcomeUnknownException("Could not persist approved verification");
    }
}
