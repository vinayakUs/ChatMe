package com.chatme.registration.rpc;

import java.time.Duration;
import java.util.Optional;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.chatme.registration.ratelimit.RateLimitExceededException;
import com.chatme.registration.rpc.CreateRegistrationSessionError.ErrorType;
import com.chatme.registration.service.RegistrationService;
import com.chatme.registration.session.RegistrationSession;
import com.chatme.registration.session.SessionExpiredException;
import com.chatme.registration.session.SessionMetadata;
import com.google.i18n.phonenumbers.NumberParseException;
import com.google.i18n.phonenumbers.PhoneNumberUtil;
import com.google.i18n.phonenumbers.Phonenumber;
import com.mongodb.MongoSocketException;
import com.mongodb.MongoTimeoutException;

import io.grpc.Status;
import io.grpc.stub.StreamObserver;

@Service
public class RegistrationServiceGrpcEndpoint extends RegistrationServiceGrpc.RegistrationServiceImplBase {
    private static final Logger log = LoggerFactory.getLogger(RegistrationServiceGrpcEndpoint.class);

    private final RegistrationService registrationService;
    private static final PhoneNumberUtil PHONE_UTILS = PhoneNumberUtil.getInstance();

    public RegistrationServiceGrpcEndpoint(RegistrationService registrationService) {
        this.registrationService = registrationService;
    }

    @Override
    public void createRegistrationSession(
            CreateRegistrationSessionRequest request,
            StreamObserver<CreateRegistrationSessionResponse> responseObserver) {

        try {
            if (StringUtils.isBlank(request.getRateLimitCollationKey())) {
                responseObserver.onError(Status.INVALID_ARGUMENT
                        .withDescription("Rate limit collation key is required")
                        .asRuntimeException());
                return;
            }

            final Phonenumber.PhoneNumber phoneNumber = PHONE_UTILS.parse(request.getE164(), null);

            if (!PHONE_UTILS.isValidNumber(phoneNumber)) {
                handleInvalidPhoneNumber(responseObserver);
                return;
            }

            RegistrationSession session = registrationService.createRegistrationSession(
                    phoneNumber,
                    request.getRateLimitCollationKey(),
                    SessionMetadata.newBuilder()
                            .setAccountExistsWithE164(request.getAccountExists())
                            .setMnc(request.getMnc())
                            .setMcc(request.getMcc())
                            .build());

            responseObserver.onNext(CreateRegistrationSessionResponse.newBuilder()
                    .setResponse(registrationService.buildSessionMetadata(session))
                    .build());
            responseObserver.onCompleted();

        } catch (NumberParseException e) {
            handleInvalidPhoneNumber(responseObserver);
            return;
        } catch (RateLimitExceededException ex) {
            var error = CreateRegistrationSessionError.newBuilder()
                    .setError(ErrorType.RATE_LIMITED)
                    .setMayRetry(true);

            ex.getRetryAfter()
                    .ifPresent(duration -> error.setRetryAfterSeconds(Math.ceilDiv(duration.toMillis(), 1000L)));

            responseObserver.onNext(CreateRegistrationSessionResponse.newBuilder()
                    .setError(error.build())
                    .build());
            responseObserver.onCompleted();

        } catch (MongoTimeoutException | MongoSocketException e) {
            log.error("MongoDB unavailable", e);
            responseObserver.onError(Status.UNAVAILABLE
                    .withDescription("Registration service temporarily unavailable")
                    .asRuntimeException());
        } catch (Exception e) {
            log.error("Failed to create registration session", e);
            responseObserver.onError(Status.INTERNAL
                    .withDescription("Failed to create registration session")
                    .asRuntimeException());
        }
    }

    @Override
    public void getRegistrationSession(
            GetRegistrationSessionRequest request, StreamObserver<GetRegistrationSessionResponse> responseObserver) {
        try {
            if (request.getSessionId().size() != 16) {
                responseObserver.onError(Status.INVALID_ARGUMENT
                        .withDescription("Invalid session ID")
                        .asRuntimeException());
                return;
            }

            final Optional<RegistrationSession> session =
                    registrationService.getRegistrationSession(request.getSessionId());

            if (session.isEmpty()) {
                responseObserver.onNext(GetRegistrationSessionResponse.newBuilder()
                        .setError(GetRegistrationSessionError.newBuilder()
                                .setError(GetRegistrationSessionError.ErrorType.SESSION_NOT_FOUND)
                                .build())
                        .build());

                responseObserver.onCompleted();
                return;
            }

            responseObserver.onNext(GetRegistrationSessionResponse.newBuilder()
                    .setResponse(registrationService.buildSessionMetadata(session.get()))
                    .build());

            responseObserver.onCompleted();

        } catch (MongoTimeoutException | MongoSocketException e) {
            log.error("MongoDB unavailable", e);

            responseObserver.onError(Status.UNAVAILABLE
                    .withDescription("Registration service temporarily unavailable")
                    .asRuntimeException());

        } 
        catch(SessionExpiredException ex){
                    responseObserver.onNext(
            GetRegistrationSessionResponse.newBuilder()
                    .setError(GetRegistrationSessionError.newBuilder()
                            .setError(GetRegistrationSessionError
                                    .ErrorType.SESSION_NOT_FOUND))
                    .build());

    responseObserver.onCompleted();

        }
        catch (Exception e) {
            log.error("Failed to retrieve registration session", e);

            responseObserver.onError(Status.INTERNAL
                    .withDescription("Failed to retrieve registration session")
                    .asRuntimeException());
        }
    }

    private void handleInvalidPhoneNumber(StreamObserver<CreateRegistrationSessionResponse> responseObserver) {

        responseObserver.onNext(CreateRegistrationSessionResponse.newBuilder()
                .setError(CreateRegistrationSessionError.newBuilder()
                        .setError(ErrorType.INVALID_PHONE_NUMBER)
                        .setMayRetry(false)
                        .build())
                .build());

        responseObserver.onCompleted();
    }
}
