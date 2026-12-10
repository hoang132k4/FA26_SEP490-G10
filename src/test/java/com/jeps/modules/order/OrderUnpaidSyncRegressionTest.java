package com.jeps.modules.order;

import com.jeps.common.constants.RoleEnum;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.CourseRepository;
import com.jeps.modules.order.dto.OrderHistoryItemResponse;
import com.jeps.modules.order.entity.Order;
import com.jeps.modules.order.entity.OrderStatus;
import com.jeps.modules.order.repository.OrderRepository;
import com.jeps.modules.order.service.OrderService;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
@DisplayName("FIX-NFR-015 Regression: Unpaid registrations must never synthesize COMPLETED orders")
class OrderUnpaidSyncRegressionTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OrderService orderService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private CourseRepository courseRepository;

    @Autowired
    private CourseRegistrationRepository registrationRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private User saveLearner(String tag) {
        String uniq = tag + "-" + UUID.randomUUID().toString().substring(0, 8);
        return userRepository.save(User.builder()
                .email(uniq + "@jeps.test")
                .username(uniq)
                .fullName("Learner " + tag)
                .password(passwordEncoder.encode("StrongPass123!"))
                .role(RoleEnum.LEARNER)
                .status("ACTIVE")
                .accountStatus("ACTIVE")
                .build());
    }

    private Course saveCourse(String tag, double price) {
        String uniq = tag + "-" + UUID.randomUUID().toString().substring(0, 8);
        return courseRepository.save(Course.builder()
                .title("Course " + uniq)
                .slug(uniq)
                .code("CODE-" + uniq.toUpperCase())
                .level("N4")
                .price(price)
                .status("PUBLISHED")
                .build());
    }

    @Test
    @DisplayName("Case A & F: PENDING_PAYMENT registration produces zero orders even after repeated GET /orders")
    void pendingPaymentDoesNotSynthesizeCompletedOrder() throws Exception {
        User learner = saveLearner("pending");
        Course paidCourse = saveCourse("paid-pend", 350000.0);

        registrationRepository.saveAndFlush(CourseRegistration.builder()
                .user(learner)
                .course(paidCourse)
                .status(CourseRegistration.STATUS_PENDING_PAYMENT)
                .paidAmount(0.0)
                .paymentMethod("SEPAY")
                .registeredAt(LocalDateTime.now())
                .build());

        for (int i = 0; i < 2; i++) {
            mockMvc.perform(get("/orders").with(user(learner.getEmail()).roles("LEARNER")))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Không tìm thấy đơn hàng")));
        }

        assertThat(orderRepository.findByUserIdOrderByCreatedAtDescIdDesc(learner.getId())).isEmpty();
    }

    @Test
    @DisplayName("Case D & E: CANCELLED and EXPIRED registrations create zero orders")
    void cancelledAndExpiredRegistrationsCreateZeroOrders() {
        User learner = saveLearner("exp-can");
        Course c1 = saveCourse("cancelled", 200000.0);
        Course c2 = saveCourse("expired", 250000.0);

        registrationRepository.save(CourseRegistration.builder()
                .user(learner).course(c1).status(CourseRegistration.STATUS_CANCELLED)
                .paidAmount(0.0).paymentMethod("SEPAY").build());
        registrationRepository.saveAndFlush(CourseRegistration.builder()
                .user(learner).course(c2).status(CourseRegistration.STATUS_EXPIRED)
                .paidAmount(0.0).paymentMethod("SEPAY").build());

        List<OrderHistoryItemResponse> history = orderService.getOrderHistory(learner.getEmail(), "ALL");
        assertThat(history).isEmpty();
        assertThat(orderRepository.findByUserIdOrderByCreatedAtDescIdDesc(learner.getId())).isEmpty();
    }

    @Test
    @DisplayName("Case C: Settled ACTIVE free registration syncs once with FREE paymentStatus and zero duplicates")
    void settledFreeRegistrationSyncsOnceWithoutDuplicates() {
        User learner = saveLearner("free");
        Course freeCourse = saveCourse("free-n5", 0.0);

        CourseRegistration reg = registrationRepository.saveAndFlush(CourseRegistration.builder()
                .user(learner).course(freeCourse).status(CourseRegistration.STATUS_ACTIVE)
                .paidAmount(0.0).paymentMethod("FREE").registeredAt(LocalDateTime.now()).build());

        List<OrderHistoryItemResponse> first = orderService.getOrderHistory(learner.getEmail(), "ALL");
        List<OrderHistoryItemResponse> second = orderService.getOrderHistory(learner.getEmail(), "ALL");

        assertThat(first).hasSize(1);
        assertThat(second).hasSize(1);
        List<Order> persisted = orderRepository.findByUserIdOrderByCreatedAtDescIdDesc(learner.getId());
        assertThat(persisted).hasSize(1);
        assertThat(persisted.get(0).getRegistrationId()).isEqualTo(reg.getId());
        assertThat(persisted.get(0).getOrderStatus()).isEqualTo(OrderStatus.COMPLETED);
        assertThat(persisted.get(0).getPaymentStatus()).isEqualTo("FREE");
    }

    @Test
    @DisplayName("Case B & Ownership: Paid COMPLETED order persists single row and blocks cross-user IDOR")
    void paidOrderAndOwnershipIsolation() throws Exception {
        User owner = saveLearner("owner");
        User attacker = saveLearner("attacker");
        Course paid = saveCourse("paid-n3", 499000.0);

        CourseRegistration reg = registrationRepository.saveAndFlush(CourseRegistration.builder()
                .user(owner).course(paid).status(CourseRegistration.STATUS_ACTIVE)
                .paidAmount(499000.0).paymentMethod("SEPAY").registeredAt(LocalDateTime.now()).build());

        orderService.createForRegistration(reg);
        orderService.getOrderHistory(owner.getEmail(), "ALL");

        List<Order> ownerOrders = orderRepository.findByUserIdOrderByCreatedAtDescIdDesc(owner.getId());
        assertThat(ownerOrders).hasSize(1);
        assertThat(ownerOrders.get(0).getOrderStatus()).isEqualTo(OrderStatus.COMPLETED);
        assertThat(ownerOrders.get(0).getPaymentStatus()).isEqualTo("PAID");

        mockMvc.perform(get("/orders/{orderNumber}", ownerOrders.get(0).getOrderNumber())
                        .with(user(attacker.getEmail()).roles("LEARNER")))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/orders"))
                .andExpect(flash().attributeExists("errorMessage"));
    }
}
