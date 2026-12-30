package com.chatme.registration.sender.twilio;

import org.apache.commons.lang3.StringUtils;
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
import com.chatme.registration.session.FailureReason;
import com.google.protobuf.ByteString;

public class TwilioVerificationCodeSender implements VerificationCodeSender {

    private static final String SENDER_NAME = "twilio";

    private static final String VERIFICATION_URL =
            "https://verify.twilio.com/v2/Services/{serviceSid}/Verifications";

    private final RestClient restClient;
    private final TwilioProperties properties;

    public TwilioVerificationCodeSender(
            RestClient restClient,
            TwilioProperties properties) {

        this.restClient = restClient;
        this.properties = properties;
    }

    @Override
    public String getName() {
        return SENDER_NAME;
    }

    @Override
    public AttemptData sendVerificationCode(
            String e164,
            ByteString sessionId,
            ByteString attemptId)
            throws VerificationCodeDeliveryException {

        final MultiValueMap<String, String> form =
                new LinkedMultiValueMap<>();

        form.add("To", e164);
        form.add("Channel", "sms");

        final TwilioVerificationResponse response;

        try {
            response = restClient.post()
                    .uri(VERIFICATION_URL, properties.serviceSid())
                    .headers(headers -> headers.setBasicAuth(
                            properties.accountSid(),
                            properties.authToken()))
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(TwilioVerificationResponse.class);

        } catch (HttpClientErrorException ex) {
            throw mapClientError(ex);

        } catch (RestClientException ex) {
            throw new SendOutcomeUnknownException(
                    "Unable to determine Twilio delivery outcome",
                    ex);
        }

        if (response == null
                || StringUtils.isBlank(response.sid())
                || !"pending".equals(response.status())) {

            throw new SendOutcomeUnknownException(
                    "Unexpected Twilio verification response");
        }

        return new AttemptData(
                ByteString.EMPTY,
                response.sid(),
                properties.ttl());
    }

    private VerificationCodeDeliveryException mapClientError(
            HttpClientErrorException ex) {

        return switch (ex.getStatusCode().value()) {

            case 401, 403, 404 ->
                new VerificationCodeDeliveryException(
                        FailureReason.UNAVAILABLE,
                        false,
                        ex);

            case 429 ->
                new VerificationCodeDeliveryException(
                        FailureReason.UNAVAILABLE,
                        true,
                        ex);

            case 408 ->
                throw new SendOutcomeUnknownException(
                        "Twilio verification request timed out",
                        ex);

            default ->
                new VerificationCodeDeliveryException(
                        FailureReason.REJECTED,
                        false,
                        ex);
        };
    }
}