package com.chatme.registration.rpc;

import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.chatme.registration.ratelimit.RateLimitExceededException;
import com.chatme.registration.rpc.CreateRegistrationSessionError.ErrorType;
import com.chatme.registration.service.RegistrationService;
import com.chatme.registration.session.SessionMetadata;
import com.google.i18n.phonenumbers.NumberParseException;
import com.google.i18n.phonenumbers.PhoneNumberUtil;
import com.google.i18n.phonenumbers.Phonenumber;

import io.grpc.Status;
import io.grpc.stub.StreamObserver;

@Service
public class RegistrationServiceGrpcEndpoint extends RegistrationServiceGrpc.RegistrationServiceImplBase {
    private static final Logger log = LoggerFactory.getLogger(RegistrationServiceGrpcEndpoint.class);

    private final RegistrationService registrationService;

    public RegistrationServiceGrpcEndpoint(RegistrationService registrationService) {
        this.registrationService = registrationService;
    }

    @Override
    public void createRegistrationSession(
            CreateRegistrationSessionRequest request,
            StreamObserver<CreateRegistrationSessionResponse> responseObserver) {

        try {
            final Phonenumber.PhoneNumber phoneNumber =
                    PhoneNumberUtil.getInstance().parse(request.getE164(), null);

            registrationService.createRegistrationSession(
                    phoneNumber,
                    request.getRateLimitCollationKey(),
                    SessionMetadata.newBuilder()
                            .setAccountExistsWithE164(request.getAccountExists())
                            .setMnc(request.getMnc())
                            .setMcc(request.getMcc())
                            .build());

            responseObserver.onNext(CreateRegistrationSessionResponse.newBuilder()
                    .setResponse(RegistrationSessionResponse.newBuilder().build())
                    .build());
            responseObserver.onCompleted();

        } catch (NumberParseException e) {
            responseObserver.onNext(CreateRegistrationSessionResponse.newBuilder()
                    .setError(CreateRegistrationSessionError.newBuilder()
                            .setError(ErrorType.INVALID_PHONE_NUMBER)
                            .setMayRetry(false)
                            .build())
                    .build());

            responseObserver.onCompleted();
        } catch (RateLimitExceededException ex) {
            var error = CreateRegistrationSessionError.newBuilder()
                    .setError(ErrorType.RATE_LIMITED)
                    .setMayRetry(true);

            ex.getRetryAfter().ifPresent(duaration -> error.setRetryAfterSeconds(duaration.toSeconds()));
            responseObserver.onNext(CreateRegistrationSessionResponse.newBuilder()
                    .setError(error.build())
                    .build());
            responseObserver.onCompleted();

        } catch (Exception e) {
            log.error("Failed to create registration session", e);
            responseObserver.onError(Status.INTERNAL
                    .withDescription("Failed to create registration session")
                    .asRuntimeException());
        }
    }
}
