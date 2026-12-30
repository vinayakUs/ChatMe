package com.chatme.registration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.chatme.registration.ratelimit.RateLimitExceededException;
import com.chatme.registration.rpc.CreateRegistrationSessionRequest;
import com.chatme.registration.rpc.RegistrationSessionResponse;
import com.chatme.registration.rpc.RegistrationV2GrpcEndpoint;
import com.chatme.registration.rpc.v2.RegistrationError.ErrorType;
import com.chatme.registration.rpc.v2.RegistrationResponse;
import com.chatme.registration.service.RegistrationService;
import com.chatme.registration.session.RegistrationSession;
import com.google.protobuf.ByteString;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.RedisConnectionFailureException;

@SuppressWarnings("unchecked")
class CreateSessionV2Test {
    private final RegistrationService service = mock(RegistrationService.class);
    private final RegistrationV2GrpcEndpoint endpoint = new RegistrationV2GrpcEndpoint(service);
    private final CreateRegistrationSessionRequest request = CreateRegistrationSessionRequest.newBuilder()
            .setE164("+14155552671").setRateLimitCollationKey("device").setMcc("310").build();

    private RegistrationResponse create(CreateRegistrationSessionRequest input) {
        StreamObserver<RegistrationResponse> observer = mock(StreamObserver.class);
        endpoint.createRegistrationSession(input, observer);
        var response = ArgumentCaptor.forClass(RegistrationResponse.class);
        verify(observer).onNext(response.capture());
        verify(observer).onCompleted();
        verifyNoMoreInteractions(observer);
        return response.getValue();
    }

    @Test
    void preservesActionPresenceAndMetadata() throws Exception {
        var session = RegistrationSession.getDefaultInstance();
        when(service.createRegistrationSession(any(), eq("device"), argThat(m -> m.getMcc().equals("310"))))
                .thenReturn(session);
        when(service.buildSessionMetadata(session)).thenReturn(RegistrationSessionResponse.newBuilder()
                .setSessionId(ByteString.copyFrom(new byte[16])).setPhoneNo(request.getE164())
                .setExpiresInSeconds(600).setNextSmsSeconds(0).build());
        var result = create(request);
        assertFalse(result.hasError());
        assertEquals(request.getE164(), result.getSession().getPhoneNo());
        assertEquals(16, result.getSession().getSessionId().size());
        assertEquals(600, result.getSession().getExpiresInSeconds());
        assertTrue(result.getSession().hasNextSmsSeconds());
        assertEquals(0, result.getSession().getNextSmsSeconds());
        assertFalse(result.getSession().hasNextCodeCheckSeconds());
    }

    @Test
    void invalidPhoneIsABusinessError() {
        var result = create(request.toBuilder().setE164("invalid").build());
        assertFalse(result.hasSession());
        assertEquals(ErrorType.INVALID_PHONE_NUMBER, result.getError().getType());
        verifyNoInteractions(service);
    }

    @Test
    void retryDelayIsOptionalAndRoundedUp() throws Exception {
        when(service.createRegistrationSession(any(), anyString(), any()))
                .thenThrow(new RateLimitExceededException(null),
                        new RateLimitExceededException(Duration.ofMillis(1001)));
        var error = create(request).getError();
        assertEquals(ErrorType.RATE_LIMITED, error.getType());
        assertFalse(error.hasRetryAfterSeconds());
        assertEquals(2, create(request).getError().getRetryAfterSeconds());
    }

    @Test
    void blankKeyAndOutageAreGrpcErrors() throws Exception {
        assertStatus(request.toBuilder().setRateLimitCollationKey(" ").build(), Status.Code.INVALID_ARGUMENT);
        verifyNoInteractions(service);
        when(service.createRegistrationSession(any(), anyString(), any()))
                .thenThrow(new RedisConnectionFailureException("unavailable"));
        assertStatus(request, Status.Code.UNAVAILABLE);
    }

    private void assertStatus(CreateRegistrationSessionRequest input, Status.Code code) {
        StreamObserver<RegistrationResponse> observer = mock(StreamObserver.class);
        endpoint.createRegistrationSession(input, observer);
        verify(observer).onError(argThat(e -> Status.fromThrowable(e).getCode() == code));
        verifyNoMoreInteractions(observer);
    }
}
