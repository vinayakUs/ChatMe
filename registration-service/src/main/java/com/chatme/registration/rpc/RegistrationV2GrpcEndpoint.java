package com.chatme.registration.rpc;

import com.chatme.registration.ratelimit.RateLimitExceededException;
import com.chatme.registration.rpc.v2.RegistrationError;
import com.chatme.registration.rpc.v2.RegistrationResponse;
import com.chatme.registration.rpc.v2.RegistrationSessionMetadata;
import com.chatme.registration.service.RegistrationService;
import com.google.i18n.phonenumbers.NumberParseException;
import com.mongodb.MongoSocketException;
import com.mongodb.MongoTimeoutException;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.stereotype.Service;

@Service
public class RegistrationV2GrpcEndpoint
        extends com.chatme.registration.rpc.v2.RegistrationServiceGrpc.RegistrationServiceImplBase {
    private static final Logger log = LoggerFactory.getLogger(RegistrationV2GrpcEndpoint.class);
    private final RegistrationService service;

    public RegistrationV2GrpcEndpoint(RegistrationService service) {
        this.service = service;
    }

    @Override
    public void createRegistrationSession(
            CreateRegistrationSessionRequest request, StreamObserver<RegistrationResponse> observer) {
        var response = RegistrationResponse.newBuilder();
        try {
            response.setSession(metadata(CreateSessionHandler.create(service, request)));
        } catch (NumberParseException e) {
            response.setError(RegistrationError.newBuilder().setType(RegistrationError.ErrorType.INVALID_PHONE_NUMBER));
        } catch (RateLimitExceededException e) {
            var error = RegistrationError.newBuilder().setType(RegistrationError.ErrorType.RATE_LIMITED);
            e.getRetryAfter().ifPresent(delay ->
                    error.setRetryAfterSeconds(RateLimitExceededException.retrySeconds(delay)));
            response.setError(error);
        } catch (StatusRuntimeException e) {
            observer.onError(e);
            return;
        } catch (RedisConnectionFailureException | MongoTimeoutException | MongoSocketException e) {
            observer.onError(Status.UNAVAILABLE.withDescription("Registration service unavailable").asRuntimeException());
            return;
        } catch (Exception e) {
            log.error("Session creation failed: {}", e.getClass().getSimpleName());
            observer.onError(Status.INTERNAL.withDescription("Failed to create registration session").asRuntimeException());
            return;
        }
        observer.onNext(response.build());
        observer.onCompleted();
    }

    private static RegistrationSessionMetadata metadata(RegistrationSessionResponse session) {
        var result = RegistrationSessionMetadata.newBuilder()
                .setSessionId(session.getSessionId())
                .setPhoneNo(session.getPhoneNo())
                .setVerified(session.getVerified())
                .setExpiresInSeconds(session.getExpiresInSeconds());
        if (session.hasNextSmsSeconds()) {
            result.setNextSmsSeconds(session.getNextSmsSeconds());
        }
        if (session.hasNextCodeCheckSeconds()) {
            result.setNextCodeCheckSeconds(session.getNextCodeCheckSeconds());
        }
        return result.build();
    }
}
