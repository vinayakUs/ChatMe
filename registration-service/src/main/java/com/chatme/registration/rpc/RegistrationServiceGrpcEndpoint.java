package com.chatme.registration.rpc;

import org.signal.registration.session.SessionMetadata;
import org.springframework.stereotype.Service;

import com.chatme.registration.service.RegistrationService;
import com.google.i18n.phonenumbers.NumberParseException;
import com.google.i18n.phonenumbers.PhoneNumberUtil;
import com.google.i18n.phonenumbers.Phonenumber;
import io.grpc.stub.StreamObserver;

@Service
public class RegistrationServiceGrpcEndpoint extends RegistrationServiceGrpc.RegistrationServiceImplBase {

    private final RegistrationService registrationService;

    public RegistrationServiceGrpcEndpoint(RegistrationService registrationService) {
        this.registrationService = registrationService;
    }

    @Override
    public void createSession(CreateRegistrationSessionRequest request,
            StreamObserver<CreateRegistrationSessionResponse> responseObserver) {

                try{
               final Phonenumber.PhoneNumber phoneNumber = PhoneNumberUtil.getInstance().parse("+" + request.getE164(), null);

               registrationService.createRegistrationSession(
                    phoneNumber,
                    request.getRateLimitCollationKey(),
                    SessionMetadata.newBuilder()
                    .setAccountExistsWithE164(request.getAccountExists())
                        .build()
               );



                }catch (NumberParseException e){
                    responseObserver.onError(e);
                }




    }

}
