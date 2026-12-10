package com.jeps.modules.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.common.constants.RoleEnum;
import com.jeps.modules.coin.entity.CoinReservation;
import com.jeps.modules.coin.entity.CoinTransaction;
import com.jeps.modules.coin.entity.CoinWallet;
import com.jeps.modules.coin.service.CoinRecordStore;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.entity.Lesson;
import com.jeps.modules.course.dto.CourseRegistrationRequest;
import com.jeps.modules.course.repository.CourseRegistrationRepository;
import com.jeps.modules.course.repository.CourseRepository;
import com.jeps.modules.course.repository.LessonRepository;
import com.jeps.modules.course.service.CourseRegistrationService;
import com.jeps.modules.payment.dto.PaymentRequestDTO;
import com.jeps.modules.payment.dto.PaymentResponseDTO;
import com.jeps.modules.payment.dto.SePayWebhookResult;
import com.jeps.modules.payment.dto.InvoiceResponseDTO;
import com.jeps.modules.payment.entity.Payment;
import com.jeps.modules.payment.entity.PaymentTransaction;
import com.jeps.modules.payment.entity.PaymentWebhookLog;
import com.jeps.modules.payment.exception.PaymentConfigurationException;
import com.jeps.modules.payment.service.PaymentExpiryService;
import com.jeps.modules.payment.repository.PaymentRepository;
import com.jeps.modules.payment.repository.PaymentTransactionRepository;
import com.jeps.modules.payment.repository.PaymentWebhookLogRepository;
import com.jeps.modules.payment.security.SepayAccountNumberCryptoService;
import com.jeps.modules.payment.security.SepayWebhookSignatureVerifier;
import com.jeps.modules.payment.service.PaymentReconciliationService;
import com.jeps.modules.payment.service.PaymentOrderCodeGenerator;
import com.jeps.modules.payment.service.PaymentService;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.sql.SQLException;
import java.sql.Timestamp;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.time.Instant;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "BANK_ACCOUNT_NUMBER=123456789",
        "SEPAY_WEBHOOK_SECRET=payment-test-root-secret",
        "payment.expiry-sweep-interval-ms=3600000"
})
class PaymentServiceIdempotencyTest {

    private static final AtomicLong COURSE_IDS = new AtomicLong(990000L);
    private static final AtomicLong SEPAY_TRANSACTION_IDS = new AtomicLong(System.currentTimeMillis() * 1000L);
    private static final String TEST_WEBHOOK_SECRET = "payment-test-root-secret";

    @Autowired
    private PaymentService paymentService;

    @SpyBean
    private CourseRegistrationService courseRegistrationService;

    @Autowired
    private MockMvc mockMvc;

    @SpyBean
    private PaymentRepository paymentRepository;

    @Autowired
    private PaymentTransactionRepository paymentTransactionRepository;

    @Autowired
    private CoinRecordStore coinRecordStore;

    @Autowired
    private PaymentWebhookLogRepository paymentWebhookLogRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @SpyBean
    private CourseRegistrationRepository courseRegistrationRepository;

    @Autowired
    private CourseRepository courseRepository;

    @Autowired
    private LessonRepository lessonRepository;

    @SpyBean
    private UserRepository userRepository;

    @SpyBean
    private SepayWebhookSignatureVerifier webhookSignatureVerifier;

    @Autowired
    private SepayAccountNumberCryptoService accountNumberCryptoService;

    @Autowired
    private PaymentReconciliationService paymentReconciliationService;

    @Autowired
    private PaymentExpiryService paymentExpiryService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @SpyBean
    private PaymentOrderCodeGenerator orderCodeGenerator;

    @Autowired
    private ObjectMapper objectMapper;

    private User user;
    private Course course;

    @BeforeEach
    void setUp() {
        String unique = UUID.randomUUID().toString();
        user = userRepository.saveAndFlush(User.builder()
                .email("payment-" + unique + "@example.test")
                .username("payment-" + unique)
                .fullName("Payment Test")
                .password("unused")
                .role(RoleEnum.LEARNER)
                .status("ACTIVE")
                .build());

        course = courseRepository.saveAndFlush(Course.builder()
                .id(COURSE_IDS.incrementAndGet())
                .title("Payment Test Course")
                .level("N4")
                .status("PUBLISHED")
                .price(250000.0)
                .build());
    }

    @Test
    void reusesUnexpiredPendingPayment() {
        PaymentResponseDTO first = createPayment();
        String legacyId = UUID.randomUUID().toString();
        Payment expiredPending = paymentRepository.saveAndFlush(Payment.builder()
                .orderCode("JLPP-" + legacyId)
                .user(user)
                .course(course)
                .amount(first.getAmount())
                .currency("VND")
                .paymentMethod("SEPAY")
                .status("PENDING")
                .transferContent("legacy-" + legacyId)
                .expiresAt(LocalDateTime.now().minusMinutes(1))
                .build());

        PaymentResponseDTO second = createPayment();

        assertEquals(first.getId(), second.getId());
        assertEquals("EXPIRED", findPayment(expiredPending.getId()).getStatus());
    }

    @Test
    void createPaymentRejectsNullRequestAndMissingRegistrationBeforeGeneratingOrderCode() {
        assertEquals("Thiếu mã đăng ký cần thanh toán.",
                assertThrows(IllegalArgumentException.class,
                        () -> paymentService.createPayment(user.getId(), null)).getMessage());
        assertEquals("Thiếu mã đăng ký cần thanh toán.",
                assertThrows(IllegalArgumentException.class,
                        () -> paymentService.createPayment(user.getId(), PaymentRequestDTO.builder()
                                .courseId(course.getId()).build())).getMessage());

        verify(orderCodeGenerator, times(0)).generateOrderCode();
        assertEquals(0, paymentRepository.findAll().stream()
                .filter(payment -> payment.getUser().getId().equals(user.getId())).count());
    }

    @Test
    void createPaymentUsesRegistrationCourseAndCustomDescriptionWhenCourseIdIsOmitted() {
        CourseRegistration registration = courseRegistrationService.createPendingRegistration(user.getId(),
                CourseRegistrationRequest.builder().courseId(course.getId()).paymentMethod("SEPAY").build());

        PaymentResponseDTO response = paymentService.createPayment(user.getId(), PaymentRequestDTO.builder()
                .registrationId(registration.getId())
                .description("Học phí N4")
                .paymentMethod("SEPAY")
                .build());

        assertEquals(course.getId(), response.getCourseId());
        assertEquals(registration.getId(), response.getRegistrationId());
        assertEquals("Học phí N4", findPayment(response.getId()).getDescription());
    }

    @Test
    void createPaymentRejectsCourseIdThatDoesNotMatchItsRegistration() {
        CourseRegistration registration = courseRegistrationService.createPendingRegistration(user.getId(),
                CourseRegistrationRequest.builder().courseId(course.getId()).paymentMethod("SEPAY").build());

        assertEquals("Khóa học không khớp với đăng ký cần thanh toán.",
                assertThrows(IllegalArgumentException.class, () -> paymentService.createPayment(user.getId(),
                        PaymentRequestDTO.builder()
                                .courseId(course.getId() + 1)
                                .registrationId(registration.getId())
                                .build())).getMessage());
        assertEquals(0, paymentRepository.findAll().stream()
                .filter(payment -> payment.getUser().getId().equals(user.getId())).count());
    }

    @Test
    void createPaymentRejectsUnknownUserBeforeLoadingRegistration() {
        doReturn(java.util.Optional.empty()).when(userRepository).findByIdForUpdate(Long.MAX_VALUE);

        assertEquals("Không tìm thấy người dùng.",
                assertThrows(IllegalArgumentException.class,
                        () -> paymentService.createPayment(Long.MAX_VALUE, PaymentRequestDTO.builder()
                                .registrationId(500L).build())).getMessage());
        verify(orderCodeGenerator, times(1)).generateOrderCode();
    }

    @Test
    void retriesMysqlDuplicateKeyCollisionOnTransferContent() throws Exception {
        String collidedCode = "JLPP" + UUID.randomUUID().toString().replace("-", "");
        String retryCode = "JLPP" + UUID.randomUUID().toString().replace("-", "");
        paymentRepository.saveAndFlush(Payment.builder()
                .orderCode("EXISTING-" + UUID.randomUUID())
                .user(user)
                .course(course)
                .amount(new BigDecimal("250000"))
                .currency("VND")
                .paymentMethod("SEPAY")
                .status("FAILED")
                .transferContent(collidedCode)
                .build());
        doReturn(collidedCode, retryCode).when(orderCodeGenerator).generateOrderCode();
        DataIntegrityViolationException duplicate = new DataIntegrityViolationException(
                "Duplicate transfer content", new SQLException("Duplicate entry", "23000", 1062));
        doThrow(duplicate)
                .doAnswer(invocation -> invocation.getArgument(0))
                .when(paymentRepository).save(any(Payment.class));

        PaymentResponseDTO response = createPayment();

        assertEquals(retryCode, response.getOrderCode());
        verify(orderCodeGenerator, times(2)).generateOrderCode();
    }

    @Test
    void doesNotRetryUniqueConstraintViolationOnUnrelatedColumn() throws Exception {
        String orderCode = "JLPP" + UUID.randomUUID().toString().replace("-", "");
        doReturn(orderCode).when(orderCodeGenerator).generateOrderCode();
        DataIntegrityViolationException unrelatedUniqueViolation = new DataIntegrityViolationException(
                "Duplicate unrelated column", new SQLException("duplicate key", "23505"));
        doThrow(unrelatedUniqueViolation).when(paymentRepository).save(any(Payment.class));

        assertSame(unrelatedUniqueViolation, assertThrows(DataIntegrityViolationException.class, this::createPayment));
        verify(orderCodeGenerator, times(1)).generateOrderCode();
    }

    @Test
    void createsNewPaymentAfterExpiredOrFailedPayment() {
        PaymentResponseDTO expired = createPayment();
        setPaymentState(expired.getId(), "PENDING", LocalDateTime.now().minusMinutes(1));
        PaymentResponseDTO afterExpired = createPayment();

        assertNotEquals(expired.getId(), afterExpired.getId());
        assertEquals("EXPIRED", findPayment(expired.getId()).getStatus());

        setPaymentState(afterExpired.getId(), "FAILED", LocalDateTime.now().plusMinutes(10));
        PaymentResponseDTO afterFailed = createPayment();

        assertNotEquals(afterExpired.getId(), afterFailed.getId());

        setPaymentState(afterFailed.getId(), "CANCELLED", LocalDateTime.now().plusMinutes(10));
        PaymentResponseDTO afterCancelled = createPayment();

        assertNotEquals(afterFailed.getId(), afterCancelled.getId());
    }

    @Test
    void pendingPaymentWithoutExpiryIsExpiredAndReplaced() {
        PaymentResponseDTO pending = createPayment();
        setPaymentState(pending.getId(), "PENDING", null);

        PaymentResponseDTO replacement = createPayment();

        assertNotEquals(pending.getId(), replacement.getId());
        assertEquals("EXPIRED", findPayment(pending.getId()).getStatus());
        assertNotNull(findPayment(pending.getId()));
        assertEquals("PENDING", findPayment(replacement.getId()).getStatus());
    }

    @Test
    void expirySweepOnlyExpiresPendingPaymentsAtOrBeforeTheCutoff() {
        LocalDateTime cutoff = LocalDateTime.now();
        Payment overduePending = savePayment("PENDING", cutoff.minusMinutes(1));
        Payment pendingWithoutExpiry = savePayment("PENDING", null);
        Payment futurePending = savePayment("PENDING", cutoff.plusMinutes(1));
        Payment paid = savePayment("PAID", cutoff.minusMinutes(1));
        Payment failed = savePayment("FAILED", cutoff.minusMinutes(1));

        long eligibleBeforeSweep = paymentRepository.findAll().stream()
                .filter(payment -> "PENDING".equals(payment.getStatus())
                        && (payment.getExpiresAt() == null || !payment.getExpiresAt().isAfter(cutoff)))
                .count();
        int expiredCount = paymentExpiryService.expirePendingPaymentsBefore(cutoff);

        assertEquals(eligibleBeforeSweep, expiredCount);
        assertEquals("EXPIRED", findPayment(overduePending.getId()).getStatus());
        assertEquals("EXPIRED", findPayment(pendingWithoutExpiry.getId()).getStatus());
        assertEquals("PENDING", findPayment(futurePending.getId()).getStatus());
        assertEquals("PAID", findPayment(paid.getId()).getStatus());
        assertEquals("FAILED", findPayment(failed.getId()).getStatus());
    }

