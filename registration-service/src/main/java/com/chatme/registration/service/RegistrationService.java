package com.chatme.registration.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import com.chatme.registration.ratelimit.RateLimitExceededException;
import com.chatme.registration.ratelimit.RateLimitStrategy;
import com.chatme.registration.ratelimit.key.SessionCreationKey;
import com.chatme.registration.rpc.RegistrationSessionResponse;
import com.chatme.registration.session.RegistrationSession;
import com.chatme.registration.session.SessionMetadata;
import com.chatme.registration.session.SessionRepository;
import com.google.i18n.phonenumbers.PhoneNumberUtil;
import com.google.i18n.phonenumbers.Phonenumber;
import com.google.protobuf.ByteString;

@Service
public class RegistrationService {

    private final RateLimitStrategy<SessionCreationKey> sessionCreationRateLimiter;
    private final SessionRepository repository;
    private final Clock clock;
    private final Duration sessionTtl;

    public RegistrationService(
            @Qualifier("sessionCreationRateLimitStrategy")
                    RateLimitStrategy<SessionCreationKey> sessionCreationRateLimiter,
            SessionRepository repository,
            Clock clock,
            @Value("${registration.session.ttl}") Duration sessionTtl) {

        if (sessionTtl.toMillis() <= 0) {
            throw new IllegalArgumentException("Session TTL must be at least 1ms");
        }

        this.sessionCreationRateLimiter = sessionCreationRateLimiter;
        this.repository = repository;
        this.clock = clock;
        this.sessionTtl = sessionTtl;
    }

    public RegistrationSession createRegistrationSession(
            Phonenumber.PhoneNumber phoneNumber, String collationKey, SessionMetadata sessionMetadata)
            throws RateLimitExceededException {

        final String e164 = PhoneNumberUtil.getInstance().format(phoneNumber, PhoneNumberUtil.PhoneNumberFormat.E164);

        sessionCreationRateLimiter.checkRateLimit(new SessionCreationKey(e164, collationKey));

        return repository.createSession(e164, sessionMetadata, clock.instant().plus(sessionTtl));
    }

    public RegistrationSessionResponse buildSessionMetadata(RegistrationSession session) {
        final long remainingMillis = session.getExpirationEpochMillis() - clock.millis();
        if (remainingMillis <= 0) {
            throw new IllegalStateException("Registration session has expired");
        }

        return RegistrationSessionResponse.newBuilder()
                .setSessionId(session.getId())
                .setPhoneNo(session.getE164())
                .setVerified(false)
                .setMayReqSms(true)
                .setNextSmsSeconds(0)
                .setExpiresInSeconds(Math.ceilDiv(remainingMillis, 1000L))
                .build();
    }

    public Optional<RegistrationSession> getRegistrationSession(ByteString sessionId) {
        return repository.getSession(sessionId).filter(session -> session.getExpirationEpochMillis() > clock.millis());
    }
}
