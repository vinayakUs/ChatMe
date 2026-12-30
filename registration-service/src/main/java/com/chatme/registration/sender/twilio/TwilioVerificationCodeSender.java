package com.chatme.registration.sender.twilio;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.chatme.registration.sender.AttemptData;
import com.chatme.registration.sender.SendOutcomeUnknownException;
import com.chatme.registration.sender.VerificationCodeDeliveryException;
import com.chatme.registration.sender.VerificationCodeSender;
import com.chatme.registration.sender.VerificationOutcomeUnknownException;
import com.chatme.registration.sender.VerificationProviderException;
import com.chatme.registration.session.CodeUnavailableException;
import com.chatme.registration.session.FailureReason;
import com.chatme.registration.session.RegistrationAttempt;
import com.google.protobuf.ByteString;

public class TwilioVerificationCodeSender implements VerificationCodeSender {

    private static final Logger log = LoggerFactory.getLogger(TwilioVerificationCodeSender.class);

    private static final String SENDER_NAME = "twilio";
    private static final String VERIFICATION_URL = "https://verify.twilio.com/v2/Services/{serviceSid}/Verifications";
    private static final String VERIFICATION_CHECK_URL =
            "https://verify.twilio.com/v2/Services/{serviceSid}/VerificationCheck";

    private final RestClient restClient;
    private final TwilioProperties properties;

    public TwilioVerificationCodeSender(RestClient restClient, TwilioProperties properties) {

        this.restClient = restClient;
        this.properties = properties;
    }

    @Override
    public String getName() {
        return SENDER_NAME;
    }

    @Override
    public AttemptData sendVerificationCode(String e164, ByteString sessionId, ByteString attemptId)
            throws VerificationCodeDeliveryException {

        final MultiValueMap<String, String> form = new LinkedMultiValueMap<>();

        form.add("To", e164);
        form.add("Channel", "sms");

        final TwilioVerificationResponse response;

        try {
            response = restClient
                    .post()
                    .uri(VERIFICATION_URL, properties.serviceSid())
                    .headers(headers -> headers.setBasicAuth(properties.accountSid(), properties.authToken()))
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(TwilioVerificationResponse.class);

        } catch (HttpClientErrorException ex) {
            log.error(
                    "Twilio verification failed with HTTP status {}",
                    ex.getStatusCode().value());

            throw mapClientError(ex);

        } catch (RestClientException ex) {
            log.error("Twilio request failed: {}", ex.getClass().getSimpleName());

            throw new SendOutcomeUnknownException("Unable to determine Twilio delivery outcome", ex);
        }

        if (response == null || StringUtils.isBlank(response.sid()) || !"pending".equals(response.status())) {

            throw new SendOutcomeUnknownException("Unexpected Twilio verification response");
        }

        return new AttemptData(ByteString.EMPTY, response.sid(), properties.ttl());
    }

    @Override
    public boolean checkVerificationCode(
            ByteString sessionId,
            RegistrationAttempt attempt,
            String verificationCode) throws CodeUnavailableException {

        if (StringUtils.isBlank(attempt.getRemoteId())) {
            throw new IllegalStateException(
                    "Missing Twilio verification SID");
        }

        final MultiValueMap<String, String> form =
                new LinkedMultiValueMap<>();

        form.add("VerificationSid", attempt.getRemoteId());
        form.add("Code", verificationCode);

        final TwilioVerificationResponse response;

        try {
            response = restClient.post()
                    .uri(VERIFICATION_CHECK_URL, properties.serviceSid())
                    .headers(headers -> headers.setBasicAuth(
                            properties.accountSid(),
                            properties.authToken()))
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(TwilioVerificationResponse.class);

        } catch (HttpClientErrorException ex) {

            if (ex.getStatusCode().value() == 408) {
                throw new VerificationOutcomeUnknownException("Twilio verification timed out", ex);
            }
            if (ex.getStatusCode().value() == 404 || isCheckLimitReached(ex)) {
                throw new CodeUnavailableException();
            }
            throw new VerificationProviderException("Twilio rejected the verification request", ex);

        } catch (RestClientException ex) {

            throw new VerificationOutcomeUnknownException(
                    "Unable to determine verification outcome", ex);
        }

        if (response == null
                || StringUtils.isBlank(response.status())
                || !attempt.getRemoteId().equals(response.sid())) {

            throw new VerificationOutcomeUnknownException(
                    "Unexpected Twilio verification response");
        }

        return switch (response.status()) {
            case "approved" -> true;
            case "pending" -> false;
            case "expired", "max_attempts_reached", "canceled", "deleted", "failed" ->
                    throw new CodeUnavailableException();
            default -> throw new VerificationOutcomeUnknownException("Unknown Twilio verification status");
        };
    }

    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
    private record TwilioError(int code) {}

    private static boolean isCheckLimitReached(HttpClientErrorException ex) {
        try {
            final TwilioError error = ex.getResponseBodyAs(TwilioError.class);
            return error != null && error.code() == 60202;
        } catch (RestClientException | IllegalStateException ignored) {
            // An unreadable provider error must never be treated as an incorrect OTP.
            return false;
        }
    }

    private VerificationCodeDeliveryException mapClientError(HttpClientErrorException ex) {

        return switch (ex.getStatusCode().value()) {
            case 401, 403, 404 -> new VerificationCodeDeliveryException(FailureReason.UNAVAILABLE, false, ex);

            case 429 -> new VerificationCodeDeliveryException(FailureReason.UNAVAILABLE, true, ex);

            case 408 -> throw new SendOutcomeUnknownException("Twilio verification request timed out", ex);

            default -> new VerificationCodeDeliveryException(FailureReason.REJECTED, false, ex);
        };
    }
}
