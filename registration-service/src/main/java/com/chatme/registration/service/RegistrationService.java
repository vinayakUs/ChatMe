package com.chatme.registration.service;

import org.signal.registration.session.SessionMetadata;
import org.springframework.stereotype.Service;
import com.google.i18n.phonenumbers.Phonenumber;

@Service
public class RegistrationService {

    public void createRegistrationSession(
        Phonenumber.PhoneNumber phoneNumber,
        String collationKey,
        SessionMetadata sessionMetadata
    ) {
    }
    
}
