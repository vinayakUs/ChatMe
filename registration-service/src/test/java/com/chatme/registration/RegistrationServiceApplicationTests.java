package com.chatme.registration;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import com.chatme.registration.sender.LocalVerificationCodeSender;
import com.chatme.registration.sender.VerificationCodeSender;
import com.chatme.registration.session.SessionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@ActiveProfiles("dev")
@SpringBootTest(properties = {
        "spring.data.redis.url=redis://localhost:6379",
        "spring.mongodb.uri=mongodb://localhost:27017/chatme_test",
        "spring.grpc.server.port=0"
})
class RegistrationServiceApplicationTests {
    @MockitoBean
    SessionRepository repository;

    @Test
    void contextLoads(@Autowired VerificationCodeSender sender) {
        assertInstanceOf(LocalVerificationCodeSender.class, sender);
    }
}
