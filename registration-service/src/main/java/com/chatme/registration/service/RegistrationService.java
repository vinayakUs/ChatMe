package com.chatme.registration.service;

import org.signal.registration.session.RegistrationSession;
import org.signal.registration.session.SessionMetadata;
import org.springframework.stereotype.Service;

import com.chatme.registration.client.hlr.HlrClient;
import com.chatme.registration.client.hlr.HlrResponse;
import com.google.i18n.phonenumbers.PhoneNumberUtil;
import com.google.i18n.phonenumbers.Phonenumber;
import com.google.i18n.phonenumbers.PhoneNumberUtil.PhoneNumberFormat;

@Service
public class RegistrationService {

    private final HlrClient hlrClient;

    public RegistrationService(HlrClient hlrClient) {
        this.hlrClient = hlrClient;
    }

    public RegistrationSession createRegistrationSession(
            Phonenumber.PhoneNumber phoneNumber, String collationKey, SessionMetadata sessionMetadata) {

        HlrResponse response = hlrClient.lookup(PhoneNumberUtil.getInstance()
                .format(phoneNumber, PhoneNumberFormat.E164)
                .substring(1));

        System.out.println(response);

        return RegistrationSession.newBuilder().build();
    }
}
