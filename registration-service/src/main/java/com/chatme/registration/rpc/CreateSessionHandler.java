package com.chatme.registration.rpc;

import com.chatme.registration.ratelimit.RateLimitExceededException;
import com.chatme.registration.service.RegistrationService;
import com.chatme.registration.session.SessionExpiredException;
import com.chatme.registration.session.SessionMetadata;
import com.google.i18n.phonenumbers.NumberParseException;
import com.google.i18n.phonenumbers.PhoneNumberUtil;
import io.grpc.Status;
import org.apache.commons.lang3.StringUtils;

final class CreateSessionHandler {
    private static final PhoneNumberUtil PHONES = PhoneNumberUtil.getInstance();

    private CreateSessionHandler() {}

    // Both API versions perform exactly one validation, rate-limit check and insert.
    static RegistrationSessionResponse create(RegistrationService service, CreateRegistrationSessionRequest request)
            throws NumberParseException, RateLimitExceededException, SessionExpiredException {
        if (StringUtils.isBlank(request.getRateLimitCollationKey())) {
            throw Status.INVALID_ARGUMENT.withDescription("Rate limit collation key is required").asRuntimeException();
        }
        var number = PHONES.parse(request.getE164(), null);
        if (!PHONES.isValidNumber(number)) {
            throw new NumberParseException(NumberParseException.ErrorType.NOT_A_NUMBER, "Invalid phone number");
        }
        var metadata = SessionMetadata.newBuilder()
                .setAccountExistsWithE164(request.getAccountExists())
                .setMnc(request.getMnc())
                .setMcc(request.getMcc())
                .build();
        var session = service.createRegistrationSession(number, request.getRateLimitCollationKey(), metadata);
        return service.buildSessionMetadata(session);
    }
}
