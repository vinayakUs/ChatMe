package com.chatme.registration.service;

import com.chatme.registration.ratelimit.RateLimitExceededException;
import com.chatme.registration.ratelimit.RateLimitStrategy;
import com.chatme.registration.ratelimit.key.SessionCreationKey;
import com.chatme.registration.rpc.RegistrationSessionResponse;
import com.chatme.registration.sender.AttemptData;
import com.chatme.registration.sender.SenderRejectedRequestException;
import com.chatme.registration.sender.VerificationCodeDeliveryException;
import com.chatme.registration.sender.VerificationCodeSender;
import com.chatme.registration.sender.VerificationOutcomeUnknownException;
import com.chatme.registration.sender.VerificationProviderException;
import com.chatme.registration.sender.VerificationResult;
import com.chatme.registration.session.FailedSendAttempt;
import com.chatme.registration.session.FailureReason;
import com.chatme.registration.session.RegistrationAttempt;
import com.chatme.registration.session.RegistrationSession;
import com.chatme.registration.session.SessionAlreadyVerifiedException;
import com.chatme.registration.session.SessionExpiredException;
import com.chatme.registration.session.SessionMetadata;
import com.chatme.registration.session.SessionNotFoundException;
import com.chatme.registration.session.SessionRepository;
import com.chatme.registration.session.VerificationCheckException;
import com.chatme.registration.session.VerificationCheckException.Reason;
import com.chatme.registration.session.VersionedSession;
import com.google.i18n.phonenumbers.NumberParseException;
import com.google.i18n.phonenumbers.PhoneNumberUtil;
import com.google.i18n.phonenumbers.Phonenumber;
import com.google.i18n.phonenumbers.Phonenumber.PhoneNumber;
import com.google.protobuf.ByteString;

