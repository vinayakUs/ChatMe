package com.chatme.registration.sender;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import com.chatme.registration.sender.twilio.TwilioProperties;
import com.chatme.registration.sender.twilio.TwilioVerificationCodeSender;
import com.chatme.registration.session.CodeUnavailableException;
import com.chatme.registration.session.RegistrationAttempt;
import com.google.protobuf.ByteString;
import java.time.Clock;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class VerificationSenderTest {
    private static final String URL = "https://verify.twilio.com/v2/Services/VA-test/VerificationCheck";
    private final RestClient.Builder client = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(client).build();
    private final TwilioVerificationCodeSender sender = new TwilioVerificationCodeSender(client.build(),
            new TwilioProperties("test", "test", "VA-test", Duration.ofMinutes(3)));
    private final RegistrationAttempt attempt = RegistrationAttempt.newBuilder().setRemoteId("VE-test").build();

    @Test
    void twilioReturnsBooleanForCompletedChecks() throws Exception {
        server.expect(requestTo(URL)).andRespond(withSuccess(
                "{\"sid\":\"VE-test\",\"status\":\"pending\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(URL)).andRespond(withSuccess(
                "{\"sid\":\"VE-test\",\"status\":\"approved\"}", MediaType.APPLICATION_JSON));
        assertFalse(sender.checkVerificationCode(ByteString.EMPTY, attempt, "012345"));
        assertTrue(sender.checkVerificationCode(ByteString.EMPTY, attempt, "123456"));
        server.verify();
    }

    @Test
    void missingOrExhaustedVerificationIsNotAWrongGuess() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                .contentType(MediaType.APPLICATION_JSON).body("{\"code\":60202}"));
        for (int i = 0; i < 2; i++) {
            assertThrows(CodeUnavailableException.class,
                    () -> sender.checkVerificationCode(ByteString.EMPTY, attempt, "012345"));
        }
        server.verify();
    }

    @Test
    void unrelatedApprovalIsNeverAccepted() {
        server.expect(requestTo(URL)).andRespond(withSuccess(
                "{\"sid\":\"VE-other\",\"status\":\"approved\"}", MediaType.APPLICATION_JSON));
        assertThrows(VerificationOutcomeUnknownException.class,
                () -> sender.checkVerificationCode(ByteString.EMPTY, attempt, "123456"));
        server.verify();
    }

    @Test
    void localCheckBindsCodeToSession() throws Exception {
        var local = new LocalVerificationCodeSender(Clock.systemUTC(), Duration.ofMinutes(3));
        var id = ByteString.copyFromUtf8("session");
        var attemptId = ByteString.copyFromUtf8("attempt");
        var data = local.sendVerificationCode("+14155552671", id, attemptId);
        var sent = RegistrationAttempt.newBuilder()
                .setAttemptId(attemptId).setSenderData(data.senderData()).build();
        String code = local.takeCode(id).orElseThrow();
        assertTrue(local.checkVerificationCode(id, sent, code));
        assertFalse(local.checkVerificationCode(ByteString.copyFromUtf8("other"), sent, code));
    }
}
