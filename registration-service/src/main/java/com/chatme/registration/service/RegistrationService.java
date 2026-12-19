package com.chatme.registration.service;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import com.chatme.registration.ratelimit.RateLimitExceededException;
import com.chatme.registration.ratelimit.RateLimitStrategy;
import com.chatme.registration.ratelimit.key.SessionCreationKey;
import com.chatme.registration.session.RegistrationSession;
import com.chatme.registration.session.SessionMetadata;
import com.google.i18n.phonenumbers.PhoneNumberUtil;
import com.google.i18n.phonenumbers.Phonenumber;

@Service
public class RegistrationService {

    private final RateLimitStrategy<SessionCreationKey> sessionCreationRateLimiter;

    public RegistrationService(
            @Qualifier("sessionCreationRateLimitStrategy")
                    RateLimitStrategy<SessionCreationKey> sessionCreationRateLimiter) {
        this.sessionCreationRateLimiter = sessionCreationRateLimiter;
    }

    public RegistrationSession createRegistrationSession(
            Phonenumber.PhoneNumber phoneNumber, String collationKey, SessionMetadata sessionMetadata)
            throws RateLimitExceededException {

        final String e164 = PhoneNumberUtil.getInstance().format(phoneNumber, PhoneNumberUtil.PhoneNumberFormat.E164);

        sessionCreationRateLimiter.checkRateLimit(new SessionCreationKey(e164, collationKey));

        return RegistrationSession.newBuilder().build();
    }
}
