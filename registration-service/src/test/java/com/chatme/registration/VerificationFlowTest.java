package com.chatme.registration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.chatme.registration.ratelimit.RateLimitStrategy;
import com.chatme.registration.ratelimit.config.FixedDelayConfig;
import com.chatme.registration.ratelimit.strategy.fixeddelay.CheckVerificationCodeSessionRateLimitStrategy;
import com.chatme.registration.rpc.CheckVerificationCodeError.ErrorType;
import com.chatme.registration.rpc.CheckVerificationCodeRequest;
import com.chatme.registration.rpc.CheckVerificationCodeResponse;
import com.chatme.registration.rpc.RegistrationServiceGrpcEndpoint;
import com.chatme.registration.sender.VerificationCodeSender;
import com.chatme.registration.service.RegistrationService;
import com.chatme.registration.session.RegistrationAttempt;
import com.chatme.registration.session.RegistrationSession;
import com.chatme.registration.session.SessionRepository;
import com.chatme.registration.session.VersionedSession;
import com.google.protobuf.ByteString;
import io.grpc.stub.StreamObserver;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

@SuppressWarnings("unchecked")
class VerificationFlowTest {
    private static final Instant NOW = Instant.ofEpochMilli(100_000);
    private static final ByteString ID = ByteString.copyFrom(new byte[16]);
    private final SessionRepository repository = mock(SessionRepository.class);
    private final VerificationCodeSender sender = mock(VerificationCodeSender.class);
    private final RegistrationAttempt attempt = RegistrationAttempt.newBuilder()
            .setSenderName("test").setExpirationEpochMillis(160_000).build();
    private final RegistrationSession.Builder session = RegistrationSession.newBuilder()
            .setId(ID).setE164("+14155552671").setExpirationEpochMillis(200_000)
            .addRegistrationAttempts(attempt);
    private RegistrationServiceGrpcEndpoint endpoint;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        var checks = new CheckVerificationCodeSessionRateLimitStrategy(clock,
                new FixedDelayConfig(Collections.nCopies(4, Duration.ofSeconds(1))));
        RateLimitStrategy<String> phone = mock(RateLimitStrategy.class);
        when(phone.getTimeOfNextAction(anyString())).thenReturn(Optional.of(NOW));
        when(sender.getName()).thenReturn("test");
        when(repository.getVersionedSession(ID))
                .thenAnswer(call -> Optional.of(new VersionedSession(session.build(), 1L)));
        when(repository.updateSession(any(), anyLong())).thenReturn(true);
        endpoint = new RegistrationServiceGrpcEndpoint(new RegistrationService(
                mock(RateLimitStrategy.class), phone, mock(RateLimitStrategy.class),
                phone, checks, repository, clock, Duration.ofMinutes(10), sender));
    }

    private CheckVerificationCodeResponse check() {
        StreamObserver<CheckVerificationCodeResponse> observer = mock(StreamObserver.class);
        endpoint.checkVerificationCode(CheckVerificationCodeRequest.newBuilder()
                .setSessionId(ID).setVerificationCode("012345").build(), observer);
        var result = ArgumentCaptor.forClass(CheckVerificationCodeResponse.class);
        verify(observer).onNext(result.capture());
        verify(observer).onCompleted();
        verify(observer, never()).onError(any());
        return result.getValue();
    }

    @Test
    void wrongCodeReturnsMetadataWithNextCheckDelay() {
        var result = check();
        assertTrue(result.hasResponse());
        assertFalse(result.getResponse().getVerified());
        assertEquals(1, result.getResponse().getNextCodeCheckSeconds());
        verify(repository).updateSession(argThat(s -> s.getVerificationCheckCount() == 1), eq(1L));
    }

    @Test
    void fifthWrongCodeLeavesNoFurtherChecksOrSends() {
        session.setVerificationCheckCount(4);
        var result = check();
        assertTrue(result.hasResponse());
        assertFalse(result.getResponse().hasNextCodeCheckSeconds());
        assertFalse(result.getResponse().getMayReqSms());
    }

    @Test
    void exhaustedBudgetIsNotRetryable() {
        session.setVerificationCheckCount(5);
        var error = check().getError();
        assertEquals(ErrorType.RATE_LIMITED, error.getError());
        assertFalse(error.getMayRetry());
        assertFalse(error.hasRetryAfterSeconds());
        verify(repository, never()).updateSession(any(), anyLong());
    }

    @Test
    void temporaryDelayHasRetryTime() {
        session.setVerificationCheckCount(1).setLastVerificationCheckEpochMillis(99_900);
        var error = check().getError();
        assertEquals(ErrorType.RATE_LIMITED, error.getError());
        assertTrue(error.getMayRetry());
        assertEquals(1, error.getRetryAfterSeconds());
    }

    @Test
    void approvalPersistsAndReplaySkipsSender() throws Exception {
        when(sender.checkVerificationCode(ID, attempt, "012345")).thenReturn(true);
        assertTrue(check().getResponse().getVerified());
        verify(repository).updateSession(argThat(RegistrationSession::getVerified), eq(2L));
        session.setVerified(true);
        assertTrue(check().getResponse().getVerified());
        verify(sender).checkVerificationCode(ID, attempt, "012345");
    }

    @Test
    void lostReservationRaceDoesNotSpendAnotherCheck() throws Exception {
        session.setVerificationCheckCount(4);
        when(repository.updateSession(any(), anyLong())).thenAnswer(call -> {
            session.setVerificationCheckCount(5);
            return false;
        });
        assertEquals(ErrorType.RATE_LIMITED, check().getError().getError());
        verify(sender, never()).checkVerificationCode(any(), any(), any());
    }

    @Test
    void missingOrExpiredAttemptSkipsProvider() {
        session.clearRegistrationAttempts();
        assertEquals(ErrorType.CODE_NOT_REQUESTED, check().getError().getError());
        session.addRegistrationAttempts(attempt.toBuilder().setExpirationEpochMillis(NOW.toEpochMilli()));
        assertEquals(ErrorType.CODE_EXPIRED, check().getError().getError());
        verifyNoInteractions(sender);
    }
}
