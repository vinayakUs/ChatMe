package com.chatme.registration.sender.twilio;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.chatme.registration.sender.AttemptData;
import com.chatme.registration.sender.SenderRejectedRequestException;
import com.chatme.registration.sender.VerificationCodeSender;
import com.google.i18n.phonenumbers.PhoneNumberUtil;
import com.google.i18n.phonenumbers.Phonenumber.PhoneNumber;
import com.google.protobuf.InvalidProtocolBufferException;
import com.twilio.exception.ApiException;
import com.twilio.http.TwilioRestClient;
import com.twilio.rest.verify.v2.service.Verification;
import com.twilio.rest.verify.v2.service.VerificationCheck;
import com.twilio.rest.verify.v2.service.VerificationCreator;

public class TwilioVerificationCodeSender implements VerificationCodeSender {

    private static final Logger log = LoggerFactory.getLogger(TwilioVerificationCodeSender.class);

    private static final String SENDER_NAME = "twilio-verify";

    private final TwilioRestClient twilioRestClient;
    private final TwilioProperties properties;

    public TwilioVerificationCodeSender(TwilioRestClient twilioRestClient, TwilioProperties properties) {

        this.twilioRestClient = twilioRestClient;
        this.properties = properties;
    }

    @Override
    public String getName() {
        return SENDER_NAME;
    }

    @Override
    public AttemptData sendVerificationCode(PhoneNumber phoneNumber) throws SenderRejectedRequestException {

        final VerificationCreator verificationCreator = Verification.creator(
                properties.serviceSid(),
                PhoneNumberUtil.getInstance().format(
                        phoneNumber,
                        PhoneNumberUtil.PhoneNumberFormat.E164),
                Verification.Channel.SMS.toString());

        try {
            final Verification verification = verificationCreator.create(twilioRestClient);
            final Optional<String> maybeAttemptSid = Optional.ofNullable(verification.getSendCodeAttempts())
                    .orElseGet(List::of)
                    .stream()
                    .filter(attempt -> attempt instanceof Map<?, ?>)
                    .map(attempt -> ((Map<?, ?>) attempt).get("attempt_sid"))
                    .filter(Objects::nonNull)
                    .map(x -> x.toString())
                    .findFirst();
            return new AttemptData(
                    maybeAttemptSid,
                    TwilioVerifySessionData.newBuilder()
                            .setVerificationSid(verification.getSid())
                            .build()
                            .toByteArray());
        } catch (ApiException ex) {
            throw TwilioExceptions.toSenderRejectedException(ex)
                    .orElseThrow(() -> new UncheckedIOException(new IOException(ex)));

        }
    }

    @Override
    public boolean checkVerificationCode(String verificationCode, byte[] senderData)
            throws SenderRejectedRequestException {

        try {
            final String verificationSid = TwilioVerifySessionData.parseFrom(senderData)
                    .getVerificationSid();
            if (StringUtils.isBlank(verificationSid)) {
                throw new IllegalStateException(
                        "Missing Twilio verification SID");
            }

            final VerificationCheck verificationCheck = VerificationCheck.creator(properties.serviceSid())
                    .setVerificationSid(verificationSid)
                    .setCode(verificationCode)
                    .create(twilioRestClient);

            final Boolean valid = verificationCheck.getValid();

            if (valid == null) {
                throw new IllegalStateException(
                        "Missing Twilio verification result");
            }

            return valid;
        } catch (ApiException ex) {

            throw TwilioExceptions.toSenderRejectedException(ex)
                    .orElseThrow(() -> new UncheckedIOException(new IOException(ex)));

        } catch (InvalidProtocolBufferException ex) {
            log.error("Failed to parse Twilio sender data", ex);
            throw new UncheckedIOException(ex);

        }

    }

    @Override
    public Duration getAttemptTtl() {
        return properties.ttl();
    }

}