import java.nio.ByteBuffer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import javax.crypto.Mac;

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
    private final RateLimitStrategy<String> sendSmsPhoneRateLimiter;
    private final RateLimitStrategy<RegistrationSession> sendSmsSessionRateLimiter;
    private final VerificationCodeSender verificationCodeSender;
    private final RateLimitStrategy<String> checkVerificationCodePhoneRateLimiter;

    private final RateLimitStrategy<RegistrationSession> checkVerificationCodeSessionRateLimiter;

    public RegistrationService(
            @Qualifier("sessionCreationRateLimitStrategy") RateLimitStrategy<SessionCreationKey> sessionCreationRateLimiter,
            @Qualifier("sendSmsPhoneRateLimitStrategy") RateLimitStrategy<String> sendSmsPhoneRateLimiter,
            @Qualifier("sendSmsSessionRateLimitStrategy") RateLimitStrategy<RegistrationSession> sendSmsSessionRateLimiter,
            @Qualifier("checkVerificationCodePhoneRateLimitStrategy") RateLimitStrategy<String> checkVerificationCodePhoneRateLimiter,
            @Qualifier("checkVerificationCodeSessionRateLimitStrategy") RateLimitStrategy<RegistrationSession> checkVerificationCodeSessionRateLimiter,
            SessionRepository repository,
            Clock clock,
            @Value("${registration.session.ttl}") Duration sessionTtl,
            VerificationCodeSender verificationCodeSender) {

        if (sessionTtl.toMillis() <= 0) {
            throw new IllegalArgumentException("Session TTL must be at least 1ms");
        }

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

    /**
     * Creates a new registration session for the given phone number.
     * 
     * @param phoneNumber the phone number for which to create a new registration
     *                    session
     * @return the newly-created registration session
     * @throws RateLimitExceededException if the caller must wait before creating
     *                                    another session for the given phone number
     */

    public RegistrationSession createRegistrationSession(
            Phonenumber.PhoneNumber phoneNumber,
            String collationKey,
            SessionMetadata sessionMetadata) throws RateLimitExceededException {

        final String e164 = PhoneNumberUtil.getInstance().format(phoneNumber, PhoneNumberUtil.PhoneNumberFormat.E164);
        sessionCreationRateLimiter.checkRateLimit(new SessionCreationKey(e164, collationKey));
        return repository.createSession(e164, sessionMetadata, clock.instant().plus(sessionTtl));

    }

    public RegistrationSession sendVerificationCode(ByteString sessionId)
            throws SessionNotFoundException, RateLimitExceededException, SessionAlreadyVerifiedException,
            SessionExpiredException, SenderRejectedRequestException {

        final RegistrationSession session = repository.getSession(sessionId)
                .orElseThrow(SessionNotFoundException::new);

        requireActive(session, clock.instant().toEpochMilli());

        if (session.getVerified()) {
            throw new SessionAlreadyVerifiedException();
        }

        sendSmsSessionRateLimiter.checkRateLimit(session);
        sendSmsPhoneRateLimiter.checkRateLimit(session.getE164());
        final PhoneNumber phoneNumber = getPhoneNumberFromSession(session);

        final ByteString attemptId = generateAttemptId();
        final String senderName = verificationCodeSender.getName();
        final Instant startedAt = clock.instant();
        // The Redis call may have taken us past the session deadline.
        requireActive(session, startedAt.toEpochMilli());

        final AttemptData attemptData;
        try {
            attemptData = verificationCodeSender.sendVerificationCode(phoneNumber);
        } catch (SenderRejectedRequestException ex) {

            final FailedSendAttempt failedAttempt = FailedSendAttempt.newBuilder()
                    .setAttemptId(attemptId)
                    .setCreatedEpochMillis(startedAt.toEpochMilli())
                    .setSenderName(senderName)
                    .setFailureReason(FailureReason.REJECTED)
                    .build();

            repository.updateSession(sessionId, sessionToUpdate -> sessionToUpdate.toBuilder()
                    .addFailedAttempts(failedAttempt)
                    .build());

            throw ex;
        }
        final RegistrationAttempt attempt = buildRegistrationAttempt(attemptId, attemptData);

        return repository.updateSession(sessionId, sessionToUpdate -> {

            if (sessionToUpdate.getVerified()) {
                return sessionToUpdate;
            }

            final RegistrationSession.Builder builder = sessionToUpdate.toBuilder()
                    .setVerificationCheckCount(0)
                    .setLastVerificationCheckEpochMillis(0)
                    .addRegistrationAttempts(attempt);

            final Instant expiration = getSessionExpiration(builder.build());

            return builder
                    .setExpirationEpochMillis(expiration.toEpochMilli())
                    .build();
        });
    }

    public RegistrationSessionResponse buildSessionMetadata(RegistrationSession session)
            throws SessionExpiredException {

        requireActive(session, clock.millis());
        final Optional<Instant> nextSms = getNextSmsTime(session);
        long now = clock.millis();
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

        return sessionBuilder.build();
    }

    public RegistrationSession checkVerificationCode(
            ByteString sessionId,
            String verificationCode)
            throws SessionNotFoundException,
            SessionExpiredException,
            RateLimitExceededException,
            VerificationCheckException {

        final VersionedSession current = loadVersionedSession(sessionId);

        final RegistrationSession session = current.session();

        requireActive(session, clock.millis());

        if (session.getVerified()) {
            return session;
        }

        final RegistrationAttempt attempt = getLatestRegistrationAttempt(session);

        requireValidAttempt(attempt, clock.millis());

        checkVerificationCodeSessionRateLimiter
                .checkRateLimit(session);

        checkVerificationCodePhoneRateLimiter
                .checkRateLimit(session.getE164());

        final VersionedSession reserved = reserveVerificationCheck(
                current,
                attempt.getAttemptId());

        if (reserved.session().getVerified()) {
            return reserved.session();
        }

        final VerificationResult result = verificationCodeSender.checkVerificationCode(
                sessionId,
                attempt,
                verificationCode);

        return switch (result) {

            case APPROVED -> markSessionVerified(
                    reserved,
                    attempt.getAttemptId());

            case INVALID_CODE -> {

                if (checkVerificationCodeSessionRateLimiter
                        .getTimeOfNextAction(reserved.session())
                        .isEmpty()) {

                    throw new VerificationCheckException(
                            Reason.ATTEMPTS_EXHAUSTED);
                }

                throw new VerificationCheckException(
                        Reason.INVALID_CODE);
            }

            case EXPIRED -> throw new VerificationCheckException(
                    Reason.CODE_EXPIRED);

            case ATTEMPTS_EXHAUSTED ->
                throw new VerificationCheckException(
                        Reason.ATTEMPTS_EXHAUSTED);

            case UNAVAILABLE -> throw new VerificationCheckException(
                    Reason.CODE_UNAVAILABLE);
        };
    }

    public Optional<RegistrationSession> getRegistrationSession(ByteString sessionId) {
        return repository.getSession(sessionId);
    }

    private Optional<Instant> getNextSmsTime(
            RegistrationSession session) {

        if (session.getVerified()) {
            return Optional.empty();
        }

        return sendSmsSessionRateLimiter
                .getTimeOfNextAction(session)
                .flatMap(sessionNext -> sendSmsPhoneRateLimiter
                        .getTimeOfNextAction(session.getE164())
                        .map(phoneNext -> phoneNext.isAfter(sessionNext)
                                ? phoneNext
                                : sessionNext));
    }

    private static void requireActive(RegistrationSession session, long now) throws SessionExpiredException {
        if (session.getExpirationEpochMillis() <= now) {
            throw new SessionExpiredException();
        }
    }

    private RegistrationAttempt getLatestRegistrationAttempt(
            RegistrationSession session)
            throws VerificationCheckException {

        return session.getRegistrationAttemptsList()
                .stream()
                .max(Comparator
                        .comparingLong(RegistrationAttempt::getCreatedEpochMillis)
                        .thenComparing(
                                RegistrationAttempt::getAttemptId,
                                ByteString.unsignedLexicographicalComparator()))
                .orElseThrow(() -> new VerificationCheckException(
                        Reason.CODE_NOT_REQUESTED));
    }

    private static ByteString generateAttemptId() {
        final UUID id = UUID.randomUUID();
        return ByteString.copyFrom(ByteBuffer.allocate(16)
                .putLong(id.getMostSignificantBits())
                .putLong(id.getLeastSignificantBits())
                .array());
    }

    private void requireValidAttempt(
            RegistrationAttempt attempt,
            long now)
            throws VerificationCheckException {

        if (attempt.getExpirationEpochMillis() <= now) {
            throw new VerificationCheckException(
                    Reason.CODE_EXPIRED);
        }

        if (!verificationCodeSender.getName()
                .equals(attempt.getSenderName())) {

            throw new VerificationProviderException(
                    "Verification sender unavailable");
        }
    }

    private VersionedSession reserveVerificationCheck(
            VersionedSession current,
            ByteString expectedAttemptId)
            throws SessionNotFoundException,
            SessionExpiredException,
            RateLimitExceededException,
            VerificationCheckException {

        final ByteString sessionId = current.session().getId();

        for (int i = 0; i < MAX_UPDATE_ATTEMPTS; i++) {

            if (i > 0) {
                current = loadVersionedSession(sessionId);
            }

            final RegistrationSession session = current.session();
            final long now = clock.millis();

            requireActive(session, now);

            if (session.getVerified()) {
                return current;
            }

            final RegistrationAttempt attempt = getLatestRegistrationAttempt(session);

            if (!attempt.getAttemptId().equals(expectedAttemptId)) {
                throw new VerificationCheckException(
                        Reason.CODE_UNAVAILABLE);
            }

            requireValidAttempt(attempt, now);

            checkVerificationCodeSessionRateLimiter
                    .checkRateLimit(session);

            final RegistrationSession updated = session.toBuilder()
                    .setVerificationCheckCount(
                            session.getVerificationCheckCount() + 1)
                    .setLastVerificationCheckEpochMillis(now)
                    .build();

            if (repository.updateSession(updated, current.version())) {

                return new VersionedSession(
                        updated,
                        current.version() + 1);
            }
        }

        throw new IllegalStateException(
                "Verification reservation retries exhausted");
    }

    private RegistrationSession markSessionVerified(
            VersionedSession current,
            ByteString expectedAttemptId)
            throws SessionNotFoundException,
            SessionExpiredException,
            VerificationCheckException {

        final ByteString sessionId = current.session().getId();

        for (int i = 0; i < MAX_UPDATE_ATTEMPTS; i++) {

            if (i > 0) {
                current = loadVersionedSession(sessionId);
            }

            final RegistrationSession session = current.session();
            final long now = clock.millis();

            requireActive(session, now);

            if (session.getVerified()) {
                return session;
            }

            final RegistrationAttempt attempt = getLatestRegistrationAttempt(session);

            if (!attempt.getAttemptId().equals(expectedAttemptId)) {
                throw new VerificationCheckException(
                        Reason.CODE_UNAVAILABLE);
            }

            requireValidAttempt(attempt, now);

            final RegistrationSession updated = session.toBuilder()
                    .setVerified(true)
                    .build();

            if (repository.updateSession(updated, current.version())) {
                return updated;
            }
        }

        throw new VerificationOutcomeUnknownException(
                "Could not persist approved verification");
    }

    private Instant getSessionExpiration(
            final RegistrationSession session) {

        if (session.getVerified()) {
            return Instant.ofEpochMilli(
                    session.getLastVerificationCheckEpochMillis())
                    .plus(sessionTtl);
        }

        final List<Instant> candidateExpirations = new ArrayList<>(
                session.getRegistrationAttemptsList()
                        .stream()
                        .map(attempt -> Instant.ofEpochMilli(
                                attempt.getExpirationEpochMillis()))
                        .toList());

        sendSmsSessionRateLimiter.getTimeOfNextAction(session)
                .map(nextAction -> nextAction.plus(sessionTtl))
                .ifPresent(candidateExpirations::add);

        session.getRegistrationAttemptsList()
                .stream()
                .max(Comparator.comparingLong(
                        RegistrationAttempt::getCreatedEpochMillis)
                        .thenComparing(
                                RegistrationAttempt::getAttemptId,
                                ByteString.unsignedLexicographicalComparator()))
                .filter(attempt -> attempt.getExpirationEpochMillis() > clock.millis())
                .flatMap(attempt -> checkVerificationCodeSessionRateLimiter
                        .getTimeOfNextAction(session))
                .map(nextAction -> nextAction.plus(sessionTtl))
                .ifPresent(candidateExpirations::add);

        return candidateExpirations.stream()
                .max(Comparator.naturalOrder())
                .orElse(Instant.ofEpochMilli(
                        session.getExpirationEpochMillis()));
    }

    private RegistrationAttempt buildRegistrationAttempt(
            ByteString attemptId,
            AttemptData attemptData) {

        final Instant currentTime = clock.instant();

        final RegistrationAttempt.Builder builder = RegistrationAttempt.newBuilder()
                .setAttemptId(attemptId)
                .setCreatedEpochMillis(currentTime.toEpochMilli())
                .setExpirationEpochMillis(
                        currentTime.plus(verificationCodeSender.getAttemptTtl())
                                .toEpochMilli())
                .setSenderName(verificationCodeSender.getName())
                .setSenderData(
                        ByteString.copyFrom(attemptData.senderData()));

        attemptData.remoteId().ifPresent(builder::setRemoteId);

        return builder.build();
    }

    private static PhoneNumber getPhoneNumberFromSession(
            RegistrationSession session) {

        try {
            return PhoneNumberUtil.getInstance()
                    .parse(session.getE164(), null);

        } catch (NumberParseException ex) {
            throw new IllegalStateException(
                    "Invalid phone number in registration session", ex);
        }
    }
}
