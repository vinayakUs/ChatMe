package com.chatme.registration.rpc;

import com.chatme.registration.ratelimit.RateLimitExceededException;
import com.chatme.registration.rpc.CreateRegistrationSessionError.ErrorType;
import com.chatme.registration.sender.SendOutcomeUnknownException;
import com.chatme.registration.sender.VerificationCodeDeliveryException;
import com.chatme.registration.sender.VerificationOutcomeUnknownException;
import com.chatme.registration.sender.VerificationProviderException;
import com.chatme.registration.service.RegistrationService;
import com.chatme.registration.session.RegistrationSession;
import com.chatme.registration.session.SessionAlreadyVerifiedException;
import com.chatme.registration.session.SessionExpiredException;
import com.chatme.registration.session.SessionMetadata;
import com.chatme.registration.session.SessionNotFoundException;
import com.chatme.registration.session.VerificationCheckException;
import com.google.i18n.phonenumbers.NumberParseException;
import com.google.i18n.phonenumbers.PhoneNumberUtil;
import com.google.i18n.phonenumbers.Phonenumber;
import com.mongodb.MongoSocketException;
import com.mongodb.MongoTimeoutException;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;

import java.time.Duration;
import java.util.Optional;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.stereotype.Service;

@Service
public class RegistrationServiceGrpcEndpoint extends RegistrationServiceGrpc.RegistrationServiceImplBase {

    private static final Logger log = LoggerFactory.getLogger(RegistrationServiceGrpcEndpoint.class);

    private final RegistrationService registrationService;

