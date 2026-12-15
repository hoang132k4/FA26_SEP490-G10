package com.jeps.unittest;

import com.jeps.modules.coin.service.CoinService;
import com.jeps.modules.coin.service.CoinService.CheckoutCoinCalculation;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.service.CoursePriceCalculator;
import com.jeps.modules.course.service.CourseRegistrationService;
import com.jeps.modules.payment.dto.InvoiceResponseDTO;
import com.jeps.modules.payment.dto.PaymentRequestDTO;
import com.jeps.modules.payment.dto.PaymentResponseDTO;
import com.jeps.modules.payment.dto.PaymentStatusDTO;
import com.jeps.modules.payment.dto.SePayWebhookResult.Outcome;
import com.jeps.modules.payment.entity.Payment;
import com.jeps.modules.payment.entity.PaymentTransaction;
import com.jeps.modules.payment.entity.PaymentWebhookLog;
import com.jeps.modules.payment.exception.PaymentConfigurationException;
import com.jeps.modules.payment.repository.PaymentRepository;
import com.jeps.modules.payment.repository.PaymentTransactionRepository;
import com.jeps.modules.payment.repository.PaymentWebhookLogRepository;
import com.jeps.modules.payment.security.SepayAccountNumberCryptoService;
import com.jeps.modules.payment.security.SepayWebhookSignatureVerifier;
import com.jeps.modules.payment.service.PaymentOrderCodeGenerator;
import com.jeps.modules.payment.service.impl.PaymentServiceImpl;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import com.jeps.unittest.support.Fx;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Report 5.1 – sheet PaymentService. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PaymentServiceTest {

    private static final String HEX = "0123456789abcdef0123456789abcdef";
    private static final String ORDER = "JLPP" + HEX;

    @Mock PaymentRepository payments;
    @Mock PaymentTransactionRepository transactions;
    @Mock PaymentWebhookLogRepository logs;
    @Mock UserRepository users;
    @Mock CourseRegistrationService registrations;
    @Mock SepayAccountNumberCryptoService crypto;
    @Mock SepayWebhookSignatureVerifier verifier;
    @Mock PaymentOrderCodeGenerator generator;
    @Mock PlatformTransactionManager txManager;
    @Mock CoinService coinService;

    PaymentServiceImpl service;
    User user;
    Course course;
    CourseRegistration registration;
    final List<Payment> pendings = new ArrayList<>();
    final List<Payment> saved = new ArrayList<>();
    final List<PaymentTransaction> storedTx = new ArrayList<>();
    final List<PaymentWebhookLog> savedLogs = new ArrayList<>();
    final AtomicInteger codes = new AtomicInteger();

    @BeforeEach
    void setUp() {
        service = new PaymentServiceImpl(payments, transactions, logs, users, registrations, crypto, verifier,
                new CoursePriceCalculator(), generator, txManager, coinService);
        config("123456789", "MBBank", "JEPS", 15);
        when(verifier.isConfigured()).thenReturn(true);
        user = Fx.user(10, "learner@jeps.vn");
        user.setFullName("Nguyễn Văn A");
        course = Fx.course(100, "JLPT N4 Tổng hợp", "N4", "PUBLISHED");
        course.setPrice(500000.0);
        course.setDiscountPrice(350000.0);
        registration = Fx.registration(user, course, CourseRegistration.STATUS_PENDING_PAYMENT);
        registration.setId(500L);

        when(generator.generateOrderCode()).thenAnswer(i -> "JLPP" + String.format("%032x", codes.incrementAndGet()));
        when(generator.generateTransferContent(anyString())).thenAnswer(i -> i.getArgument(0));
        when(users.findByIdForUpdate(10L)).thenReturn(Optional.of(user));
        when(registrations.getPendingRegistrationForUpdate(10L, 500L)).thenReturn(registration);
        when(registrations.getRegistration(10L, 100L)).thenReturn(registration);
        when(coinService.calculateCheckout(eq(10L), any(), any())).thenAnswer(i -> {
            BigDecimal amount = i.getArgument(1);
            return new CheckoutCoinCalculation(amount, BigDecimal.ZERO, amount, 0L, BigDecimal.ONE);
        });
        when(payments.findByUser_IdAndCourse_IdAndStatusOrderByCreatedAtDesc(10L, 100L, "PENDING")).thenReturn(pendings);
        when(payments.save(any(Payment.class))).thenAnswer(i -> {
            Payment p = i.getArgument(0);
            if (p.getId() == null) p.setId(900L + saved.size());
            saved.add(p);
            return p;
        });
        when(payments.findUserIdByTransferContent(anyString())).thenReturn(Optional.empty());
        when(payments.findUserIdByOrderCode(anyString())).thenReturn(Optional.empty());
        when(payments.findByTransferContentForUpdate(anyString())).thenReturn(Optional.empty());
        when(payments.findByOrderCodeForUpdate(anyString())).thenReturn(Optional.empty());
        when(transactions.save(any(PaymentTransaction.class))).thenAnswer(i -> {
            storedTx.add(i.getArgument(0));
            return i.getArgument(0);
        });
        when(logs.save(any(PaymentWebhookLog.class))).thenAnswer(i -> {
            savedLogs.add(i.getArgument(0));
            return i.getArgument(0);
        });
        when(crypto.encrypt(anyString())).thenAnswer(i -> "ENC:" + i.getArgument(0));
        when(transactions.findByPaidAmount(anyLong(), any())).thenReturn(List.of());
        when(transactions.findFirstByPayment_IdOrderByCreatedAtDesc(anyLong())).thenReturn(Optional.empty());
    }

    private void config(String account, String code, String name, int minutes) {
        ReflectionTestUtils.setField(service, "bankAccountNumber", account);
        ReflectionTestUtils.setField(service, "bankCode", code);
        ReflectionTestUtils.setField(service, "bankAccountName", name);
        ReflectionTestUtils.setField(service, "expireMinutes", minutes);
    }

    private static PaymentRequestDTO request() {
        return PaymentRequestDTO.builder().courseId(100L).registrationId(500L).build();
    }

    private Payment payment(long id, String status, String amount, LocalDateTime expiresAt) {
        Payment p = Payment.builder().orderCode(ORDER).transferContent(ORDER).user(user).course(course)
                .amount(new BigDecimal(amount)).status(status).expiresAt(expiresAt).build();
        p.setId(id);
        return p;
    }

    private Payment owned(String status) {
        Payment p = payment(77, status, "350000", LocalDateTime.now().plusMinutes(5));
        when(payments.findByIdAndUserIdWithCourse(77L, 10L)).thenReturn(Optional.of(p));
        return p;
    }

    private static DataIntegrityViolationException sqlError(String state, int code) {
        return new DataIntegrityViolationException("constraint", new SQLException("db", state, code));
    }

    private List<Payment> created() {
        return saved.stream().filter(p -> p.getId() >= 900).toList();
    }

    // ---------- createPayment ----------

    @Test
    @DisplayName("UTC_PAYS_001 request null")
    void UTC_PAYS_001() {
        assertThatThrownBy(() -> service.createPayment(10L, null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Thiếu mã đăng ký cần thanh toán.");
    }

    @Test
    @DisplayName("UTC_PAYS_002 create payment")
    void UTC_PAYS_002() {
        LocalDateTime before = LocalDateTime.now();
        PaymentResponseDTO r = service.createPayment(10L, request());
        Payment p = created().get(0);
        assertThat(p.getOrderCode()).startsWith("JLPP").isEqualTo(p.getTransferContent());
        assertThat(p.getAmount()).isEqualByComparingTo("350000");
        assertThat(p.getCurrency()).isEqualTo("VND");
        assertThat(p.getPaymentMethod()).isEqualTo("SEPAY");
        assertThat(p.getStatus()).isEqualTo("PENDING");
        assertThat(p.getDescription()).isEqualTo("Thanh toán khóa học JLPT N4 Tổng hợp");
        assertThat(p.getExpiresAt()).isBetween(before.plusMinutes(15), LocalDateTime.now().plusMinutes(15));
        assertThat(r.getRegistrationId()).isEqualTo(500L);
        assertThat(r.getBankCode()).isEqualTo("MBBank");
        assertThat(r.getBankAccountNumber()).isEqualTo("123456789");
        assertThat(r.getBankAccountName()).isEqualTo("JEPS");
        assertThat(r.getQrCodeUrl()).startsWith("https://img.vietqr.io/image/MBBank-123456789-compact2.png?amount=350000")
                .contains("&addInfo=" + p.getTransferContent());
    }

    private void notSellable(String status) {
        course.setStatus(status);
        assertThatThrownBy(() -> service.createPayment(10L, request())).isInstanceOf(IllegalStateException.class)
                .hasMessage("Khóa học hiện không mở bán.");
    }

    private void sellable(String status) {
        course.setStatus(status);
        assertThat(service.createPayment(10L, request()).getStatus()).isEqualTo("PENDING");
        assertThat(created()).hasSize(1);
    }

    // ---------- getPaymentForUser / status / invoice ----------

    @Test
    @DisplayName("UTC_PAYS_008 payment for user")
    void UTC_PAYS_008() {
        owned("PENDING");
        PaymentResponseDTO r = service.getPaymentForUser(10L, 77L);
        assertThat(r.getId()).isEqualTo(77L);
        assertThat(r.getOrderCode()).isEqualTo(ORDER);
        assertThat(r.getRegistrationId()).isEqualTo(500L);
    }

    @Test
    @DisplayName("UTC_PAYS_009 not owned")
    void UTC_PAYS_009() {
        when(payments.findByIdAndUserIdWithCourse(77L, 10L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.getPaymentForUser(10L, 77L)).isInstanceOf(SecurityException.class)
                .hasMessage("Bạn không có quyền truy cập giao dịch này.");
    }

    @Test
    @DisplayName("UTC_PAYS_010 payment status")
    void UTC_PAYS_010() {
        Payment p = owned("PAID");
        p.setPaidAt(LocalDateTime.of(2026, 11, 15, 10, 0));
        PaymentStatusDTO s = service.getPaymentStatus(10L, 77L);
        assertThat(s.getPaymentId()).isEqualTo(77L);
        assertThat(s.getOrderCode()).isEqualTo(ORDER);
        assertThat(s.getStatus()).isEqualTo("PAID");
        assertThat(s.getAmount()).isEqualByComparingTo("350000");
        assertThat(s.getPaidAt()).isEqualTo(LocalDateTime.of(2026, 11, 15, 10, 0));
        assertThat(s.getExpiresAt()).isEqualTo(p.getExpiresAt());
        assertThat(s.getTransferContent()).isEqualTo(ORDER);
    }

    @Test
    @DisplayName("UTC_PAYS_011 status not owned")
    void UTC_PAYS_011() {
        when(payments.findByIdAndUserIdWithCourse(77L, 10L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.getPaymentStatus(10L, 77L)).isInstanceOf(SecurityException.class)
                .hasMessage("Bạn không có quyền truy cập giao dịch này.");
    }

    @Test
    @DisplayName("UTC_PAYS_012 invoice not owned")
    void UTC_PAYS_012() {
        when(payments.findByIdAndUserIdWithCourse(77L, 10L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.getInvoice(10L, 77L)).isInstanceOf(SecurityException.class)
                .hasMessage("Bạn không có quyền truy cập hóa đơn này.");
    }

    @Test
    @DisplayName("UTC_PAYS_013 invoice")
    void UTC_PAYS_013() {
        owned("PAID");
        registration.setStatus("ACTIVE");
        when(transactions.findByPaidAmount(eq(77L), any()))
                .thenReturn(List.of(PaymentTransaction.builder().gatewayTransactionId("TX-1").referenceCode("FT001").build()));
        InvoiceResponseDTO inv = service.getInvoice(10L, 77L);
        assertThat(inv.getCustomerName()).isEqualTo("Nguyễn Văn A");
        assertThat(inv.getCustomerEmail()).isEqualTo("learner@jeps.vn");
        assertThat(inv.getCourseTitle()).isEqualTo("JLPT N4 Tổng hợp");
        assertThat(inv.getAmount()).isEqualByComparingTo("350000");
        assertThat(inv.getBankName()).isEqualTo("MBBank");
        assertThat(inv.getTransactionId()).isEqualTo("TX-1");
        assertThat(inv.getReferenceCode()).isEqualTo("FT001");
        assertThat(inv.getRegistrationStatus()).isEqualTo("ACTIVE");
    }

    // ---------- processSePayWebhook ----------

    private static Map<String, Object> payload() {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("id", 123456);
        p.put("gateway", "MBBank");
        p.put("content", ORDER);
        p.put("accountNumber", "123456789");
        p.put("transferType", "in");
        p.put("transferAmount", 350000);
        p.put("transactionDate", "2026-11-15 10:00:00");
        p.put("referenceCode", "FT26319");
        return p;
    }

    private Payment webhookPayment(String status, LocalDateTime expiresAt) {
        Payment p = payment(77, status, "350000", expiresAt);
        when(payments.findUserIdByTransferContent(ORDER)).thenReturn(Optional.of(10L));
        when(payments.findByTransferContentForUpdate(ORDER)).thenReturn(Optional.of(p));
        return p;
    }

    private Payment pendingPayment() {
        return webhookPayment("PENDING", LocalDateTime.now().plusMinutes(5));
    }

    private PaymentWebhookLog lastLog() {
        return savedLogs.get(savedLogs.size() - 1);
    }

    private Outcome run(Map<String, Object> payload) {
        return service.processSePayWebhook(payload).outcome();
    }

    @Test
    @DisplayName("UTC_PAYS_014 null payload")
    void UTC_PAYS_014() {
        assertThat(service.processSePayWebhook(null).outcome()).isEqualTo(Outcome.INVALID_PAYLOAD);
        verify(logs, never()).save(any());
    }

    private void invalidId(Object id) {
        Map<String, Object> p = payload();
        p.put("id", id);
        assertThat(run(p)).isEqualTo(Outcome.INVALID_TRANSACTION_ID);
        verify(payments, never()).findUserIdByTransferContent(anyString());
        verify(payments, never()).findByTransferContentForUpdate(anyString());
    }

    @Test
    @DisplayName("UTC_PAYS_015 order code inside bank content")
    void UTC_PAYS_015() {
        Payment pay = payment(77, "PENDING", "350000", LocalDateTime.now().plusMinutes(5));
        when(payments.findUserIdByOrderCode(ORDER)).thenReturn(Optional.of(10L));
        when(payments.findByOrderCodeForUpdate(ORDER)).thenReturn(Optional.of(pay));
        Map<String, Object> p = payload();
        p.put("content", "MBVCB.123 jlpp" + HEX + " FT26319");
        assertThat(run(p)).isEqualTo(Outcome.PROCESSED);
        verify(payments).findByOrderCodeForUpdate(ORDER);
        assertThat(pay.getStatus()).isEqualTo("PAID");
    }

    private void rejectedState(String status) {
        webhookPayment(status, LocalDateTime.now().plusMinutes(5));
        assertThat(run(payload())).isEqualTo(Outcome.PAYMENT_STATE_REJECTED);
        assertThat(storedTx).isEmpty();
    }

    private void lateState(String status) {
        Payment pay = webhookPayment(status, LocalDateTime.now().plusMinutes(5));
        assertThat(run(payload())).isEqualTo(Outcome.RECONCILIATION_REQUIRED);
        assertThat(pay.getStatus()).isEqualTo("RECONCILIATION_REQUIRED");
    }

    private void badAmount(Object amount, boolean remove) {
        Payment pay = pendingPayment();
        Map<String, Object> p = payload();
        if (remove) p.remove("transferAmount"); else p.put("transferAmount", amount);
        assertThat(run(p)).isEqualTo(Outcome.AMOUNT_MISMATCH);
        assertThat(pay.getStatus()).isEqualTo("PENDING");
        assertThat(storedTx).isEmpty();
    }

    // ---------- cancelPayment ----------

    private Payment lockable(String status) {
        Payment p = payment(77, status, "350000", LocalDateTime.now().plusMinutes(5));
        when(payments.findByIdAndUserIdWithCourseForUpdate(77L, 10L)).thenReturn(Optional.of(p));
        return p;
    }

    @Test
    @DisplayName("UTC_PAYS_025 cancel")
    void UTC_PAYS_025() {
        Payment p = lockable("PENDING");
        p.setCoinReservationStatus("RESERVED");
        assertThat(service.cancelPayment(10L, 77L).getStatus()).isEqualTo("CANCELLED");
        verify(payments).saveAndFlush(p);
        verify(coinService).releasePaymentReservation(77L);
    }

    @Test
    @DisplayName("UTC_PAYS_026 cancel paid")
    void UTC_PAYS_026() {
        lockable("PAID");
        assertThatThrownBy(() -> service.cancelPayment(10L, 77L)).isInstanceOf(IllegalStateException.class)
                .hasMessage("Không thể hủy payment đã thanh toán.");
    }
}