    @Test
    void retriesWhenAnOrderCodeUniqueConstraintCollides() {
        String collidedCode = "JLPP" + UUID.randomUUID().toString().replace("-", "");
        String retryCode = "JLPP" + UUID.randomUUID().toString().replace("-", "");
        paymentRepository.saveAndFlush(Payment.builder()
                .orderCode(collidedCode)
                .user(user)
                .course(course)
                .amount(new BigDecimal("250000"))
                .currency("VND")
                .paymentMethod("SEPAY")
                .status("FAILED")
                .transferContent(collidedCode)
                .build());
        doReturn(collidedCode, retryCode).when(orderCodeGenerator).generateOrderCode();

        PaymentResponseDTO payment = createPayment();

        verify(orderCodeGenerator, times(2)).generateOrderCode();
        assertNotEquals(collidedCode, payment.getOrderCode());
        assertEquals(retryCode, payment.getOrderCode());
        assertTrue(payment.getOrderCode().matches("JLPP[0-9a-f]{32}"));
        assertEquals(payment.getOrderCode(), payment.getTransferContent());
    }

    @Test
    void stopsAfterTheMaximumNumberOfOrderCodeCollisions() {
        String collidedCode = "JLPP" + UUID.randomUUID().toString().replace("-", "");
        paymentRepository.saveAndFlush(Payment.builder()
                .orderCode(collidedCode)
                .user(user)
                .course(course)
                .amount(new BigDecimal("250000"))
                .currency("VND")
                .paymentMethod("SEPAY")
                .status("FAILED")
                .transferContent(collidedCode)
                .build());
        doReturn(collidedCode).when(orderCodeGenerator).generateOrderCode();

        assertThrows(IllegalStateException.class, this::createPayment);

        verify(orderCodeGenerator, times(5)).generateOrderCode();
        assertEquals(1, paymentRepository.findAll().stream()
                .filter(payment -> payment.getUser().getId().equals(user.getId())
                        && payment.getCourse().getId().equals(course.getId()))
                .count());
    }

    @Test
    void paymentCreationUsesIndependentTransactionWhenCallerIsRollbackOnly() {
        String collidedCode = "JLPP" + UUID.randomUUID().toString().replace("-", "");
        String retryCode = "JLPP" + UUID.randomUUID().toString().replace("-", "");
        paymentRepository.saveAndFlush(Payment.builder()
                .orderCode(collidedCode)
                .user(user)
                .course(course)
                .amount(new BigDecimal("250000"))
                .currency("VND")
                .paymentMethod("SEPAY")
                .status("FAILED")
                .transferContent(collidedCode)
                .build());
        doReturn(collidedCode, retryCode).when(orderCodeGenerator).generateOrderCode();

        CourseRegistration registration = courseRegistrationService.createPendingRegistration(user.getId(),
                CourseRegistrationRequest.builder().courseId(course.getId()).paymentMethod("SEPAY").build());
        PaymentRequestDTO request = PaymentRequestDTO.builder()
                .courseId(course.getId())
                .registrationId(registration.getId())
                .paymentMethod("SEPAY")
                .build();
        TransactionTemplate outerTransaction = new TransactionTemplate(transactionManager);
        PaymentResponseDTO payment = outerTransaction.execute(status -> {
            status.setRollbackOnly();
            return paymentService.createPayment(user.getId(), request);
        });

        assertNotNull(payment);
        assertEquals(retryCode, payment.getOrderCode());
        verify(orderCodeGenerator, times(2)).generateOrderCode();
        assertTrue(paymentRepository.existsByOrderCode(payment.getOrderCode()));
    }

    @Test
    void doesNotRetryForNonUniqueDatabaseIntegrityErrors() {
        doThrow(new DataIntegrityViolationException("Forced non-unique database failure"))
                .when(paymentRepository).save(any(Payment.class));

        assertThrows(DataIntegrityViolationException.class, this::createPayment);

        verify(orderCodeGenerator, times(1)).generateOrderCode();
    }

    @Test
    void onlyPubliclyAvailableCourseStatusesCanBePurchased() {
        course.setStatus("DRAFT");
        courseRepository.saveAndFlush(course);
        assertThrows(IllegalStateException.class, this::createPayment);

        course.setStatus("ARCHIVED");
        courseRepository.saveAndFlush(course);
        assertThrows(IllegalStateException.class, this::createPayment);

        course.setStatus("PUBLISHED");
        courseRepository.saveAndFlush(course);
        assertDoesNotThrow(() -> {
            createPayment();
        });
        course.setStatus("");
        courseRepository.saveAndFlush(course);
        assertThrows(IllegalStateException.class, this::createPayment);
        course.setStatus(null);
        courseRepository.saveAndFlush(course);
        assertThrows(IllegalStateException.class, this::createPayment);
        assertThrows(RuntimeException.class, () -> createPayment(Long.MAX_VALUE));
    }

    @Test
    void acceptsCaseAndWhitespaceVariantsOfSellableCourseStatuses() {
        for (String sellableStatus : new String[] {" published ", "active", "PUBLIC"}) {
            course.setStatus(sellableStatus);
            courseRepository.saveAndFlush(course);

            assertEquals("PENDING", createPayment().getStatus(), sellableStatus);
        }
    }

    @Test
    void freeCourseCannotCreatePayment() {
        CourseRegistration registration = courseRegistrationService.createPendingRegistration(user.getId(),
                CourseRegistrationRequest.builder().courseId(course.getId()).paymentMethod("SEPAY").build());
        course.setPrice(0.0);
        course.setDiscountPrice(null);
        courseRepository.saveAndFlush(course);

        assertEquals("Khóa học miễn phí không cần tạo thanh toán.",
                assertThrows(IllegalArgumentException.class,
                        () -> paymentService.createPayment(user.getId(), PaymentRequestDTO.builder()
                                .courseId(course.getId())
                                .registrationId(registration.getId())
                                .paymentMethod("SEPAY")
                                .build())).getMessage());
        assertTrue(paymentRepository.findAll().stream()
                .noneMatch(payment -> payment.getUser().getId().equals(user.getId())));
    }

    @Test
    void bankAccountConfigurationAcceptsSixDigitsAndRejectsFive() {
        Object target = AopTestUtils.getUltimateTargetObject(paymentService);
        Object originalAccount = ReflectionTestUtils.getField(target, "bankAccountNumber");
        try {
            ReflectionTestUtils.setField(target, "bankAccountNumber", "123456");
            PaymentResponseDTO payment = createPayment();
            assertEquals("123456", payment.getBankAccountNumber());

            ReflectionTestUtils.setField(target, "bankAccountNumber", "12345");
            PaymentConfigurationException exception = assertThrows(
                    PaymentConfigurationException.class, this::createPayment);
            assertTrue(exception.getMessage().contains("BANK_ACCOUNT_NUMBER"));
        } finally {
            ReflectionTestUtils.setField(target, "bankAccountNumber", originalAccount);
        }
    }

    @Test
    void refusesPaymentForPaidOrRegisteredCourse() {
        PaymentResponseDTO paid = createPayment();
        setPaymentState(paid.getId(), "PAID", LocalDateTime.now().plusMinutes(10));

        assertThrows(IllegalStateException.class, this::createPayment);

        paymentRepository.delete(findPayment(paid.getId()));
        CourseRegistration registration = courseRegistrationRepository
                .findByUserIdAndCourseId(user.getId(), course.getId()).orElseThrow();
        registration.setStatus(CourseRegistration.STATUS_ACTIVE);
        courseRegistrationRepository.saveAndFlush(registration);

        assertThrows(IllegalStateException.class, this::createPayment);
    }

    @Test
    void onlyActiveAndCompletedRegistrationsAreEnrollmentEligible() {
        CourseRegistration registration = courseRegistrationRepository.saveAndFlush(CourseRegistration.builder()
                .user(user)
                .course(course)
                .status(CourseRegistration.STATUS_ACTIVE)
                .build());

        assertTrue(courseRegistrationService.isUserEnrolled(user.getId(), course.getId()));
        for (String ineligibleStatus : new String[] {
                CourseRegistration.STATUS_PENDING_PAYMENT,
                CourseRegistration.STATUS_CANCELLED,
                CourseRegistration.STATUS_EXPIRED,
                "UNKNOWN"
        }) {
            registration.setStatus(ineligibleStatus);
            courseRegistrationRepository.saveAndFlush(registration);
            assertFalse(courseRegistrationService.isUserEnrolled(user.getId(), course.getId()), ineligibleStatus);
        }

        registration.setStatus(CourseRegistration.STATUS_COMPLETED);
        courseRegistrationRepository.saveAndFlush(registration);
        assertTrue(courseRegistrationService.isUserEnrolled(user.getId(), course.getId()));
    }

    @Test
    void concurrentFreeCourseAccessCreatesOnlyOneActiveRegistration() throws Exception {
        Course freeCourse = courseRepository.saveAndFlush(Course.builder()
                .id(COURSE_IDS.incrementAndGet())
                .title("Free Payment Test Course")
                .level("N5")
                .status("PUBLISHED")
                .price(0.0)
                .enrollmentCount(0)
                .build());
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<CourseRegistration> first = executor.submit(() ->
                    ensureFreeRegistrationAtSameTime(freeCourse.getId(), ready, start));
            Future<CourseRegistration> second = executor.submit(() ->
                    ensureFreeRegistrationAtSameTime(freeCourse.getId(), ready, start));
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();

            assertEquals(first.get(10, TimeUnit.SECONDS).getId(), second.get(10, TimeUnit.SECONDS).getId());
            assertEquals(1, courseRegistrationRepository.countByCourseId(freeCourse.getId()));
            assertEquals(CourseRegistration.STATUS_ACTIVE,
                    courseRegistrationRepository.findByUserIdAndCourseId(user.getId(), freeCourse.getId())
                            .orElseThrow().getStatus());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void pendingRegistrationCannotAccessLessonsOrCompleteProgress() throws Exception {
        CourseRegistration pending = courseRegistrationService.createPendingRegistration(user.getId(),
                CourseRegistrationRequest.builder().courseId(course.getId()).build());
        Lesson lesson = lessonRepository.saveAndFlush(Lesson.builder()
                .course(course)
                .title("Payment-gated lesson")
                .orderIndex(1)
                .build());

        mockMvc.perform(get("/learning/courses/{courseId}/lessons/{lessonId}", course.getId(), lesson.getId())
                        .with(user(user.getEmail()).roles("LEARNER")))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/learning/courses/" + course.getId() + "/register"));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/learning/lessons/{lessonId}/complete", lesson.getId())
                        .with(user(user.getEmail()).roles("LEARNER"))
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/learning/courses/" + course.getId() + "/register"));
        assertEquals(CourseRegistration.STATUS_PENDING_PAYMENT, pending.getStatus());
        assertEquals(0, courseRegistrationRepository.findByUserIdAndCourseId(user.getId(), course.getId())
                .orElseThrow().getProgressPercent());
    }

    @Test
    void secondTransactionIdForPaidOrderIsRecordedForReconciliationWithoutAnotherInvoice() {
        PaymentResponseDTO payment = createPayment();
        String firstId = "TX-PAID-" + UUID.randomUUID();
        String secondId = "TX-PAID-" + UUID.randomUUID();

        assertEquals(SePayWebhookResult.Outcome.PROCESSED,
                paymentService.processSePayWebhook(webhookPayload(payment, firstId)).outcome());
        SePayWebhookResult duplicate = paymentService.processSePayWebhook(webhookPayload(payment, secondId));

        assertEquals(SePayWebhookResult.Outcome.RECONCILIATION_REQUIRED, duplicate.outcome());
        assertEquals(2, paymentTransactionRepository.countByPayment_Id(payment.getId()));
        assertEquals(1, courseRegistrationRepository.countByCourseId(course.getId()));
        assertRegistrationStatus(CourseRegistration.STATUS_ACTIVE);
        assertEquals(firstId, paymentService.getInvoice(user.getId(), payment.getId()).getTransactionId());
        assertEquals(CourseRegistration.STATUS_ACTIVE,
                paymentService.getInvoice(user.getId(), payment.getId()).getRegistrationStatus());
    }

