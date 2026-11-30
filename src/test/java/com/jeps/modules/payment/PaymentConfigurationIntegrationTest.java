package com.jeps.modules.payment;

import com.jeps.modules.payment.dto.PaymentRequestDTO;
import com.jeps.modules.payment.exception.PaymentConfigurationException;
import com.jeps.modules.payment.service.PaymentService;
import com.jeps.common.constants.RoleEnum;
import com.jeps.modules.course.dto.CourseRegistrationRequest;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.service.CourseRegistrationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import com.jeps.modules.course.repository.CourseRepository;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.springframework.http.MediaType;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "BANK_ACCOUNT_NUMBER=abc",
        "BANK_CODE=MB Bank!",
        "BANK_ACCOUNT_NAME= ",
        "SEPAY_WEBHOOK_SECRET=",
        "payment.expire-minutes=0",
        "payment.expiry-sweep-interval-ms=3600000"
})
class PaymentConfigurationIntegrationTest {

    @Autowired
    private PaymentService paymentService;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CourseRepository courseRepository;

    @Autowired
    private CourseRegistrationService courseRegistrationService;

    @Test
    void refusesToCreatePaymentWhenEveryRequiredSettingIsInvalid() {
        PaymentConfigurationException exception = assertThrows(PaymentConfigurationException.class,
                () -> paymentService.createPayment(1L,
                        PaymentRequestDTO.builder()
                                .courseId(1L)
                                .registrationId(1L)
                                .paymentMethod("SEPAY")
                                .build()));

        assertTrue(exception.getMessage().contains(
                "BANK_ACCOUNT_NUMBER, BANK_CODE, BANK_ACCOUNT_NAME, payment.expire-minutes, SEPAY_WEBHOOK_SECRET"));
        assertTrue(!exception.getMessage().contains("="));
    }

    @Test
    void webhookReturnsServiceUnavailableWhenAuthenticationSecretIsNotConfigured() throws Exception {
        mockMvc.perform(post("/api/webhooks/sepay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":1}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("WEBHOOK_AUTH_NOT_CONFIGURED"));
    }

    @Test
    void checkoutReturnsToCheckoutWithConfigurationError() throws Exception {
        String unique = UUID.randomUUID().toString();
        User learner = userRepository.saveAndFlush(User.builder()
                .email("payment-config-" + unique + "@example.test")
                .username("payment-config-" + unique)
                .fullName("Payment Configuration Learner")
                .password("unused")
                .role(RoleEnum.LEARNER)
                .status("ACTIVE")
                .build());
        Course course = courseRepository.saveAndFlush(Course.builder()
                .title("Payment Configuration Course")
                .level("N4")
                .status("PUBLISHED")
                .price(1000.0)
                .build());
        var registration = courseRegistrationService.createPendingRegistration(learner.getId(),
                CourseRegistrationRequest.builder().courseId(course.getId()).paymentMethod("SEPAY").build());

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/checkout/{courseId}", course.getId())
                        .param("registrationId", registration.getId().toString())
                        .with(user(learner.getEmail()).roles("LEARNER"))
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/checkout/" + course.getId()
                        + "?registrationId=" + registration.getId()))
                .andExpect(flash().attribute("paymentError",
                        "Payment is unavailable. Check required configuration: "
                                + "BANK_ACCOUNT_NUMBER, BANK_CODE, BANK_ACCOUNT_NAME, "
                                + "payment.expire-minutes, SEPAY_WEBHOOK_SECRET."));
    }
}
