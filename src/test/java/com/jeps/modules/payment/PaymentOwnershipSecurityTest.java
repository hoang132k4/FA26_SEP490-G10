package com.jeps.modules.payment;

import com.jeps.common.constants.RoleEnum;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.repository.CourseRepository;
import com.jeps.modules.payment.entity.Payment;
import com.jeps.modules.payment.repository.PaymentRepository;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class PaymentOwnershipSecurityTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private CourseRepository courseRepository;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    private User ensureLearner(String username, String email) {
        return userRepository.findByEmailIgnoreCase(email).orElseGet(() -> userRepository.save(User.builder()
                .username(username).email(email).fullName(username)
                .password(passwordEncoder.encode("Pass1234!"))
                .role(RoleEnum.LEARNER).status("ACTIVE").build()));
    }

    @Test
    @DisplayName("FIX-NFR-005: Cross-learner GET /payment/{id} and /api/payments/{id}/status return 404 (not 500) without data leak")
    void foreignPaymentAccessDeniedWithoutServerError() throws Exception {
        User owner = ensureLearner("pay_owner_a", "pay_owner_a@jeps.test");
        ensureLearner("pay_other_b", "pay_other_b@jeps.test");

        Course course = courseRepository.saveAndFlush(Course.builder()
                .title("Paid N3 Course").level("N3").status("PUBLISHED").price(500000.0).build());
        Payment payment = paymentRepository.saveAndFlush(Payment.builder()
                .user(owner)
                .course(course)
                .orderCode("ORD-OWNER-ONLY-99")
                .amount(new BigDecimal("500000.00"))
                .currency("VND")
                .paymentMethod("SEPAY")
                .status("PENDING")
                .transferContent("SECRETTRANSFER99")
                .expiresAt(LocalDateTime.now().plusMinutes(15))
                .build());

        // Foreign learner rejected cleanly with 404 (not 500) and zero secret leak
        mockMvc.perform(get("/payment/" + payment.getId()).with(user("pay_other_b@jeps.test").roles("LEARNER")))
                .andExpect(status().isNotFound())
                .andExpect(content().string(not(containsString("ORD-OWNER-ONLY-99"))));

        mockMvc.perform(get("/api/payments/" + payment.getId() + "/status").with(user("pay_other_b@jeps.test").roles("LEARNER")))
                .andExpect(status().isNotFound());

        // Nonexistent ID rejected with 404
        mockMvc.perform(get("/payment/9999999").with(user("pay_owner_a@jeps.test").roles("LEARNER")))
                .andExpect(status().isNotFound());

        // Guest redirected to login
        mockMvc.perform(get("/payment/" + payment.getId()))
                .andExpect(status().is3xxRedirection());

        // Owner access succeeds
        mockMvc.perform(get("/payment/" + payment.getId()).with(user("pay_owner_a@jeps.test").roles("LEARNER")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("ORD-OWNER-ONLY-99")));

        mockMvc.perform(get("/api/payments/" + payment.getId() + "/status").with(user("pay_owner_a@jeps.test").roles("LEARNER")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("ORD-OWNER-ONLY-99")));
    }
}
