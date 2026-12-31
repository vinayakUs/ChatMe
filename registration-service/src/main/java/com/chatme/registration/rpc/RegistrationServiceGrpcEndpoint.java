package com.chatme.registration.rpc;

import com.chatme.registration.ratelimit.RateLimitExceededException;
import com.chatme.registration.rpc.CreateRegistrationSessionError.ErrorType;
import com.chatme.registration.sender.SenderRejectedRequestException;
import com.chatme.registration.sender.VerificationProviderException;
import com.chatme.registration.service.RegistrationService;
import com.chatme.registration.session.AttemptExpiredException;
import com.chatme.registration.session.NoVerificationCodeSentException;
import com.chatme.registration.session.RegistrationSession;
import com.chatme.registration.session.SessionAlreadyVerifiedException;
import com.chatme.registration.session.SessionExpiredException;
import com.chatme.registration.session.SessionMetadata;
import com.chatme.registration.session.SessionNotFoundException;
import com.google.i18n.phonenumbers.NumberParseException;
import com.google.i18n.phonenumbers.PhoneNumberUtil;
import com.google.i18n.phonenumbers.Phonenumber;
import com.mongodb.MongoSocketException;
import com.mongodb.MongoTimeoutException;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import java.io.UncheckedIOException;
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

        log.debug("Received registration session creation request");

        try {
            if (StringUtils.isBlank(request.getRateLimitCollationKey())) {
                log.debug("Registration session creation rejected: missing rate limit collation key");

                responseObserver.onError(Status.INVALID_ARGUMENT
                        .withDescription("Rate limit collation key is required")
                        .asRuntimeException());
                return;
            }

            final Phonenumber.PhoneNumber phoneNumber = PHONE_UTILS.parse(request.getE164(), null);

            if (!PHONE_UTILS.isValidNumber(phoneNumber)) {
                throw new NumberParseException(
                        NumberParseException.ErrorType.NOT_A_NUMBER,
                        "Invalid phone number");
            }

            final RegistrationSession session = registrationService.createRegistrationSession(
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

            log.debug("Registration session created successfully");

        } catch (final NumberParseException e) {

            log.debug("Registration session creation rejected: invalid phone number, type={}",
                    e.getErrorType());

            responseObserver.onNext(CreateRegistrationSessionResponse.newBuilder()
                    .setError(CreateRegistrationSessionError.newBuilder()
                            .setError(ErrorType.INVALID_PHONE_NUMBER)
                            .setMayRetry(false)
                            .build())
                    .build());
            responseObserver.onCompleted();

        } catch (final RateLimitExceededException e) {

            final Optional<Duration> retryAfter = e.getRetryAfter();

            log.debug("Registration session creation rate limited: mayRetry={}, retryAfter={}",
                    retryAfter.isPresent(),
                    retryAfter.orElse(null));

            final CreateRegistrationSessionError.Builder errorBuilder = CreateRegistrationSessionError.newBuilder()
                    .setError(ErrorType.RATE_LIMITED)
                    .setMayRetry(retryAfter.isPresent());

            retryAfter.ifPresent(duration -> errorBuilder
                    .setRetryAfterSeconds(Math.ceilDiv(duration.toMillis(), 1000L)));

            responseObserver.onNext(CreateRegistrationSessionResponse.newBuilder()
                    .setError(errorBuilder.build())
                    .build());
            responseObserver.onCompleted();

        } catch (final RedisConnectionFailureException | MongoTimeoutException | MongoSocketException e) {

            log.error("Registration session creation failed: dependency unavailable", e);

            responseObserver.onError(Status.UNAVAILABLE
                    .withDescription("Registration service temporarily unavailable")
                    .asRuntimeException());

        } catch (final Exception e) {

            log.error("Unexpected error while creating registration session", e);

            responseObserver.onError(Status.INTERNAL
                    .withDescription("Failed to create registration session")
                    .asRuntimeException());

        }

    }

    @Override
    public void getRegistrationSession(
            GetRegistrationSessionRequest request,
            StreamObserver<GetRegistrationSessionResponse> responseObserver) {

        log.debug("Received registration session retrieval request");

        try {
            if (request.getSessionId().size() != 16) {
                log.debug("Registration session retrieval rejected: invalid session ID length");

                responseObserver.onError(Status.INVALID_ARGUMENT
                        .withDescription("Invalid session ID")
                        .asRuntimeException());
                return;
            }

            final Optional<RegistrationSession> session = registrationService
                    .getRegistrationSession(request.getSessionId());

            if (session.isEmpty()) {
                log.debug("Registration session retrieval failed: session not found");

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

            log.debug("Registration session retrieved successfully");

        } catch (final SessionExpiredException e) {

            log.debug("Registration session retrieval failed: session expired");

            responseObserver.onNext(GetRegistrationSessionResponse.newBuilder()
                    .setError(GetRegistrationSessionError.newBuilder()
                            .setError(GetRegistrationSessionError.ErrorType.SESSION_NOT_FOUND)
                            .build())
                    .build());
            responseObserver.onCompleted();

        } catch (final RedisConnectionFailureException | MongoTimeoutException | MongoSocketException e) {

            log.error("Registration session retrieval failed: dependency unavailable", e);

            responseObserver.onError(Status.UNAVAILABLE
                    .withDescription("Registration service temporarily unavailable")
                    .asRuntimeException());

        } catch (final Exception e) {

            log.error("Unexpected error while retrieving registration session", e);

            responseObserver.onError(Status.INTERNAL
                    .withDescription("Failed to retrieve registration session")
                    .asRuntimeException());

        }

    }

    @Override
    public void sendVerificationCode(
            SendVerificationCodeRequest request, StreamObserver<SendVerificationCodeResponse> responseObserver) {
        log.debug("Received send verification code request");
        if (request.getSessionId().size() != 16) {

            responseObserver.onError(Status.INVALID_ARGUMENT
                    .withDescription("Invalid session ID")
                    .asRuntimeException());

            return;
        }
        final SendVerificationCodeResponse.Builder response = SendVerificationCodeResponse.newBuilder();

        try {

            RegistrationSession session = registrationService.sendVerificationCode(request.getSessionId());
            response.setResponse(
                    registrationService.buildSessionMetadata(session));

        } catch (SessionAlreadyVerifiedException e) {

            response.setError(SendVerificationCodeError.newBuilder()
                    .setError(SendVerificationCodeError.ErrorType.SESSION_ALREADY_VERIFIED)
                    .setMayRetry(false));

        } catch (SessionNotFoundException | SessionExpiredException e) {

            response.setError(SendVerificationCodeError.newBuilder()
                    .setError(SendVerificationCodeError.ErrorType.SESSION_NOT_FOUND)
                    .setMayRetry(false));

        } catch (RateLimitExceededException e) {

            final Optional<Duration> retryAfter = e.getRetryAfter();

            final SendVerificationCodeError.Builder error = SendVerificationCodeError.newBuilder()
                    .setError(SendVerificationCodeError.ErrorType.RATE_LIMITED)
                    .setMayRetry(retryAfter.isPresent());

            retryAfter.ifPresent(duration -> error.setRetryAfterSeconds(Math.ceilDiv(duration.toMillis(), 1000L)));

            response.setError(error);

        } catch (final SenderRejectedRequestException e) {
            log.debug("Verification code request rejected by sender");

            response.setError(SendVerificationCodeError.newBuilder()
                    .setError(SendVerificationCodeError.ErrorType.SENDER_REJECTED)
                    .setMayRetry(false));

        } catch (RedisConnectionFailureException | MongoTimeoutException | MongoSocketException e) {

            log.error("Registration dependency unavailable", e);

            responseObserver.onError(Status.UNAVAILABLE
                    .withDescription("Registration service temporarily unavailable")
                    .asRuntimeException());

            return;

        } catch (Exception e) {

            log.error("Unexpected error while sending verification code", e);

            responseObserver.onError(Status.INTERNAL
                    .withDescription("Failed to send verification code")
                    .asRuntimeException());

            return;
        }
        responseObserver.onNext(response.build());
        responseObserver.onCompleted();

    }

    @Override
    public void checkVerificationCode(
            CheckVerificationCodeRequest request,
            StreamObserver<CheckVerificationCodeResponse> responseObserver) {

        if (request.getSessionId().size() != 16) {
            responseObserver.onError(Status.INVALID_ARGUMENT
                    .withDescription("Invalid session ID")
                    .asRuntimeException());
            return;
        }

        if (!VERIFICATION_CODE_PATTERN.matcher(request.getVerificationCode()).matches()) {
            responseObserver.onError(Status.INVALID_ARGUMENT
                    .withDescription("Verification code must contain six digits")
                    .asRuntimeException());
            return;
        }

        final CheckVerificationCodeResponse.Builder response = CheckVerificationCodeResponse.newBuilder();

        try {
            RegistrationSession session;

            try {
                session = registrationService.checkVerificationCode(
                        request.getSessionId(),
                        request.getVerificationCode());

            } catch (NoVerificationCodeSentException e) {

                session = e.getRegistrationSession();

                response.getErrorBuilder()
                        .setError(CheckVerificationCodeError.ErrorType.CODE_NOT_REQUESTED);

            } catch (RateLimitExceededException e) {

                session = e.getRegistrationSession()
                        .orElseThrow(() -> new IllegalStateException(
                                "Rate limit exception missing session"));

                final Optional<Duration> retryAfter = e.getRetryAfter();

                final CheckVerificationCodeError.Builder error = response.getErrorBuilder()
                        .setError(CheckVerificationCodeError.ErrorType.RATE_LIMITED)
                        .setMayRetry(retryAfter.isPresent());

                retryAfter.ifPresent(delay -> error.setRetryAfterSeconds(
                        delay.getSeconds() + (delay.getNano() == 0 ? 0 : 1)));
            }

            response.setResponse(
                    registrationService.buildSessionMetadata(session));

        } catch (AttemptExpiredException e) {

            response.getErrorBuilder()
                    .setError(CheckVerificationCodeError.ErrorType.CODE_EXPIRED);

        } catch (SessionNotFoundException | SessionExpiredException e) {

            response.clear()
                    .getErrorBuilder()
                    .setError(CheckVerificationCodeError.ErrorType.SESSION_NOT_FOUND);

        } catch (UncheckedIOException e) {

            responseObserver.onError(Status.UNKNOWN
                    .withDescription("Verification outcome unknown")
                    .asRuntimeException());

            return;

        } catch (VerificationProviderException | RedisConnectionFailureException
                | MongoTimeoutException | MongoSocketException e) {

            responseObserver.onError(Status.UNAVAILABLE
                    .withDescription("Verification service temporarily unavailable")
                    .asRuntimeException());

            return;

        } catch (Exception e) {

            log.error("Verification check failed: {}", e.getClass().getSimpleName());

            responseObserver.onError(Status.INTERNAL
                    .withDescription("Failed to check verification code")
                    .asRuntimeException());

            return;
        }

        responseObserver.onNext(response.build());
        responseObserver.onCompleted();
    }

}
