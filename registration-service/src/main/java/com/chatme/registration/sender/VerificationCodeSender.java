package com.chatme.registration.sender;

import com.google.protobuf.ByteString;

public interface VerificationCodeSender {

    String getName();

    AttemptData sendVerificationCode(
            String e164,
            ByteString sessionId,
            ByteString attemptId)
            throws VerificationCodeDeliveryException;
}