    @Test
    void lateSettlementIsReconciledWithoutSupersedingTheCurrentOrder() {
        PaymentResponseDTO first = createPayment();
        setPaymentState(first.getId(), "PENDING", LocalDateTime.now().minusMinutes(1));
        PaymentResponseDTO replacement = createPayment();
        assertNotEquals(first.getId(), replacement.getId());

        assertEquals(SePayWebhookResult.Outcome.RECONCILIATION_REQUIRED,
                paymentService.processSePayWebhook(webhookPayload(first, "TX-LATE-OLD-" + UUID.randomUUID()))
                        .outcome());
        assertEquals("RECONCILIATION_REQUIRED", findPayment(first.getId()).getStatus());
        assertEquals("PENDING", findPayment(replacement.getId()).getStatus());
        assertRegistrationStatus(CourseRegistration.STATUS_PENDING_PAYMENT);

        assertEquals(SePayWebhookResult.Outcome.PROCESSED,
                paymentService.processSePayWebhook(
                        webhookPayload(replacement, "TX-CURRENT-" + UUID.randomUUID())).outcome());

        String secondTransactionId = "TX-LATE-SECOND-" + UUID.randomUUID();
        SePayWebhookResult reconciliation = paymentService.processSePayWebhook(
                webhookPayload(first, secondTransactionId));

        assertEquals(SePayWebhookResult.Outcome.RECONCILIATION_REQUIRED, reconciliation.outcome());
        assertEquals("PAID", findPayment(replacement.getId()).getStatus());
        assertEquals("RECONCILIATION_REQUIRED", findPayment(first.getId()).getStatus());
        assertTrue(paymentTransactionRepository.existsByGatewayTransactionId(secondTransactionId));
        assertEquals(2, paymentTransactionRepository.countByPayment_Id(first.getId()));
        assertEquals(1, paymentTransactionRepository.countByPayment_Id(replacement.getId()));
        assertEquals(1, courseRegistrationRepository.countByCourseId(course.getId()));
        assertRegistrationStatus(CourseRegistration.STATUS_ACTIVE);
        assertThrows(IllegalStateException.class,
                () -> paymentService.getInvoice(user.getId(), first.getId()));
        assertEquals(replacement.getId(),
                paymentService.getInvoice(user.getId(), replacement.getId()).getPaymentId());
    }

