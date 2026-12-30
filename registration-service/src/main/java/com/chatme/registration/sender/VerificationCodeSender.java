package com.chatme.registration.sender;

import com.chatme.registration.session.RegistrationAttempt;
import com.google.protobuf.ByteString;

public interface VerificationCodeSender {

    String getName();

    AttemptData sendVerificationCode(
            String e164,
            ByteString sessionId,
            ByteString attemptId)
            throws VerificationCodeDeliveryException;

    VerificationResult checkVerificationCode(
            ByteString sessionId,
            RegistrationAttempt attempt,
            String verificationCode);

}