package com.chatme.registration.service;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import com.chatme.registration.ratelimit.RateLimitExceededException;
import com.chatme.registration.ratelimit.RateLimitStrategy;
import com.chatme.registration.session.RegistrationSession;
import com.chatme.registration.session.SessionMetadata;
import com.google.i18n.phonenumbers.Phonenumber;

@Service
public class RegistrationService {

    private final RateLimitStrategy<String> sessionCreationRateLimiter;

    public RegistrationService(
            @Qualifier("sessionCreationRateLimitStrategy") RateLimitStrategy<String> sessionCreationRateLimiter) {
        this.sessionCreationRateLimiter = sessionCreationRateLimiter;
    }

    public RegistrationSession createRegistrationSession(
            Phonenumber.PhoneNumber phoneNumber, String collationKey, SessionMetadata sessionMetadata)
            throws RateLimitExceededException {

        sessionCreationRateLimiter.checkRateLimit(collationKey);

        return RegistrationSession.newBuilder().build();
    }
}