    @Test
    void checkoutRequiresLoginAndReturnsToTheSelectedCourse() throws Exception {
        mockMvc.perform(get("/checkout/{courseId}", course.getId()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/auth/login?continue=/courses"));
    }

    @Test
    void checkoutStopsWhenTheLearnerIsAlreadyEnrolled() throws Exception {
        courseRegistrationRepository.saveAndFlush(CourseRegistration.builder()
                .user(user)
                .course(course)
                .status("ACTIVE")
                .build());

        mockMvc.perform(get("/checkout/{courseId}", course.getId())
                        .with(user(user.getEmail()).roles("LEARNER")))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/courses/" + course.getId()));
    }

    @Test
    void checkoutMissingCourseAndUnregisteredCourseRedirectToTheExpectedNextStep() throws Exception {
        mockMvc.perform(get("/checkout")
                        .with(user(user.getEmail()).roles("LEARNER")))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/courses"));

        mockMvc.perform(get("/checkout").param("courseId", course.getId().toString())
                        .with(user(user.getEmail()).roles("LEARNER")))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/learning/courses/" + course.getId() + "/register"));
    }

    @Test
    void checkoutRejectsAnotherLearnersRegistrationAndExpiredRegistrationReturnsToRegister() throws Exception {
        CourseRegistration registration = courseRegistrationService.createPendingRegistration(user.getId(),
                CourseRegistrationRequest.builder().courseId(course.getId()).paymentMethod("SEPAY").build());
        User otherUser = userRepository.saveAndFlush(User.builder()
                .email("payment-checkout-" + UUID.randomUUID() + "@example.test")
                .username("payment-checkout-" + UUID.randomUUID())
                .fullName("Other Checkout Learner")
                .password("unused")
                .role(RoleEnum.LEARNER)
                .status("ACTIVE")
                .build());

        mockMvc.perform(get("/checkout/{courseId}", course.getId())
                        .param("registrationId", registration.getId().toString())
                        .with(user(otherUser.getEmail()).roles("LEARNER")))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/checkout/{courseId}", course.getId())
                        .param("registrationId", registration.getId().toString())
                        .with(user(otherUser.getEmail()).roles("LEARNER"))
                        .with(csrf()))
                .andExpect(status().isNotFound());

        registration.setStatus(CourseRegistration.STATUS_EXPIRED);
        courseRegistrationRepository.saveAndFlush(registration);
        mockMvc.perform(get("/checkout/{courseId}", course.getId())
                        .param("registrationId", registration.getId().toString())
                        .with(user(user.getEmail()).roles("LEARNER")))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/learning/courses/" + course.getId() + "/register"));
    }

    @Test
    void checkoutSubmissionWithoutRegistrationRedirectsWithoutCreatingPayment() throws Exception {
        mockMvc.perform(post("/checkout")
                        .with(user(user.getEmail()).roles("LEARNER"))
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/courses"));

        mockMvc.perform(post("/checkout")
                        .param("courseId", course.getId().toString())
                        .with(user(user.getEmail()).roles("LEARNER"))
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/learning/courses/" + course.getId() + "/register"));
        assertTrue(paymentRepository.findAll().stream()
                .noneMatch(payment -> payment.getUser().getId().equals(user.getId())));
    }

    @Test
    void checkoutSubmissionRequiresLoginAndCsrfProtection() throws Exception {
        CourseRegistration registration = courseRegistrationService.createPendingRegistration(user.getId(),
                CourseRegistrationRequest.builder().courseId(course.getId()).paymentMethod("SEPAY").build());

        mockMvc.perform(post("/checkout/{courseId}", course.getId())
                        .param("registrationId", registration.getId().toString())
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/auth/login?continue=/courses"));

        mockMvc.perform(post("/checkout/{courseId}", course.getId())
                        .param("registrationId", registration.getId().toString())
                        .with(user(user.getEmail()).roles("LEARNER")))
                .andExpect(status().isForbidden());

        assertTrue(paymentRepository.findAll().stream()
                .noneMatch(payment -> payment.getUser().getId().equals(user.getId())));
    }

    @Test
    void paymentPageAndInvoicePageRedirectAnonymousVisitorsToLogin() throws Exception {
        mockMvc.perform(get("/payment/77"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", org.hamcrest.Matchers.containsString("/auth/login")));
        mockMvc.perform(get("/invoice/77"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", org.hamcrest.Matchers.containsString("/auth/login")));
    }

    @Test
    void checkoutDisplaysPendingRegistrationAndRejectsMismatchedRegistrationCourse() throws Exception {
        CourseRegistration registration = courseRegistrationService.createPendingRegistration(user.getId(),
                CourseRegistrationRequest.builder().courseId(course.getId()).paymentMethod("SEPAY").build());
        course.setPrice(500000.0);
        course.setDiscountPrice(175000.0);
        courseRepository.saveAndFlush(course);

        mockMvc.perform(get("/checkout/{courseId}", course.getId())
                        .param("registrationId", registration.getId().toString())
                        .with(user(user.getEmail()).roles("LEARNER")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(course.getTitle())))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("175,000 VND")));

        mockMvc.perform(get("/checkout/{courseId}", Long.MAX_VALUE)
                        .param("registrationId", registration.getId().toString())
                        .with(user(user.getEmail()).roles("LEARNER")))
                .andExpect(status().isNotFound());
    }

    @Test
    void checkoutUsesBasePriceAndSupportsSessionLearnerIdentity() throws Exception {
        CourseRegistration registration = courseRegistrationService.createPendingRegistration(user.getId(),
                CourseRegistrationRequest.builder().courseId(course.getId()).paymentMethod("SEPAY").build());
        course.setPrice(500000.0);
        course.setDiscountPrice(null);
        courseRepository.saveAndFlush(course);

        mockMvc.perform(get("/checkout/{courseId}", course.getId())
                        .param("registrationId", registration.getId().toString())
                        .with(user(user.getEmail()).roles("LEARNER")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("500,000 VND")));

        MockHttpSession session = new MockHttpSession();
        session.setAttribute("CURRENT_LEARNER_ID", user.getId());
        mockMvc.perform(get("/checkout").param("courseId", course.getId().toString())
                        .session(session))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/learning/courses/" + course.getId() + "/register"));
    }

    @Test
    void checkoutUnknownRegistrationAndMismatchedSubmissionReturnNotFound() throws Exception {
        mockMvc.perform(get("/checkout/{courseId}", course.getId())
                        .param("registrationId", Long.toString(Long.MAX_VALUE))
                        .with(user(user.getEmail()).roles("LEARNER")))
                .andExpect(status().isNotFound());

        CourseRegistration registration = courseRegistrationService.createPendingRegistration(user.getId(),
                CourseRegistrationRequest.builder().courseId(course.getId()).paymentMethod("SEPAY").build());
        mockMvc.perform(post("/checkout/{courseId}", Long.MAX_VALUE)
                        .param("registrationId", registration.getId().toString())
                        .with(user(user.getEmail()).roles("LEARNER"))
                        .with(csrf()))
                .andExpect(status().isNotFound());
    }

    @Test
    void checkoutSubmissionShowsDraftAndFreeCourseValidationErrors() throws Exception {
        CourseRegistration registration = courseRegistrationService.createPendingRegistration(user.getId(),
                CourseRegistrationRequest.builder().courseId(course.getId()).paymentMethod("SEPAY").build());
        course.setStatus("DRAFT");
        courseRepository.saveAndFlush(course);

        mockMvc.perform(post("/checkout/{courseId}", course.getId())
                        .with(user(user.getEmail()).roles("LEARNER"))
                        .with(csrf())
                        .param("registrationId", registration.getId().toString()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/checkout/" + course.getId()
                        + "?registrationId=" + registration.getId()))
                .andExpect(flash().attribute("paymentError", "Khóa học hiện không mở bán."));

        course.setStatus("PUBLISHED");
        course.setPrice(0.0);
        course.setDiscountPrice(null);
        courseRepository.saveAndFlush(course);
        mockMvc.perform(post("/checkout/{courseId}", course.getId())
                        .with(user(user.getEmail()).roles("LEARNER"))
                        .with(csrf())
                        .param("registrationId", registration.getId().toString()))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("paymentError", "Khóa học miễn phí không cần tạo thanh toán."));
    }

    @Test
    void checkoutSubmissionForAlreadyPaidCourseReturnsWithPaymentError() throws Exception {
        CourseRegistration registration = courseRegistrationService.createPendingRegistration(user.getId(),
                CourseRegistrationRequest.builder().courseId(course.getId()).paymentMethod("SEPAY").build());
        PaymentResponseDTO payment = createPayment();
        setPaymentState(payment.getId(), "PAID", LocalDateTime.now().plusMinutes(10));

        mockMvc.perform(post("/checkout/{courseId}", course.getId())
                        .with(user(user.getEmail()).roles("LEARNER"))
                        .with(csrf())
                        .param("registrationId", registration.getId().toString()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/checkout/" + course.getId()
                        + "?registrationId=" + registration.getId()))
                .andExpect(flash().attribute("paymentError", "Khóa học này đã được thanh toán."));
    }

    @Test
    void checkoutCreatesPaymentOnlyAfterExplicitConfirmation() throws Exception {
        CourseRegistration registration = courseRegistrationService.createPendingRegistration(user.getId(),
                CourseRegistrationRequest.builder()
                        .courseId(course.getId())
                        .paymentMethod("SEPAY")
                        .build());

        mockMvc.perform(get("/checkout/{courseId}", course.getId())
                        .param("registrationId", registration.getId().toString())
                        .with(user(user.getEmail()).roles("LEARNER")))
                .andExpect(status().isOk());

        assertTrue(paymentRepository.findByUser_IdAndCourse_IdAndStatusOrderByCreatedAtDesc(
                user.getId(), course.getId(), "PENDING").isEmpty());

        mockMvc.perform(post("/checkout/{courseId}", course.getId())
                        .with(user(user.getEmail()).roles("LEARNER"))
                        .with(csrf())
                        .param("registrationId", registration.getId().toString()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("/payment/*"));

        assertEquals(1, paymentRepository.findByUser_IdAndCourse_IdAndStatusOrderByCreatedAtDesc(
                user.getId(), course.getId(), "PENDING").size());
    }

    @Test
    void submittingCheckoutTwiceReusesTheSamePendingPayment() throws Exception {
        CourseRegistration registration = courseRegistrationService.createPendingRegistration(user.getId(),
                CourseRegistrationRequest.builder().courseId(course.getId()).paymentMethod("SEPAY").build());

        String firstRedirect = mockMvc.perform(post("/checkout/{courseId}", course.getId())
                        .with(user(user.getEmail()).roles("LEARNER"))
                        .with(csrf())
                        .param("registrationId", registration.getId().toString()))
                .andExpect(status().is3xxRedirection())
                .andReturn().getResponse().getRedirectedUrl();
        String secondRedirect = mockMvc.perform(post("/checkout/{courseId}", course.getId())
                        .with(user(user.getEmail()).roles("LEARNER"))
                        .with(csrf())
                        .param("registrationId", registration.getId().toString()))
                .andExpect(status().is3xxRedirection())
                .andReturn().getResponse().getRedirectedUrl();

        assertEquals(firstRedirect, secondRedirect);
        assertEquals(1, paymentRepository.findByUser_IdAndCourse_IdAndStatusOrderByCreatedAtDesc(
                user.getId(), course.getId(), "PENDING").size());
    }

    @Test
    void paymentApiCreatesPendingPaymentForItsOwner() throws Exception {
        CourseRegistration registration = courseRegistrationService.createPendingRegistration(user.getId(),
                CourseRegistrationRequest.builder().courseId(course.getId()).paymentMethod("SEPAY").build());

        mockMvc.perform(post("/api/payments")
                        .with(user(user.getEmail()).roles("LEARNER"))
                        .with(csrf())
                        .param("courseId", course.getId().toString())
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"registrationId\":" + registration.getId() + "}"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"courseId\":" + course.getId()
                        + ",\"registrationId\":" + registration.getId()
                        + ",\"status\":\"PENDING\",\"amount\":250000}", false));

        assertEquals(1, paymentRepository.findByUser_IdAndCourse_IdAndStatusOrderByCreatedAtDesc(
                user.getId(), course.getId(), "PENDING").size());
    }

    @Test
    void paymentApiWithoutRegistrationReturnsValidationError() throws Exception {
        mockMvc.perform(post("/api/payments")
                        .with(user(user.getEmail()).roles("LEARNER"))
                        .with(csrf())
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":" + course.getId() + "}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().json(
                        "{\"error\":\"Thiếu mã đăng ký cần thanh toán.\"}", true));

        mockMvc.perform(post("/api/payments")
                        .with(user(user.getEmail()).roles("LEARNER"))
                        .with(csrf())
                        .param("courseId", course.getId().toString())
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(content().json(
                        "{\"error\":\"Thiếu mã đăng ký cần thanh toán.\"}", true));
    }

    @Test
    void paymentPageWithoutExpiryUsesThirtyMinutePollingFallback() throws Exception {
        PaymentResponseDTO payment = createPayment();
        setPaymentState(payment.getId(), "PENDING", null);
        long lowerBound = Instant.now().plusSeconds(30 * 60L).toEpochMilli();

        var result = mockMvc.perform(get("/payment/{paymentId}", payment.getId())
                        .with(user(user.getEmail()).roles("LEARNER")))
                .andExpect(status().isOk())
                .andReturn();

        long deadline = ((Number) result.getModelAndView().getModel()
                .get("paymentPollingDeadlineEpochMillis")).longValue();
        long upperBound = Instant.now().plusSeconds(30 * 60L).toEpochMilli();
        assertTrue(deadline >= lowerBound && deadline <= upperBound);
    }

    @Test
    void ownerPaymentPageAndStatusApiExposePendingPaymentWhileOtherLearnerGetsNotFound() throws Exception {
        PaymentResponseDTO payment = createPayment();
        User otherUser = userRepository.saveAndFlush(User.builder()
                .email("payment-owner-" + UUID.randomUUID() + "@example.test")
                .username("payment-owner-" + UUID.randomUUID())
                .fullName("Other Payment Learner")
                .password("unused")
                .role(RoleEnum.LEARNER)
                .status("ACTIVE")
                .build());

        mockMvc.perform(get("/payment/{paymentId}", payment.getId())
                        .with(user(user.getEmail()).roles("LEARNER")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(payment.getOrderCode())))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(payment.getTransferContent())))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("123456789")))
                .andExpect(model().attribute("paymentPollingDeadlineEpochMillis",
                        payment.getExpiresAt().atZone(ZoneId.systemDefault()).plusMinutes(10)
                                .toInstant().toEpochMilli()));
        mockMvc.perform(get("/api/payments/{paymentId}/status", payment.getId())
                        .with(user(user.getEmail()).roles("LEARNER")))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"paymentId\":" + payment.getId()
                        + ",\"status\":\"PENDING\"}", false));
        mockMvc.perform(get("/api/payments/{paymentId}/status", payment.getId())
                        .with(user(otherUser.getEmail()).roles("LEARNER")))
                .andExpect(status().isNotFound())
                .andExpect(content().json("{\"error\":\"PAYMENT_NOT_FOUND\"}", true));
        mockMvc.perform(get("/api/payments/{paymentId}", payment.getId())
                        .with(user(otherUser.getEmail()).roles("LEARNER")))
                .andExpect(status().isNotFound())
                .andExpect(content().json("{\"error\":\"PAYMENT_NOT_FOUND\"}", true));
        mockMvc.perform(get("/api/payments/{paymentId}/invoice", payment.getId())
                        .with(user(user.getEmail()).roles("LEARNER")))
                .andExpect(status().isConflict())
                .andExpect(content().json("{\"error\":\"INVOICE_NOT_AVAILABLE\"}", true));
        mockMvc.perform(get("/invoice/{paymentId}", payment.getId())
                        .with(user(user.getEmail()).roles("LEARNER")))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/payment/" + payment.getId()))
                .andExpect(flash().attributeExists("paymentNotice"));
    }

    @Test
    void concurrentPaymentRequestsReuseOnePendingPayment() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<PaymentResponseDTO> first = executor.submit(() -> createAtSameTime(ready, start));
            Future<PaymentResponseDTO> second = executor.submit(() -> createAtSameTime(ready, start));

            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            PaymentResponseDTO firstResult = first.get(10, TimeUnit.SECONDS);
            PaymentResponseDTO secondResult = second.get(10, TimeUnit.SECONDS);

            assertEquals(firstResult.getId(), secondResult.getId());
            assertEquals(1, paymentRepository.findAll().stream()
                    .filter(payment -> payment.getUser().getId().equals(user.getId())
                            && payment.getCourse().getId().equals(course.getId()))
                    .count());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentRequestsForDifferentCoursesOfSameUserBothComplete() throws Exception {
        Course secondCourse = courseRepository.saveAndFlush(Course.builder()
                .id(COURSE_IDS.incrementAndGet())
                .title("Second Payment Test Course")
                .level("N3")
                .status("PUBLISHED")
                .price(350000.0)
                .build());
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<PaymentResponseDTO> first = executor.submit(() -> createAtSameTime(course.getId(), ready, start));
            Future<PaymentResponseDTO> second = executor.submit(() -> createAtSameTime(secondCourse.getId(), ready, start));

            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();

            assertNotEquals(first.get(10, TimeUnit.SECONDS).getId(), second.get(10, TimeUnit.SECONDS).getId());
            assertEquals(2, paymentRepository.findAll().stream()
                    .filter(payment -> payment.getUser().getId().equals(user.getId()))
                    .count());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentPaymentCreationAndWebhookRemainConsistent() throws Exception {
        PaymentResponseDTO pending = createPayment();
        Map<String, Object> payload = webhookPayload(pending, "TX-RACE-" + UUID.randomUUID());
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<?> webhook = executor.submit(() -> processWebhookAtSameTime(payload, ready, start));
            Future<PaymentResponseDTO> creation = executor.submit(() -> createAtSameTime(ready, start));

            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            webhook.get(10, TimeUnit.SECONDS);
            try {
                creation.get(10, TimeUnit.SECONDS);
            } catch (java.util.concurrent.ExecutionException exception) {
                assertInstanceOf(IllegalStateException.class, exception.getCause());
            }

            assertEquals("PAID", findPayment(pending.getId()).getStatus());
            assertEquals(1, paymentTransactionRepository.countByPayment_Id(pending.getId()));
            assertRegistrationStatus(CourseRegistration.STATUS_ACTIVE);
            assertEquals(1, paymentRepository.findAll().stream()
                    .filter(payment -> payment.getUser().getId().equals(user.getId())
                            && payment.getCourse().getId().equals(course.getId()))
                    .count());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void identicalConcurrentWebhooksCreateOneTransactionAndRegistration() throws Exception {
        PaymentResponseDTO pending = createPayment();
        Map<String, Object> payload = webhookPayload(pending, "TX-DUP-" + UUID.randomUUID());
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<?> first = executor.submit(() -> processWebhookAtSameTime(payload, ready, start));
            Future<?> second = executor.submit(() -> processWebhookAtSameTime(payload, ready, start));

            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);

            assertEquals("PAID", findPayment(pending.getId()).getStatus());
            assertEquals(1, paymentTransactionRepository.countByPayment_Id(pending.getId()));
            assertRegistrationStatus(CourseRegistration.STATUS_ACTIVE);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void latePaymentRacingWithRetryIsReconciledWithoutGrantingAccess() throws Exception {
        PaymentResponseDTO pending = createPayment();
        setPaymentState(pending.getId(), "PENDING", LocalDateTime.now().minusNanos(1_000_000));
        Map<String, Object> payload = webhookPayload(pending, "TX-EXP-" + UUID.randomUUID());
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<?> webhook = executor.submit(() -> processWebhookAtSameTime(payload, ready, start));
            Future<PaymentResponseDTO> replacement =
                    executor.submit(() -> createAtSameTime(ready, start));

            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            webhook.get(10, TimeUnit.SECONDS);
            PaymentResponseDTO replacementPayment = replacement.get(10, TimeUnit.SECONDS);

            assertNotEquals(pending.getId(), replacementPayment.getId());
            assertEquals("RECONCILIATION_REQUIRED", findPayment(pending.getId()).getStatus());
            assertEquals("PENDING", findPayment(replacementPayment.getId()).getStatus());
            assertEquals(1, paymentTransactionRepository.countByPayment_Id(pending.getId()));
            assertRegistrationStatus(CourseRegistration.STATUS_PENDING_PAYMENT);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void failedPaymentWebhookIsRejectedWithoutTransactionOrRegistration() {
        assertRejectedTerminalPaymentWebhook("FAILED");
    }

    @Test
    void cancelledPaymentWebhookIsRejectedWithoutTransactionOrRegistration() {
        assertRejectedTerminalPaymentWebhook("CANCELLED");
    }

    @Test
    void cancellingPendingPaymentReturnsReservedCoinToWallet() throws Exception {
        PaymentResponseDTO pending = createPayment();
        Payment payment = paymentRepository.findById(pending.getId()).orElseThrow();
        payment.setCoinAmountUsed(10L);
        payment.setCoinReservationStatus("RESERVED");
        payment.setDiscountAmount(new BigDecimal("1000"));
        paymentRepository.saveAndFlush(payment);

        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        CoinWallet wallet = coinRecordStore.findAllByUser("WALLET", user.getId(), CoinWallet.class)
                .stream().findFirst().orElseThrow();
        wallet.setAvailableBalance(0L);
        wallet.setReservedBalance(10L);
        wallet.setLifetimeEarned(10L);
        wallet.setUpdatedAt(now);
        coinRecordStore.saveAndFlush("WALLET", wallet.getWalletId(), user.getId(), null, wallet);
        CoinReservation reservation = CoinReservation.builder()
                .reservationId(coinRecordStore.nextBusinessId("RESERVATION"))
                .paymentId(pending.getId())
                .userId(user.getId())
                .coinAmount(10L)
                .coinToVndRate(new BigDecimal("100"))
                .discountAmount(new BigDecimal("1000"))
                .status("RESERVED")
                .expiresAt(now.plusMinutes(15))
                .createdAt(now)
                .updatedAt(now)
                .build();
        coinRecordStore.saveAndFlush(
                "RESERVATION", reservation.getReservationId(), user.getId(), pending.getId(), reservation);

        mockMvc.perform(post("/api/payments/{paymentId}/cancel", pending.getId())
                        .with(user(user.getEmail()).roles("LEARNER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "\"coinReservationStatus\":\"RELEASED\"")));

        mockMvc.perform(post("/api/payments/{paymentId}/cancel", pending.getId())
                        .with(user(user.getEmail()).roles("LEARNER"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "\"coinReservationStatus\":\"RELEASED\"")));

        assertEquals("CANCELLED", findPayment(pending.getId()).getStatus());
        CoinWallet releasedWallet = coinRecordStore.findAllByUser("WALLET", user.getId(), CoinWallet.class)
                .stream().findFirst().orElseThrow();
        assertEquals(10L, releasedWallet.getAvailableBalance());
        assertEquals(0L, releasedWallet.getReservedBalance());
        CoinReservation releasedReservation = coinRecordStore.findAllByPayment(
                        "RESERVATION", pending.getId(), CoinReservation.class)
                .stream().findFirst().orElseThrow();
        assertEquals("RELEASED", releasedReservation.getStatus());
        CoinTransaction release = coinRecordStore.findAllByUser(
                        "TRANSACTION", user.getId(), CoinTransaction.class).stream()
                .filter(transaction -> ("release-payment-" + pending.getId())
                        .equals(transaction.getIdempotencyKey()))
                .findFirst().orElseThrow();
        assertEquals(10L, release.getAvailableDelta());
        assertEquals(-10L, release.getReservedDelta());
    }

    @Test
    void validWebhookForExpiredPaymentIsRecordedForReconciliationWithoutGrantingAccess() {
        PaymentResponseDTO expired = createPayment();
        setPaymentState(expired.getId(), "PENDING", LocalDateTime.now().minusMinutes(1));
        paymentExpiryService.expirePendingPaymentsBefore(LocalDateTime.now());
        assertEquals("EXPIRED", findPayment(expired.getId()).getStatus());
        String transactionId = "TX-LATE-" + UUID.randomUUID();
        Map<String, Object> payload = webhookPayload(expired, transactionId);

        assertEquals(SePayWebhookResult.Outcome.RECONCILIATION_REQUIRED,
                paymentService.processSePayWebhook(payload).outcome());

        assertEquals("RECONCILIATION_REQUIRED", findPayment(expired.getId()).getStatus());
        assertTrue(paymentTransactionRepository.existsByGatewayTransactionId(transactionId));
        assertEquals(1, paymentTransactionRepository.countByPayment_Id(expired.getId()));
        assertRegistrationStatus(CourseRegistration.STATUS_PENDING_PAYMENT);
        assertTrue(paymentWebhookLogRepository.findAll().stream()
                .anyMatch(log -> transactionId.equals(log.getGatewayTransactionId())
                        && "RECONCILIATION_REQUIRED".equals(log.getProcessingStatus())));
    }

    @Test
    void webhookRacingWithExpirySweepReconcilesWithoutGrantingAccess() throws Exception {
        PaymentResponseDTO pending = createPayment();
        setPaymentState(pending.getId(), "PENDING", LocalDateTime.now().minusMinutes(1));
        Map<String, Object> payload = webhookPayload(pending, "TX-EXPIRY-RACE-" + UUID.randomUUID());
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<?> webhook = executor.submit(() -> processWebhookAtSameTime(payload, ready, start));
            Future<Integer> expiry = executor.submit(() -> {
                ready.countDown();
                if (!start.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Timed out waiting to start expiry sweep.");
                }
                return paymentExpiryService.expirePendingPaymentsBefore(LocalDateTime.now());
            });

            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            webhook.get(10, TimeUnit.SECONDS);
            expiry.get(10, TimeUnit.SECONDS);

            assertEquals("RECONCILIATION_REQUIRED", findPayment(pending.getId()).getStatus());
            assertEquals(1, paymentTransactionRepository.countByPayment_Id(pending.getId()));
            assertRegistrationStatus(CourseRegistration.STATUS_PENDING_PAYMENT);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void mapsSePayPayloadFieldsAndRejectsTestIdZero() {
        PaymentResponseDTO pending = createPayment();
        Map<String, Object> payload = Map.of(
                "id", 0,
                "gateway", "Vietcombank",
                "transactionDate", "2026-11-15 02:00:00",
                "accountNumber", "123456789",
                "content", pending.getTransferContent(),
                "transferType", "in",
                "transferAmount", pending.getAmount(),
                "referenceCode", "REF-ZERO");

        SePayWebhookResult result = paymentService.processSePayWebhook(payload);

        assertEquals(SePayWebhookResult.Outcome.INVALID_TRANSACTION_ID, result.outcome());
        assertEquals("PENDING", findPayment(pending.getId()).getStatus());
        assertEquals(0, paymentTransactionRepository.countByPayment_Id(pending.getId()));
        assertRegistrationStatus(CourseRegistration.STATUS_PENDING_PAYMENT);
    }

    @Test
    void mapsRealSePayPayloadNamesToPaymentTransaction() throws Exception {
        PaymentResponseDTO pending = createPayment();
        String gatewayTransactionId = Long.toString(SEPAY_TRANSACTION_IDS.incrementAndGet());
        Map<String, Object> payload = Map.of(
                "id", Long.parseLong(gatewayTransactionId),
                "gateway", "Vietcombank",
                "transactionDate", "2026-11-15 02:00:00",
                "accountNumber", "123456789",
                "content", pending.getTransferContent(),
                "transferType", "in",
                "transferAmount", pending.getAmount(),
                "referenceCode", "FT24012345678");

        SePayWebhookResult result = paymentService.processSePayWebhook(payload);

        assertEquals(SePayWebhookResult.Outcome.PROCESSED, result.outcome());
        var transaction = paymentTransactionRepository
                .findByGatewayTransactionId(gatewayTransactionId).orElseThrow();
        assertEquals("Vietcombank", transaction.getBankBrandName());
        assertEquals("****6789", transaction.getBankAccountNumber());
        assertEquals("123456789", accountNumberCryptoService.decrypt(
                readStoredJson(transaction.getWebhookPayload()).path("accountNumber").asText()));
        assertEquals("123456789", paymentReconciliationService.decryptReceiverAccountNumber(transaction));
        assertEquals(pending.getTransferContent(), transaction.getTransactionContent());
        assertEquals(0, pending.getAmount().compareTo(transaction.getAmountIn()));
        assertEquals("FT24012345678", transaction.getReferenceCode());
        assertEquals(LocalDateTime.of(2026, 11, 15, 2, 0), transaction.getTransactionDate());

        InvoiceResponseDTO invoice = paymentService.getInvoice(user.getId(), pending.getId());
        assertEquals(gatewayTransactionId, invoice.getTransactionId());
        assertEquals("FT24012345678", invoice.getReferenceCode());
        assertEquals(CourseRegistration.STATUS_ACTIVE, invoice.getRegistrationStatus());
    }

    @Test
    void extractsOrderCodeWithUppercasePrefixWithoutLowercasingStoredSuffix() {
        PaymentResponseDTO pending = createPayment();
        String transactionId = "TX-LOWERCASE-ORDER-" + UUID.randomUUID();
        Map<String, Object> payload = new HashMap<>(webhookPayload(pending, transactionId));
        payload.put("content", "jlpp" + pending.getOrderCode().substring(4));

        assertEquals(SePayWebhookResult.Outcome.PROCESSED,
                paymentService.processSePayWebhook(payload).outcome());
        assertEquals("PAID", findPayment(pending.getId()).getStatus());
        assertRegistrationStatus(CourseRegistration.STATUS_ACTIVE);
    }

    @Test
    void matchesFullOrderCodeWhenBankAddsTransferText() {
        PaymentResponseDTO pending = createPayment();
        String transactionId = "TX-BANK-SUFFIX-" + UUID.randomUUID();
        String transferContent = pending.getTransferContent() + " hWU2ET9X/171157";
        Map<String, Object> payload = new HashMap<>(webhookPayload(pending, transactionId));
        payload.put("content", transferContent);

        SePayWebhookResult result = paymentService.processSePayWebhook(payload);

        assertEquals(SePayWebhookResult.Outcome.PROCESSED, result.outcome());
        assertEquals("PAID", findPayment(pending.getId()).getStatus());
        PaymentTransaction transaction = paymentTransactionRepository
                .findByGatewayTransactionId(transactionId).orElseThrow();
        assertEquals(transferContent, transaction.getTransactionContent());
        assertEquals(1, paymentTransactionRepository.countByPayment_Id(pending.getId()));
        assertRegistrationStatus(CourseRegistration.STATUS_ACTIVE);
        verify(courseRegistrationRepository, times(2)).save(any(CourseRegistration.class));
        assertEquals(transactionId, paymentService.getInvoice(user.getId(), pending.getId()).getTransactionId());
    }

    @Test
    void doesNotMatchOrderCodeWhenBankTextIsNotSeparatedFromTheFullCode() {
        PaymentResponseDTO pending = createPayment();
        String transactionId = "TX-UNSAFE-SUFFIX-" + UUID.randomUUID();
        Map<String, Object> payload = new HashMap<>(webhookPayload(pending, transactionId));
        payload.put("content", pending.getTransferContent() + "X");

        SePayWebhookResult result = paymentService.processSePayWebhook(payload);

        assertEquals(SePayWebhookResult.Outcome.PAYMENT_NOT_FOUND, result.outcome());
        assertEquals("PENDING", findPayment(pending.getId()).getStatus());
        assertFalse(paymentTransactionRepository.existsByGatewayTransactionId(transactionId));
        assertRegistrationStatus(CourseRegistration.STATUS_PENDING_PAYMENT);
    }

    @Test
    void invoiceIsUnavailableUntilPaidAndCannotBeReadByAnotherUser() {
        PaymentResponseDTO pending = createPayment();
        User otherUser = userRepository.saveAndFlush(User.builder()
                .email("payment-invoice-" + UUID.randomUUID() + "@example.test")
                .username("payment-invoice-" + UUID.randomUUID())
                .fullName("Other Learner")
                .password("unused")
                .role(RoleEnum.LEARNER)
                .status("ACTIVE")
                .build());

        assertThrows(IllegalStateException.class,
                () -> paymentService.getInvoice(user.getId(), pending.getId()));
        assertThrows(SecurityException.class,
                () -> paymentService.getInvoice(otherUser.getId(), pending.getId()));
        assertThrows(SecurityException.class,
                () -> paymentService.getInvoice(user.getId(), Long.MAX_VALUE));
        assertThrows(SecurityException.class,
                () -> paymentService.getPaymentStatus(otherUser.getId(), pending.getId()));
    }

    @Test
    void paymentResponseHidesBankDetailsWhenWebhookAuthenticationIsUnavailable() {
        PaymentResponseDTO payment = createPayment();
        doReturn(false).when(webhookSignatureVerifier).isConfigured();

        PaymentResponseDTO hiddenDetails = paymentService.getPaymentForUser(user.getId(), payment.getId());

        assertNull(hiddenDetails.getQrCodeUrl());
        assertNull(hiddenDetails.getBankCode());
        assertNull(hiddenDetails.getBankAccountNumber());
        assertNull(hiddenDetails.getBankAccountName());
    }

    @Test
    void paymentResponseHasNullRegistrationIdWhenNoRegistrationExists() {
        Payment payment = savePayment("PENDING", LocalDateTime.now().plusMinutes(5));

        PaymentResponseDTO response = paymentService.getPaymentForUser(user.getId(), payment.getId());

        assertEquals(payment.getId(), response.getId());
        assertNull(response.getRegistrationId());
    }

    @Test
    void rejectsNullAndInvalidWebhookTransactionIdsBeforeMatchingPayment() {
        long logsBeforeNull = paymentWebhookLogRepository.count();
        assertEquals(SePayWebhookResult.Outcome.INVALID_PAYLOAD,
                paymentService.processSePayWebhook(null).outcome());
        assertEquals(logsBeforeNull, paymentWebhookLogRepository.count());

        PaymentResponseDTO pending = createPayment();
        Map<String, Object> invalidId = new HashMap<>(webhookPayload(
                pending, "0"));

        assertEquals(SePayWebhookResult.Outcome.INVALID_TRANSACTION_ID,
                paymentService.processSePayWebhook(invalidId).outcome());
        assertEquals("PENDING", findPayment(pending.getId()).getStatus());
        assertEquals(0, paymentTransactionRepository.countByPayment_Id(pending.getId()));
    }

    @Test
    void webhookRejectsPayloadWithoutEitherTransactionIdField() {
        PaymentResponseDTO pending = createPayment();
        Map<String, Object> payload = new HashMap<>(webhookPayload(
                pending, "TX-WILL-BE-REMOVED-" + UUID.randomUUID()));
        payload.remove("transactionId");

        assertEquals(SePayWebhookResult.Outcome.INVALID_TRANSACTION_ID,
                paymentService.processSePayWebhook(payload).outcome());
        assertEquals("PENDING", findPayment(pending.getId()).getStatus());
        assertEquals(0, paymentTransactionRepository.countByPayment_Id(pending.getId()));
        assertTrue(paymentWebhookLogRepository.findAll().stream()
                .anyMatch(log -> "REJECTED".equals(log.getProcessingStatus())
                        && "Thiếu gateway_transaction_id".equals(log.getProcessingMessage())));
    }

    @Test
    void webhookRejectsMissingRegistrationAndMissingPaymentAfterUserLookup() {
        PaymentResponseDTO pending = createPayment();
        Map<String, Object> registrationPayload = webhookPayload(
                pending, "TX-REG-MISSING-" + UUID.randomUUID());
        doReturn(null).when(courseRegistrationService).getRegistration(user.getId(), course.getId());

        assertEquals(SePayWebhookResult.Outcome.PAYMENT_STATE_REJECTED,
                paymentService.processSePayWebhook(registrationPayload).outcome());

        Map<String, Object> noPaymentPayload = new HashMap<>(webhookPayload(
                pending, "TX-PAYMENT-DISAPPEARED-" + UUID.randomUUID()));
        noPaymentPayload.put("content", "UNMATCHED-CONTENT-" + UUID.randomUUID());
        doReturn(java.util.Optional.of(user.getId()))
                .when(paymentRepository).findUserIdByTransferContent((String) noPaymentPayload.get("content"));
        doReturn(java.util.Optional.empty())
                .when(paymentRepository).findByTransferContentForUpdate((String) noPaymentPayload.get("content"));

        assertEquals(SePayWebhookResult.Outcome.PAYMENT_NOT_FOUND,
                paymentService.processSePayWebhook(noPaymentPayload).outcome());
        assertEquals("PENDING", findPayment(pending.getId()).getStatus());
        assertEquals(0, paymentTransactionRepository.countByPayment_Id(pending.getId()));
    }

    @Test
    void webhookThrowsWhenResolvedPaymentUserCannotBeLocked() {
        PaymentResponseDTO pending = createPayment();
        Map<String, Object> payload = webhookPayload(
                pending, "TX-USER-MISSING-" + UUID.randomUUID());
        String transferContent = (String) payload.get("content");
        doReturn(java.util.Optional.of(user.getId()))
                .when(paymentRepository).findUserIdByTransferContent(transferContent);
        doReturn(java.util.Optional.empty()).when(userRepository).findByIdForUpdate(user.getId());

        assertEquals("Không tìm thấy người dùng của payment.",
                assertThrows(IllegalStateException.class,
                        () -> paymentService.processSePayWebhook(payload)).getMessage());
        assertEquals("PENDING", findPayment(pending.getId()).getStatus());
        assertEquals(0, paymentTransactionRepository.countByPayment_Id(pending.getId()));
    }

    @Test
    void webhookForReconciliationPaymentRecordsAdditionalTransaction() {
        PaymentResponseDTO payment = createPayment();
        setPaymentState(payment.getId(), "RECONCILIATION_REQUIRED", LocalDateTime.now().plusMinutes(5));
        String transactionId = "TX-RECONCILIATION-ADDITIONAL-" + UUID.randomUUID();

        assertEquals(SePayWebhookResult.Outcome.RECONCILIATION_REQUIRED,
                paymentService.processSePayWebhook(webhookPayload(payment, transactionId)).outcome());

        assertTrue(paymentTransactionRepository.existsByGatewayTransactionId(transactionId));
        assertEquals("RECONCILIATION_REQUIRED", findPayment(payment.getId()).getStatus());
        assertEquals(CourseRegistration.STATUS_PENDING_PAYMENT,
                courseRegistrationRepository.findByUserIdAndCourseId(user.getId(), course.getId())
                        .orElseThrow().getStatus());
    }

    @Test
    void webhookForPendingPaymentIsReconciledWhenAnotherPaymentAlreadyPaidTheCourse() {
        PaymentResponseDTO pending = createPayment();
        Payment otherPaidPayment = savePayment("PAID", LocalDateTime.now().plusMinutes(5));
        String transactionId = "TX-OTHER-PAID-" + UUID.randomUUID();

        assertEquals(SePayWebhookResult.Outcome.RECONCILIATION_REQUIRED,
                paymentService.processSePayWebhook(webhookPayload(pending, transactionId)).outcome());

        assertEquals("RECONCILIATION_REQUIRED", findPayment(pending.getId()).getStatus());
        assertEquals("PAID", findPayment(otherPaidPayment.getId()).getStatus());
        assertTrue(paymentTransactionRepository.existsByGatewayTransactionId(transactionId));
        assertRegistrationStatus(CourseRegistration.STATUS_PENDING_PAYMENT);
    }

    @Test
    void rejectsAccountAndDirectionMismatchWithoutChangingPaymentState() {
        PaymentResponseDTO pending = createPayment();

        Map<String, Object> wrongAccount = new HashMap<>(webhookPayload(
                pending, "TX-WRONG-ACCOUNT-" + UUID.randomUUID()));
        wrongAccount.put("bankAccountNumber", "000000000");
        assertEquals(SePayWebhookResult.Outcome.ACCOUNT_MISMATCH,
                paymentService.processSePayWebhook(wrongAccount).outcome());

        Map<String, Object> outgoing = new HashMap<>(webhookPayload(
                pending, "TX-OUT-" + UUID.randomUUID()));
        outgoing.put("direction", "OUT");
        assertEquals(SePayWebhookResult.Outcome.INVALID_DIRECTION,
                paymentService.processSePayWebhook(outgoing).outcome());

        assertEquals("PENDING", findPayment(pending.getId()).getStatus());
        assertEquals(0, paymentTransactionRepository.countByPayment_Id(pending.getId()));
        assertRegistrationStatus(CourseRegistration.STATUS_PENDING_PAYMENT);
    }

    @Test
    void signedWebhookEndpointProcessesPaymentAndUnlocksItsInvoice() throws Exception {
        PaymentResponseDTO payment = createPayment();
        String transactionId = "TX-HTTP-SETTLE-" + UUID.randomUUID();
        Map<String, Object> payload = webhookPayload(payment, transactionId);

        signedWebhook(payload)
                .andExpect(status().isOk())
                .andExpect(content().json("{\"success\":true}", true));

        assertEquals("PAID", findPayment(payment.getId()).getStatus());
        assertRegistrationStatus(CourseRegistration.STATUS_ACTIVE);
        assertTrue(paymentTransactionRepository.existsByGatewayTransactionId(transactionId));
        mockMvc.perform(get("/invoice/{paymentId}", payment.getId())
                        .with(user(user.getEmail()).roles("LEARNER")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(transactionId)));
    }

    @Test
    void signedDuplicateWebhookIsAcknowledgedWithoutCreatingAnotherTransaction() throws Exception {
        PaymentResponseDTO payment = createPayment();
        Map<String, Object> payload = webhookPayload(payment, "TX-HTTP-DUP-" + UUID.randomUUID());

        signedWebhook(payload).andExpect(status().isOk());
        signedWebhook(payload).andExpect(status().isOk())
                .andExpect(content().json("{\"success\":true}", true));

        assertEquals(1, paymentTransactionRepository.countByPayment_Id(payment.getId()));
        assertEquals(1, courseRegistrationRepository.countByCourseId(course.getId()));
        assertRegistrationStatus(CourseRegistration.STATUS_ACTIVE);
    }

    @Test
    void signedWebhookOutcomeResponsesKeepMismatchAndUnknownPaymentsUnsettled() throws Exception {
        PaymentResponseDTO pending = createPayment();
        Map<String, Object> zeroAmount = new HashMap<>(webhookPayload(
                pending, "TX-HTTP-ZERO-" + UUID.randomUUID()));
        zeroAmount.put("amount", BigDecimal.ZERO);
        signedWebhook(zeroAmount)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(content().json("{\"success\":false,\"code\":\"AMOUNT_MISMATCH\"}", true));
        assertEquals("PENDING", findPayment(pending.getId()).getStatus());
        assertRegistrationStatus(CourseRegistration.STATUS_PENDING_PAYMENT);

        Map<String, Object> wrongDirection = new HashMap<>(webhookPayload(
                pending, "TX-HTTP-OUT-" + UUID.randomUUID()));
        wrongDirection.put("direction", "OUT");
        signedWebhook(wrongDirection)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(content().json("{\"success\":false,\"code\":\"INVALID_DIRECTION\"}", true));
        assertEquals("PENDING", findPayment(pending.getId()).getStatus());

        Map<String, Object> wrongAmount = new HashMap<>(webhookPayload(
                pending, "TX-HTTP-WRONG-AMOUNT-" + UUID.randomUUID()));
        wrongAmount.put("amount", BigDecimal.ONE);
        signedWebhook(wrongAmount)
                .andExpect(status().isOk())
                .andExpect(content().json("{\"success\":true}", true));
        assertEquals("RECONCILIATION_REQUIRED", findPayment(pending.getId()).getStatus());
        assertRegistrationStatus(CourseRegistration.STATUS_PENDING_PAYMENT);

        Map<String, Object> unknownPayment = new HashMap<>(webhookPayload(
                pending, "TX-HTTP-UNKNOWN-" + UUID.randomUUID()));
        unknownPayment.put("content", "JEPSNOTEXIST999");
        signedWebhook(unknownPayment)
                .andExpect(status().isNotFound())
                .andExpect(content().json("{\"success\":false,\"code\":\"PAYMENT_NOT_FOUND\"}", true));
    }

    @Test
    void badSignatureCannotSettleExistingPayment() throws Exception {
        PaymentResponseDTO payment = createPayment();
        String rawBody = objectMapper.writeValueAsString(
                webhookPayload(payment, "TX-HTTP-BAD-SIGNATURE-" + UUID.randomUUID()));
        String timestamp = Long.toString(Instant.now().getEpochSecond());

        mockMvc.perform(post("/api/webhooks/sepay")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .header("X-SePay-Timestamp", timestamp)
                        .header("X-SePay-Signature", "sha256=" + "0".repeat(64))
                        .content(rawBody))
                .andExpect(status().isUnauthorized());

        assertEquals("PENDING", findPayment(payment.getId()).getStatus());
        assertEquals(0, paymentTransactionRepository.countByPayment_Id(payment.getId()));
        assertRegistrationStatus(CourseRegistration.STATUS_PENDING_PAYMENT);
    }

    @Test
    void paymentStatusReturnsTheOwnersCurrentPaymentFields() {
        PaymentResponseDTO response = createPayment();
        LocalDateTime paidAt = LocalDateTime.now().minusMinutes(1).truncatedTo(ChronoUnit.MICROS);
        setPaymentState(response.getId(), "PAID", LocalDateTime.now().plusMinutes(5));
        Payment payment = findPayment(response.getId());
        payment.setPaidAt(paidAt);
        paymentRepository.saveAndFlush(payment);

        var status = paymentService.getPaymentStatus(user.getId(), response.getId());

        assertEquals(response.getId(), status.getPaymentId());
        assertEquals(response.getOrderCode(), status.getOrderCode());
        assertEquals("PAID", status.getStatus());
        assertEquals(0, response.getAmount().compareTo(status.getAmount()));
        assertEquals(paidAt, status.getPaidAt());
        assertEquals(payment.getExpiresAt(), status.getExpiresAt());
        assertEquals(response.getTransferContent(), status.getTransferContent());
    }

    @Test
    void invoiceFallsBackToLatestTransactionWhenNoPaidAmountMatchExists() {
        PaymentResponseDTO response = createPayment();
        Payment payment = findPayment(response.getId());
        payment.setStatus("PAID");
        paymentRepository.saveAndFlush(payment);
        PaymentTransaction older = PaymentTransaction.builder()
                .payment(payment)
                .gatewayTransactionId("TX-INVOICE-OLD-" + UUID.randomUUID())
                .amountIn(response.getAmount().subtract(BigDecimal.ONE))
                .referenceCode("OLD-REFERENCE")
                .build();
        paymentTransactionRepository.saveAndFlush(older);
        PaymentTransaction latest = PaymentTransaction.builder()
                .payment(payment)
                .gatewayTransactionId("TX-INVOICE-LATEST-" + UUID.randomUUID())
                .amountIn(response.getAmount().subtract(BigDecimal.TEN))
                .referenceCode("LATEST-REFERENCE")
                .build();
        paymentTransactionRepository.saveAndFlush(latest);
        jdbcTemplate.update("UPDATE payment_transactions SET created_at = ? WHERE id = ?",
                Timestamp.valueOf(LocalDateTime.now().minusMinutes(1)), older.getId());
        jdbcTemplate.update("UPDATE payment_transactions SET created_at = ? WHERE id = ?",
                Timestamp.valueOf(LocalDateTime.now()), latest.getId());

        InvoiceResponseDTO invoice = paymentService.getInvoice(user.getId(), response.getId());

        assertEquals(latest.getGatewayTransactionId(), invoice.getTransactionId());
        assertEquals("LATEST-REFERENCE", invoice.getReferenceCode());
    }

    @Test
    void invoiceLeavesTransactionAndRegistrationDetailsEmptyWhenNoneExist() {
        Payment payment = savePayment("PAID", LocalDateTime.now().plusMinutes(5));

        InvoiceResponseDTO invoice = paymentService.getInvoice(user.getId(), payment.getId());

        assertEquals(payment.getId(), invoice.getPaymentId());
        assertEquals("PAID", invoice.getStatus());
        assertNull(invoice.getTransactionId());
        assertNull(invoice.getReferenceCode());
        assertNull(invoice.getRegistrationStatus());
    }

    @Test
    void webhookRejectsMissingAccountAndMalformedTransactionDate() {
        PaymentResponseDTO pending = createPayment();
        Map<String, Object> missingAccount = new HashMap<>(webhookPayload(
                pending, "TX-NO-ACCOUNT-" + UUID.randomUUID()));
        missingAccount.remove("bankAccountNumber");
        assertEquals(SePayWebhookResult.Outcome.ACCOUNT_MISMATCH,
                paymentService.processSePayWebhook(missingAccount).outcome());

        Map<String, Object> invalidDate = new HashMap<>(webhookPayload(
                pending, "TX-BAD-DATE-" + UUID.randomUUID()));
        invalidDate.put("transactionDate", "15/11/2026");
        assertEquals(SePayWebhookResult.Outcome.INVALID_TRANSACTION_DATE,
                paymentService.processSePayWebhook(invalidDate).outcome());

        assertEquals("PENDING", findPayment(pending.getId()).getStatus());
        assertEquals(0, paymentTransactionRepository.countByPayment_Id(pending.getId()));
    }

    @Test
    void webhookRejectsNegativeAndNonNumericSePayIdsAndInvalidAmounts() {
        PaymentResponseDTO pending = createPayment();
        for (String invalidId : new String[] {"-5", "abc"}) {
            Map<String, Object> payload = new HashMap<>(webhookPayload(
                    pending, "TX-ID-" + UUID.randomUUID()));
            payload.put("id", invalidId);
            assertEquals(SePayWebhookResult.Outcome.INVALID_TRANSACTION_ID,
                    paymentService.processSePayWebhook(payload).outcome(), invalidId);
        }

        String[] invalidAmounts = {"0", "-1000", "abc", " "};
        for (int i = 0; i < invalidAmounts.length; i++) {
            Map<String, Object> payload = new HashMap<>(webhookPayload(
                    pending, "TX-AMOUNT-" + UUID.randomUUID()));
            payload.put("amount", invalidAmounts[i]);
            payload.remove("transferAmount");
            assertEquals(SePayWebhookResult.Outcome.AMOUNT_MISMATCH,
                    paymentService.processSePayWebhook(payload).outcome(), invalidAmounts[i]);
        }

        Map<String, Object> missingAmount = new HashMap<>(webhookPayload(
                pending, "TX-AMOUNT-MISSING-" + UUID.randomUUID()));
        missingAmount.remove("amount");
        assertEquals(SePayWebhookResult.Outcome.AMOUNT_MISMATCH,
                paymentService.processSePayWebhook(missingAmount).outcome());
        assertEquals("PENDING", findPayment(pending.getId()).getStatus());
        assertEquals(0, paymentTransactionRepository.countByPayment_Id(pending.getId()));
    }

    @Test
    void webhookMasksAccountNumbersShorterThanFourDigitsCompletely() {
        PaymentResponseDTO pending = createPayment();
        Object target = AopTestUtils.getUltimateTargetObject(paymentService);
        Object originalAccount = ReflectionTestUtils.getField(target, "bankAccountNumber");
        try {
            ReflectionTestUtils.setField(target, "bankAccountNumber", "1234");
            Map<String, Object> payload = new HashMap<>(webhookPayload(
                    pending, "TX-SHORT-ACCOUNT-" + UUID.randomUUID()));
            payload.put("bankAccountNumber", "1234");

            assertEquals(SePayWebhookResult.Outcome.PROCESSED,
                    paymentService.processSePayWebhook(payload).outcome());
            PaymentTransaction transaction = paymentTransactionRepository
                    .findByGatewayTransactionId((String) payload.get("transactionId")).orElseThrow();
            assertEquals("****", transaction.getBankAccountNumber());
        } finally {
            ReflectionTestUtils.setField(target, "bankAccountNumber", originalAccount);
        }
    }

    @Test
    void webhookAcceptsAlternateFieldNamesNumericAccountsAndIsoDates() throws Exception {
        PaymentResponseDTO pending = createPayment();
        String transactionId = "TX-ALTERNATE-FIELDS-" + UUID.randomUUID();
        Map<String, Object> payload = new HashMap<>();
        payload.put("transactionId", transactionId);
        payload.put("description", pending.getTransferContent());
        payload.put("bankAccountNumber", 123456789);
        payload.put("direction", "INCOMING");
        payload.put("amount", "250,000");
        payload.put("transactionDate", "2026-11-15T02:00:00");

        assertEquals(SePayWebhookResult.Outcome.PROCESSED,
                paymentService.processSePayWebhook(payload).outcome());

        PaymentTransaction transaction = paymentTransactionRepository
                .findByGatewayTransactionId(transactionId).orElseThrow();
        assertEquals(LocalDateTime.of(2026, 11, 15, 2, 0), transaction.getTransactionDate());
        assertEquals(0, new BigDecimal("250000").compareTo(transaction.getAmountIn()));
        assertEquals("****6789", transaction.getBankAccountNumber());

        PaymentWebhookLog log = paymentWebhookLogRepository.findAll().stream()
                .filter(item -> transactionId.equals(item.getGatewayTransactionId()))
                .findFirst().orElseThrow();
        String encryptedAccount = readStoredJson(log.getRequestPayload())
                .path("bankAccountNumber").asText();
        assertTrue(encryptedAccount.startsWith("v1."));
        assertEquals("123456789", accountNumberCryptoService.decrypt(encryptedAccount));
    }

    @Test
    void webhookRejectsRegistrationThatIsNoLongerPendingPayment() {
        PaymentResponseDTO pending = createPayment();
        CourseRegistration registration = courseRegistrationRepository
                .findByUserIdAndCourseId(user.getId(), course.getId()).orElseThrow();
        registration.setStatus(CourseRegistration.STATUS_ACTIVE);
        courseRegistrationRepository.saveAndFlush(registration);

        SePayWebhookResult result = paymentService.processSePayWebhook(
                webhookPayload(pending, "TX-REG-ACTIVE-" + UUID.randomUUID()));

        assertEquals(SePayWebhookResult.Outcome.PAYMENT_STATE_REJECTED, result.outcome());
        assertEquals("PENDING", findPayment(pending.getId()).getStatus());
        assertEquals(0, paymentTransactionRepository.countByPayment_Id(pending.getId()));
        assertEquals(CourseRegistration.STATUS_ACTIVE, registration.getStatus());
    }

    @Test
    void successfulPaymentRedirectsToInvoiceAndShowsInvoiceDetails() throws Exception {
        PaymentResponseDTO payment = createPayment();
        Payment otherPendingPayment = savePayment("PENDING", LocalDateTime.now().plusMinutes(10));
        String transactionId = "TX-INVOICE-" + UUID.randomUUID();
        String referenceCode = "REF-" + UUID.randomUUID();
        Map<String, Object> payload = new HashMap<>(webhookPayload(payment, transactionId));
        payload.put("referenceCode", referenceCode);

        assertEquals(SePayWebhookResult.Outcome.PROCESSED,
                paymentService.processSePayWebhook(payload).outcome());
        assertEquals("PAID", findPayment(payment.getId()).getStatus());
        assertNotNull(findPayment(payment.getId()).getPaidAt());
        assertEquals("SUPERSEDED", findPayment(otherPendingPayment.getId()).getStatus());
        assertEquals(1, paymentTransactionRepository.countByPayment_Id(payment.getId()));

        mockMvc.perform(get("/payment/{paymentId}", payment.getId())
                        .with(user(user.getEmail()).roles("LEARNER")))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/invoice/" + payment.getId()));

        mockMvc.perform(get("/invoice/{paymentId}", payment.getId())
                        .with(user(user.getEmail()).roles("LEARNER")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "Thanh toán thành công. Đăng ký khóa học thành công và quyền học đã được kích hoạt.")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(payment.getOrderCode())))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(transactionId)))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(referenceCode)))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(course.getTitle())))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(user.getEmail())))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Vào học ngay")))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("Xem đơn hàng"))));
    }

    @Test
    void encryptsAccountNumberInPersistedWebhookPayloadsWithoutChangingBusinessPayload() throws Exception {
        PaymentResponseDTO pending = createPayment();
        String transactionId = "TX-ENCRYPTED-" + UUID.randomUUID();
        Map<String, Object> payload = webhookPayload(pending, transactionId);

        SePayWebhookResult result = paymentService.processSePayWebhook(payload);

        assertEquals(SePayWebhookResult.Outcome.PROCESSED, result.outcome());
        assertEquals("123456789", payload.get("bankAccountNumber"));

        PaymentTransaction transaction = paymentTransactionRepository
                .findByGatewayTransactionId(transactionId).orElseThrow();
        assertEquals("****6789", transaction.getBankAccountNumber());
        JsonNode transactionPayload = readStoredJson(transaction.getWebhookPayload());
        String encryptedTransactionAccount = transactionPayload.path("bankAccountNumber").asText();
        assertTrue(encryptedTransactionAccount.startsWith("v1."));
        assertFalse(objectMapper.writeValueAsString(transaction.getWebhookPayload()).contains("123456789"));
        assertEquals("123456789", accountNumberCryptoService.decrypt(encryptedTransactionAccount));

        PaymentWebhookLog log = paymentWebhookLogRepository.findAll().stream()
                .filter(item -> transactionId.equals(item.getGatewayTransactionId()))
                .findFirst()
                .orElseThrow();
        JsonNode requestPayload = readStoredJson(log.getRequestPayload());
        String encryptedLogAccount = requestPayload.path("bankAccountNumber").asText();
        assertTrue(encryptedLogAccount.startsWith("v1."));
        assertFalse(objectMapper.writeValueAsString(log.getRequestPayload()).contains("123456789"));
        assertEquals("123456789", accountNumberCryptoService.decrypt(encryptedLogAccount));
        assertNotEquals(encryptedTransactionAccount, encryptedLogAccount);
        assertTrue(paymentTransactionRepository.existsByGatewayTransactionId(transactionId));
        assertEquals("PAID", findPayment(pending.getId()).getStatus());
    }

    @Test
    void malformedAccountFieldIsRedactedAndCannotConfirmPayment() throws Exception {
        PaymentResponseDTO pending = createPayment();
        String transactionId = "TX-MALFORMED-ACCOUNT-" + UUID.randomUUID();
        Map<String, Object> payload = new HashMap<>(webhookPayload(pending, transactionId));
        payload.put("accountNumber", Map.of("value", "123456789"));

        SePayWebhookResult result = paymentService.processSePayWebhook(payload);

        assertEquals(SePayWebhookResult.Outcome.ACCOUNT_MISMATCH, result.outcome());
        PaymentWebhookLog log = paymentWebhookLogRepository.findAll().stream()
                .filter(item -> transactionId.equals(item.getGatewayTransactionId()))
                .findFirst()
                .orElseThrow();
        JsonNode requestPayload = readStoredJson(log.getRequestPayload());
        assertEquals("[REDACTED_INVALID_ACCOUNT_NUMBER]",
                requestPayload.path("accountNumber").asText());
        assertEquals("123456789", accountNumberCryptoService.decrypt(
                requestPayload.path("bankAccountNumber").asText()));
        assertEquals("PENDING", findPayment(pending.getId()).getStatus());
        assertEquals(0, paymentTransactionRepository.countByPayment_Id(pending.getId()));
    }

    @Test
    void rejectsWebhookWithoutValidTransactionDate() {
        PaymentResponseDTO pending = createPayment();
        Map<String, Object> payload = new HashMap<>(webhookPayload(
                pending, "TX-MISSING-DATE-" + UUID.randomUUID()));
        payload.remove("transactionDate");

        SePayWebhookResult result = paymentService.processSePayWebhook(payload);

        assertEquals(SePayWebhookResult.Outcome.INVALID_TRANSACTION_DATE, result.outcome());
        assertEquals("PENDING", findPayment(pending.getId()).getStatus());
        assertEquals(0, paymentTransactionRepository.countByPayment_Id(pending.getId()));
    }

    @Test
    void paymentResponseStillUsesConfiguredAccountAndVietQrDetailsWithoutCryptoMaterial() throws Exception {
        PaymentResponseDTO payment = createPayment();

        assertEquals("123456789", payment.getBankAccountNumber());
        assertTrue(payment.getQrCodeUrl().contains("MBBank-123456789-compact2.png"));
        assertTrue(payment.getQrCodeUrl().contains("amount=" + payment.getAmount().toPlainString()));
        assertTrue(payment.getQrCodeUrl().contains(
                "addInfo=" + URLEncoder.encode(payment.getTransferContent(), StandardCharsets.UTF_8)));

        String responseJson = objectMapper.writeValueAsString(payment);
        assertFalse(responseJson.contains(TEST_WEBHOOK_SECRET));
        assertFalse(responseJson.contains("v1."));
    }

    @Test
    void usesDiscountPriceAndKeepsThePaymentAmountAsASnapshot() {
        course.setDiscountPrice(175000.0);
        courseRepository.saveAndFlush(course);

        PaymentResponseDTO payment = createPayment();

        assertEquals(0, new BigDecimal("175000").compareTo(payment.getAmount()));
        assertEquals(0, new BigDecimal("175000").compareTo(findPayment(payment.getId()).getAmount()));

        course.setDiscountPrice(100000.0);
        courseRepository.saveAndFlush(course);
        assertEquals(0, new BigDecimal("175000").compareTo(
                paymentService.getPaymentForUser(user.getId(), payment.getId()).getAmount()));
    }

    @Test
    void checkoutUsesCurrentPriceAndSupersedesAnUnexpiredPaymentWithAnOldAmount() {
        PaymentResponseDTO oldPayment = createPayment();
        course.setDiscountPrice(100000.0);
        courseRepository.saveAndFlush(course);

        PaymentResponseDTO currentPayment = createPayment();

        assertEquals(0, new BigDecimal("100000").compareTo(currentPayment.getAmount()));
        assertEquals("SUPERSEDED", findPayment(oldPayment.getId()).getStatus());
        assertEquals("PENDING", findPayment(currentPayment.getId()).getStatus());
        assertNotEquals(oldPayment.getId(), currentPayment.getId());

        assertEquals(SePayWebhookResult.Outcome.RECONCILIATION_REQUIRED,
                paymentService.processSePayWebhook(webhookPayload(
                        oldPayment, "TX-SUPERSEDED-" + UUID.randomUUID())).outcome());
        assertEquals("RECONCILIATION_REQUIRED", findPayment(oldPayment.getId()).getStatus());
        assertEquals("PENDING", findPayment(currentPayment.getId()).getStatus());
        assertRegistrationStatus(CourseRegistration.STATUS_PENDING_PAYMENT);
    }

    @Test
    void mismatchedWebhookDetailsDoNotConfirmPaymentOrGrantAccess() {
        PaymentResponseDTO pending = createPayment();
        Map<String, Object> validPayload = webhookPayload(pending, "TX-VALIDATION-" + UUID.randomUUID());
        Map<String, Object> wrongAmount = new HashMap<>(validPayload);
        wrongAmount.put("transactionId", "TX-WRONG-AMOUNT-" + UUID.randomUUID());
        wrongAmount.put("transferAmount", pending.getAmount().add(BigDecimal.ONE));
        Map<String, Object> wrongAccount = new HashMap<>(validPayload);
        wrongAccount.put("transactionId", "TX-WRONG-ACCOUNT-" + UUID.randomUUID());
        wrongAccount.put("bankAccountNumber", "000000000");
        Map<String, Object> outgoing = new HashMap<>(validPayload);
        outgoing.put("transactionId", "TX-OUT-" + UUID.randomUUID());
        outgoing.put("direction", "OUT");
        Map<String, Object> wrongContent = new HashMap<>(validPayload);
        wrongContent.put("transactionId", "TX-WRONG-CONTENT-" + UUID.randomUUID());
        wrongContent.put("content", "UNRELATED-CONTENT");
        Map<String, Object> missingTransactionId = new HashMap<>(validPayload);
        missingTransactionId.put("transactionId", null);

        paymentService.processSePayWebhook(wrongAccount);
        paymentService.processSePayWebhook(outgoing);
        paymentService.processSePayWebhook(wrongContent);
        paymentService.processSePayWebhook(missingTransactionId);
        assertEquals(SePayWebhookResult.Outcome.RECONCILIATION_REQUIRED,
                paymentService.processSePayWebhook(wrongAmount).outcome());

        assertEquals("RECONCILIATION_REQUIRED", findPayment(pending.getId()).getStatus());
        assertRegistrationStatus(CourseRegistration.STATUS_PENDING_PAYMENT);
        assertEquals(1, paymentTransactionRepository.countByPayment_Id(pending.getId()));
    }

    @Test
    void repeatedWebhookDoesNotDuplicateTransactionOrRegistration() {
        PaymentResponseDTO payment = createPayment();
        String transactionId = "TX-" + UUID.randomUUID();
        Map<String, Object> payload = webhookPayload(payment, transactionId);

        assertEquals(SePayWebhookResult.Outcome.PROCESSED,
                paymentService.processSePayWebhook(payload).outcome());
        assertEquals(SePayWebhookResult.Outcome.DUPLICATE,
                paymentService.processSePayWebhook(payload).outcome());

        assertTrue(paymentTransactionRepository.existsByGatewayTransactionId(transactionId));
        assertEquals(1, paymentTransactionRepository.countByPayment_Id(payment.getId()));
        assertRegistrationStatus(CourseRegistration.STATUS_ACTIVE);
        assertEquals("PAID", findPayment(payment.getId()).getStatus());
        assertEquals(2, paymentWebhookLogRepository.findAll().stream()
                .filter(log -> transactionId.equals(log.getGatewayTransactionId()))
                .count());
        assertTrue(paymentWebhookLogRepository.findAll().stream()
                .anyMatch(log -> transactionId.equals(log.getGatewayTransactionId())
                        && "SUCCESS".equals(log.getProcessingStatus())));
        assertTrue(paymentWebhookLogRepository.findAll().stream()
                .anyMatch(log -> transactionId.equals(log.getGatewayTransactionId())
                        && "DUPLICATE".equals(log.getProcessingStatus())));
    }

    @Test
    void registrationWriteFailureRollsBackPaymentAndTransaction() {
        PaymentResponseDTO pending = createPayment();
        Map<String, Object> payload = webhookPayload(pending, "TX-ROLLBACK-" + UUID.randomUUID());
        doThrow(new DataIntegrityViolationException("Forced registration write failure"))
                .doCallRealMethod()
                .when(courseRegistrationService).completePaidRegistration(
                        eq(user.getId()),
                        eq(course.getId()),
                        eq(pending.getRegistrationId()),
                        eq(pending.getAmount()),
                        eq("SEPAY"));

        assertThrows(DataIntegrityViolationException.class,
                () -> paymentService.processSePayWebhook(payload));

        assertEquals("PENDING", findPayment(pending.getId()).getStatus());
        assertEquals(0, paymentTransactionRepository.countByPayment_Id(pending.getId()));
        assertRegistrationStatus(CourseRegistration.STATUS_PENDING_PAYMENT);

        assertEquals(SePayWebhookResult.Outcome.PROCESSED, paymentService.processSePayWebhook(payload).outcome());
        assertEquals("PAID", findPayment(pending.getId()).getStatus());
        assertEquals(1, paymentTransactionRepository.countByPayment_Id(pending.getId()));
        assertRegistrationStatus(CourseRegistration.STATUS_ACTIVE);
    }

    private PaymentResponseDTO createPayment() {
        return createPayment(course.getId());
    }

    private JsonNode readStoredJson(Map<String, Object> storedPayload) {
        return objectMapper.valueToTree(storedPayload);
    }

    private PaymentResponseDTO createPayment(Long targetCourseId) {
        CourseRegistration registration = courseRegistrationService.createPendingRegistration(user.getId(),
                CourseRegistrationRequest.builder()
                        .courseId(targetCourseId)
                        .paymentMethod("SEPAY")
                        .build());
        return paymentService.createPayment(user.getId(),
                PaymentRequestDTO.builder()
                        .courseId(targetCourseId)
                        .registrationId(registration.getId())
                        .paymentMethod("SEPAY")
                        .build());
    }

    private PaymentResponseDTO createAtSameTime(CountDownLatch ready, CountDownLatch start) throws Exception {
        return createAtSameTime(course.getId(), ready, start);
    }

    private PaymentResponseDTO createAtSameTime(Long targetCourseId, CountDownLatch ready, CountDownLatch start)
            throws Exception {
        ready.countDown();
        if (!start.await(5, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Timed out waiting to start concurrent payment request.");
        }
        return createPayment(targetCourseId);
    }

    private CourseRegistration ensureFreeRegistrationAtSameTime(
            Long targetCourseId, CountDownLatch ready, CountDownLatch start) throws Exception {
        ready.countDown();
        if (!start.await(5, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Timed out waiting to start concurrent free enrollment.");
        }
        return courseRegistrationService.ensureFreeRegistrationForAccess(user.getId(), targetCourseId)
                .orElseThrow();
    }

    private void processWebhookAtSameTime(
            Map<String, Object> payload, CountDownLatch ready, CountDownLatch start) {
        ready.countDown();
        try {
            if (!start.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting to start concurrent webhook.");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting to start webhook.", exception);
        }
        paymentService.processSePayWebhook(payload);
    }

    private ResultActions signedWebhook(Map<String, Object> payload) throws Exception {
        String rawBody = objectMapper.writeValueAsString(payload);
        String timestamp = Long.toString(Instant.now().getEpochSecond());
        return mockMvc.perform(post("/api/webhooks/sepay")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .header("X-SePay-Timestamp", timestamp)
                .header("X-SePay-Signature", signWebhook(timestamp, rawBody))
                .content(rawBody));
    }

    private String signWebhook(String timestamp, String rawBody) throws Exception {
        byte[] prefix = (timestamp + ".").getBytes(StandardCharsets.UTF_8);
        byte[] body = rawBody.getBytes(StandardCharsets.UTF_8);
        byte[] message = new byte[prefix.length + body.length];
        System.arraycopy(prefix, 0, message, 0, prefix.length);
        System.arraycopy(body, 0, message, prefix.length, body.length);

        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(TEST_WEBHOOK_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "sha256=" + HexFormat.of().formatHex(mac.doFinal(message));
    }

    private Map<String, Object> webhookPayload(PaymentResponseDTO payment, String transactionId) {
        return Map.of(
                "transactionId", transactionId,
                "content", payment.getTransferContent(),
                "amount", payment.getAmount(),
                "bankAccountNumber", "123456789",
                "transactionDate", "2026-11-15 02:00:00",
                "direction", "IN");
    }

    private void assertRejectedTerminalPaymentWebhook(String status) {
        PaymentResponseDTO payment = createPayment();
        setPaymentState(payment.getId(), status, LocalDateTime.now().plusMinutes(10));
        String transactionId = "TX-" + status + "-" + UUID.randomUUID();

        SePayWebhookResult result = paymentService.processSePayWebhook(
                webhookPayload(payment, transactionId));

        assertEquals(SePayWebhookResult.Outcome.PAYMENT_STATE_REJECTED, result.outcome());
        assertEquals(status, findPayment(payment.getId()).getStatus());
        assertFalse(paymentTransactionRepository.existsByGatewayTransactionId(transactionId));
        assertRegistrationStatus(CourseRegistration.STATUS_PENDING_PAYMENT);
        assertTrue(paymentWebhookLogRepository.findAll().stream()
                .anyMatch(log -> transactionId.equals(log.getGatewayTransactionId())
                        && "REJECTED".equals(log.getProcessingStatus())));
    }

    private void assertRegistrationStatus(String expectedStatus) {
        CourseRegistration registration = courseRegistrationRepository
                .findByUserIdAndCourseId(user.getId(), course.getId()).orElseThrow();
        assertEquals(expectedStatus, registration.getStatus());
    }

    private void setPaymentState(Long paymentId, String status, LocalDateTime expiresAt) {
        Payment payment = findPayment(paymentId);
        payment.setStatus(status);
        payment.setExpiresAt(expiresAt);
        paymentRepository.saveAndFlush(payment);
    }

    private Payment findPayment(Long paymentId) {
        return paymentRepository.findByIdWithUserAndCourse(paymentId).orElseThrow();
    }

    private Payment savePayment(String status, LocalDateTime expiresAt) {
        String unique = UUID.randomUUID().toString();
        return paymentRepository.saveAndFlush(Payment.builder()
                .orderCode("TEST-" + unique)
                .user(user)
                .course(course)
                .amount(new BigDecimal("250000"))
                .currency("VND")
                .paymentMethod("SEPAY")
                .status(status)
                .transferContent("TEST-TRANSFER-" + unique)
                .expiresAt(expiresAt)
                .build());
    }
}