    private static final PhoneNumberUtil PHONE_UTILS = PhoneNumberUtil.getInstance();
    private static final Pattern VERIFICATION_CODE_PATTERN = Pattern.compile("[0-9]{6}");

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

        } catch (RedisConnectionFailureException | MongoTimeoutException | MongoSocketException e) {
            log.error("Registration dependency unavailable", e);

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

        } catch (RedisConnectionFailureException | MongoTimeoutException | MongoSocketException e) {
            log.error("Registration dependency unavailable", e);

            responseObserver.onError(Status.UNAVAILABLE
                    .withDescription("Registration service temporarily unavailable")
                    .asRuntimeException());

        } catch (SessionExpiredException ex) {
            responseObserver.onNext(GetRegistrationSessionResponse.newBuilder()
                    .setError(GetRegistrationSessionError.newBuilder()
                            .setError(GetRegistrationSessionError.ErrorType.SESSION_NOT_FOUND))
                    .build());

            responseObserver.onCompleted();

        } catch (Exception e) {
            log.error("Failed to retrieve registration session", e);

            responseObserver.onError(Status.INTERNAL
                    .withDescription("Failed to retrieve registration session")
                    .asRuntimeException());
        }
    }

    @Override
    public void sendVerificationCode(
            SendVerificationCodeRequest request, StreamObserver<SendVerificationCodeResponse> responseObserver) {
        try {
            if (request.getSessionId().size() != 16) {
                responseObserver.onError(Status.INVALID_ARGUMENT
                        .withDescription("Invalid session ID")
                        .asRuntimeException());

                return;
            }

            RegistrationSession session = registrationService.sendVerificationCode(request.getSessionId());
            responseObserver.onNext(SendVerificationCodeResponse.newBuilder()
                    .setResponse(registrationService.buildSessionMetadata(session))
                    .build());
            responseObserver.onCompleted();

            return;
        } catch (SessionNotFoundException | SessionExpiredException e) {

            final SendVerificationCodeError.Builder error = SendVerificationCodeError.newBuilder()
                    .setError(SendVerificationCodeError.ErrorType.SESSION_NOT_FOUND)
                    .setMayRetry(false);
            responseObserver.onNext(SendVerificationCodeResponse.newBuilder()
                    .setError(error.build())
                    .build());
            responseObserver.onCompleted();

        } catch (SessionAlreadyVerifiedException e) {

            final SendVerificationCodeError.Builder error = SendVerificationCodeError.newBuilder()
                    .setError(SendVerificationCodeError.ErrorType.ALREADY_VERIFIED)
                    .setMayRetry(false);
            responseObserver.onNext(SendVerificationCodeResponse.newBuilder()
                    .setError(error.build())
                    .build());
            responseObserver.onCompleted();

        } catch (RateLimitExceededException e) {

            final Optional<Duration> retryAfter = e.getRetryAfter();

            final SendVerificationCodeError.ErrorType errorType = retryAfter.isPresent()
                    ? SendVerificationCodeError.ErrorType.RATE_LIMITED
                    : SendVerificationCodeError.ErrorType.ATTEMPTS_EXHAUSTED;

            final SendVerificationCodeError.Builder error =
                    SendVerificationCodeError.newBuilder().setError(errorType).setMayRetry(retryAfter.isPresent());
            retryAfter.ifPresent(duration -> error.setRetryAfterSeconds(Math.ceilDiv(duration.toMillis(), 1000L)));

            responseObserver.onNext(SendVerificationCodeResponse.newBuilder()
                    .setError(error.build())
                    .build());
            responseObserver.onCompleted();

        } catch (VerificationCodeDeliveryException e) {
            log.error(e.getMessage());

            responseObserver.onNext(SendVerificationCodeResponse.newBuilder()
                    .setError(SendVerificationCodeError.newBuilder()
                            .setError(SendVerificationCodeError.ErrorType.DELIVERY_FAILED)
                            .setMayRetry(e.isRetryable()))
                    .build());

            responseObserver.onCompleted();

        } catch (SendOutcomeUnknownException e) {

            log.warn("Verification code delivery outcome unknown");

            responseObserver.onError(Status.UNKNOWN
                    .withDescription("Verification code delivery outcome unknown")
                    .asRuntimeException());

        } catch (RedisConnectionFailureException | MongoTimeoutException | MongoSocketException e) {

            log.error("Registration dependency unavailable", e);

            responseObserver.onError(Status.UNAVAILABLE
                    .withDescription("Registration service temporarily unavailable")
                    .asRuntimeException());
        } catch (Exception e) {
            log.error("Failed to send verification code", e);

            responseObserver.onError(Status.INTERNAL
                    .withDescription("Failed to send verification code")
                    .asRuntimeException());
        }
    }

    @Override
    public void checkVerificationCode(
            CheckVerificationCodeRequest request, StreamObserver<CheckVerificationCodeResponse> responseObserver) {

        try {
            if (request.getSessionId().size() != 16) {

                responseObserver.onError(Status.INVALID_ARGUMENT
                        .withDescription("Invalid session ID")
                        .asRuntimeException());

                return;
            }

            if (!VERIFICATION_CODE_PATTERN
                    .matcher(request.getVerificationCode())
                    .matches()) {

                responseObserver.onError(Status.INVALID_ARGUMENT
                        .withDescription("Verification code must contain six digits")
                        .asRuntimeException());

                return;
            }

            final RegistrationSession session =
                    registrationService.checkVerificationCode(request.getSessionId(), request.getVerificationCode());

            responseObserver.onNext(CheckVerificationCodeResponse.newBuilder()
                    .setResponse(registrationService.buildSessionMetadata(session))
                    .build());

            responseObserver.onCompleted();

        } catch (SessionNotFoundException | SessionExpiredException e) {

            sendCheckError(
                    responseObserver, CheckVerificationCodeError.ErrorType.SESSION_NOT_FOUND, false, Optional.empty());

        } catch (VerificationCheckException e) {

            final CheckVerificationCodeError.ErrorType errorType =
                    switch (e.getReason()) {
                        case CODE_NOT_REQUESTED -> CheckVerificationCodeError.ErrorType.CODE_NOT_REQUESTED;

                        case INVALID_CODE -> CheckVerificationCodeError.ErrorType.INVALID_CODE;

                        case CODE_EXPIRED -> CheckVerificationCodeError.ErrorType.CODE_EXPIRED;

                        case ATTEMPTS_EXHAUSTED -> CheckVerificationCodeError.ErrorType.ATTEMPTS_EXHAUSTED;

                        case CODE_UNAVAILABLE -> CheckVerificationCodeError.ErrorType.CODE_UNAVAILABLE;
                    };

            sendCheckError(
                    responseObserver,
                    errorType,
                    e.getReason() == VerificationCheckException.Reason.INVALID_CODE,
                    Optional.empty());

        } catch (RateLimitExceededException e) {

            final Optional<Duration> retryAfter = e.getRetryAfter();

            final CheckVerificationCodeError.ErrorType errorType = retryAfter.isPresent()
                    ? CheckVerificationCodeError.ErrorType.RATE_LIMITED
                    : CheckVerificationCodeError.ErrorType.ATTEMPTS_EXHAUSTED;

            sendCheckError(responseObserver, errorType, retryAfter.isPresent(), retryAfter);

        } catch (VerificationOutcomeUnknownException e) {

            log.warn("Verification outcome unknown");

            responseObserver.onError(Status.UNKNOWN
                    .withDescription("Verification outcome unknown")
                    .asRuntimeException());

        } catch (VerificationProviderException
                | RedisConnectionFailureException
                | MongoTimeoutException
                | MongoSocketException e) {

            log.error("Verification dependency unavailable");

            responseObserver.onError(Status.UNAVAILABLE
                    .withDescription("Verification service temporarily unavailable")
                    .asRuntimeException());

        } catch (Exception e) {

            log.error("Failed to check verification code: {}", e.getClass().getSimpleName());

            responseObserver.onError(Status.INTERNAL
                    .withDescription("Failed to check verification code")
                    .asRuntimeException());
        }
    }

    private void sendCheckError(
            StreamObserver<CheckVerificationCodeResponse> responseObserver,
            CheckVerificationCodeError.ErrorType errorType,
            boolean mayRetry,
            Optional<Duration> retryAfter) {

        final CheckVerificationCodeError.Builder error =
                CheckVerificationCodeError.newBuilder().setError(errorType).setMayRetry(mayRetry);

        retryAfter.ifPresent(
                duration -> error.setRetryAfterSeconds(duration.getSeconds() + (duration.getNano() == 0 ? 0 : 1)));

        responseObserver.onNext(CheckVerificationCodeResponse.newBuilder()
                .setError(error.build())
                .build());

        responseObserver.onCompleted();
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
