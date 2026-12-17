package com.jeps.unittest;

import com.jeps.modules.coin.service.CoinService;
import com.jeps.modules.coin.service.CoinService.CheckoutCoinCalculation;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.service.CoursePriceCalculator;
import com.jeps.modules.course.service.CourseRegistrationService;
import com.jeps.modules.payment.dto.PaymentRequestDTO;
import com.jeps.modules.payment.dto.PaymentResponseDTO;
import com.jeps.modules.payment.dto.SePayWebhookResult.Outcome;
import com.jeps.modules.payment.entity.Payment;
import com.jeps.modules.payment.entity.PaymentTransaction;
import com.jeps.modules.payment.entity.PaymentWebhookLog;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Report 5.1 – sheet PaymentService: SePay webhook confirmation (success, duplicate, wrong account/direction/date,
 * reconciliation cases) and creating a payment (reuse, expire, coin reservation, order code retry).
 * Each test carries its report row in the "// @" lines above it.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PaymentServiceFlowTest {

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
        ReflectionTestUtils.setField(service, "bankAccountNumber", "123456789");
        ReflectionTestUtils.setField(service, "bankCode", "MBBank");
        ReflectionTestUtils.setField(service, "bankAccountName", "JEPS");
        ReflectionTestUtils.setField(service, "expireMinutes", 15);
        when(verifier.isConfigured()).thenReturn(true);
        user = Fx.user(10, "learner@jeps.vn");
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
    }

    // ---------- fixtures ----------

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

    private Payment payment(long id, String status, String amount, LocalDateTime expiresAt) {
        Payment p = Payment.builder().orderCode(ORDER).transferContent(ORDER).user(user).course(course)
                .amount(new BigDecimal(amount)).status(status).expiresAt(expiresAt).paymentMethod("SEPAY").build();
        p.setId(id);
        return p;
    }

    private Payment webhookPayment(String status, LocalDateTime expiresAt) {
        Payment p = payment(77, status, "350000", expiresAt);
        when(payments.findUserIdByTransferContent(ORDER)).thenReturn(Optional.of(10L));
        when(payments.findByTransferContentForUpdate(ORDER)).thenReturn(Optional.of(p));
        return p;
    }

    private Payment pending() {
        return webhookPayment("PENDING", LocalDateTime.now().plusMinutes(5));
    }

    private Outcome run(Map<String, Object> payload) {
        return service.processSePayWebhook(payload).outcome();
    }

    private PaymentWebhookLog lastLog() {
        return savedLogs.get(savedLogs.size() - 1);
    }

    private void neverCompleted() {
        verify(registrations, never()).completePaidRegistration(any(), any(), any(), any(), any());
        verify(coinService, never()).commitPaymentReservation(anyLong());
    }

    private static PaymentRequestDTO request() {
        return PaymentRequestDTO.builder().courseId(100L).registrationId(500L).build();
    }

    // ---------- processSePayWebhook ----------

    // @G processSePayWebhook(Map<String, Object> payload)
    // @T Normal
    // @P PENDING payment #77 (350,000 VND, expires in 5 minutes) with transfer content = order code; registration #500 PENDING_PAYMENT; older PENDING payment #78 and EXPIRED payment #79 of the same course
    // @I SePay payload: id=123456, gateway "MBBank", content = order code, accountNumber "123456789", transferType "in", transferAmount 350000, transactionDate "2026-11-15 10:00:00", referenceCode "FT26319"
    // @E Return: PROCESSED; coin reservation of #77 committed; registration completed with 350000 SEPAY; #77 PAID with paidAt; #78 and #79 SUPERSEDED and their coins released; transaction saved (amountIn 350000, account "****6789", bank "MBBank", reference "FT26319", account encrypted in stored payload); log SUCCESS "Đã xác nhận thanh toán thành công"
    @Test
    @DisplayName("UTC_PAYS_016 webhook confirms payment")
    void UTC_PAYS_016() {
        Payment pay = pending();
        Payment older = payment(78, "PENDING", "350000", LocalDateTime.now().plusMinutes(1));
        Payment expired = payment(79, "EXPIRED", "500000", LocalDateTime.now().minusDays(1));
        when(payments.findByUser_IdAndCourse_IdAndStatusInOrderByCreatedAtDesc(10L, 100L, List.of("PENDING", "EXPIRED")))
                .thenReturn(List.of(pay, older, expired));
        assertThat(run(payload())).isEqualTo(Outcome.PROCESSED);
        verify(coinService).commitPaymentReservation(77L);
        verify(registrations).completePaidRegistration(10L, 100L, 500L, new BigDecimal("350000"), "SEPAY");
        assertThat(pay.getStatus()).isEqualTo("PAID");
        assertThat(pay.getPaidAt()).isNotNull();
        assertThat(older.getStatus()).isEqualTo("SUPERSEDED");
        assertThat(expired.getStatus()).isEqualTo("SUPERSEDED");
        verify(coinService).releasePaymentReservation(78L);
        verify(coinService).releasePaymentReservation(79L);
        PaymentTransaction tx = storedTx.get(0);
        assertThat(tx.getAmountIn()).isEqualByComparingTo("350000");
        assertThat(tx.getBankAccountNumber()).isEqualTo("****6789");
        assertThat(tx.getBankBrandName()).isEqualTo("MBBank");
        assertThat(tx.getReferenceCode()).isEqualTo("FT26319");
        assertThat(tx.getGatewayTransactionId()).isEqualTo("123456");
        assertThat(tx.getWebhookPayload()).containsEntry("accountNumber", "ENC:123456789");
        assertThat(lastLog().getProcessingStatus()).isEqualTo("SUCCESS");
        assertThat(lastLog().getProcessingMessage()).isEqualTo("Đã xác nhận thanh toán thành công");
    }

    // @G processSePayWebhook(Map<String, Object> payload)
    // @T Normal
    // @P PENDING payment #77 can only be found by order code (transfer content lookup finds nothing)
    // @I payload content "MBVCB.123 " + order code in lower case + " CHUYEN TIEN", amount "350,000" (text), transactionDate "2026-11-15T10:00:00" (ISO), accountNumber 123456789 (number), bankAccountNumber 123 (number) and accountNo [1] (list)
    // @E Return: PROCESSED; payment found by order code; amount parsed as 350000; stored payload has accountNumber "ENC:123456789", bankAccountNumber "ENC:123", accountNo "[REDACTED_INVALID_ACCOUNT_NUMBER]"; transaction account "****6789"
    @Test
    @DisplayName("UTC_PAYS_017 webhook finds payment by order code in bank content")
    void UTC_PAYS_017() {
        Payment pay = payment(77, "PENDING", "350000", LocalDateTime.now().plusMinutes(5));
        when(payments.findUserIdByOrderCode(ORDER)).thenReturn(Optional.of(10L));
        when(payments.findByOrderCodeForUpdate(ORDER)).thenReturn(Optional.of(pay));
        Map<String, Object> p = payload();
        p.put("content", "MBVCB.123 " + ORDER.toLowerCase() + " CHUYEN TIEN");
        p.put("transferAmount", "350,000");
        p.put("transactionDate", "2026-11-15T10:00:00");
        p.put("accountNumber", 123456789);
        p.put("bankAccountNumber", 123);
        p.put("accountNo", List.of(1));
        assertThat(run(p)).isEqualTo(Outcome.PROCESSED);
        assertThat(pay.getStatus()).isEqualTo("PAID");
        assertThat(storedTx.get(0).getWebhookPayload()).containsEntry("accountNumber", "ENC:123456789")
                .containsEntry("bankAccountNumber", "ENC:123").containsEntry("accountNo", "[REDACTED_INVALID_ACCOUNT_NUMBER]");
        assertThat(storedTx.get(0).getBankAccountNumber()).isEqualTo("****6789");
    }

    // @G processSePayWebhook(Map<String, Object> payload)
    // @T Abnormal
    // @P PENDING payment #77 exists; transaction id 123456 was already saved
    // @I SePay payload with id=123456
    // @E Return: DUPLICATE; log "DUPLICATE" / "Giao dịch đã được xử lý"; payment stays PENDING; no transaction saved
    @Test
    @DisplayName("UTC_PAYS_018 webhook duplicate transaction")
    void UTC_PAYS_018() {
        Payment pay = pending();
        when(transactions.existsByGatewayTransactionId("123456")).thenReturn(true);
        assertThat(run(payload())).isEqualTo(Outcome.DUPLICATE);
        assertThat(lastLog().getProcessingStatus()).isEqualTo("DUPLICATE");
        assertThat(lastLog().getProcessingMessage()).isEqualTo("Giao dịch đã được xử lý");
        assertThat(pay.getStatus()).isEqualTo("PENDING");
        assertThat(storedTx).isEmpty();
        neverCompleted();
    }

    // @G processSePayWebhook(Map<String, Object> payload)
    // @T Abnormal
    // @P PENDING payment #77 exists; receiving account is "123456789"
    // @I (1) accountNumber "999999999"; (2) accountNumber missing; (3) transferType "out"; (4) transactionDate "15/11/2026"
    // @E Return: (1) ACCOUNT_MISMATCH "Tài khoản ngân hàng nhận không khớp"; (2) ACCOUNT_MISMATCH; (3) INVALID_DIRECTION "Giao dịch không phải là chuyển tiền vào"; (4) INVALID_TRANSACTION_DATE "transactionDate không hợp lệ"; payment never confirmed
    @Test
    @DisplayName("UTC_PAYS_019 webhook wrong account, direction or date")
    void UTC_PAYS_019() {
        pending();
        Map<String, Object> wrongAccount = payload();
        wrongAccount.put("accountNumber", "999999999");
        assertThat(run(wrongAccount)).isEqualTo(Outcome.ACCOUNT_MISMATCH);
        assertThat(lastLog().getProcessingMessage()).isEqualTo("Tài khoản ngân hàng nhận không khớp");
        Map<String, Object> noAccount = payload();
        noAccount.remove("accountNumber");
        assertThat(run(noAccount)).isEqualTo(Outcome.ACCOUNT_MISMATCH);
        Map<String, Object> out = payload();
        out.put("transferType", "out");
        assertThat(run(out)).isEqualTo(Outcome.INVALID_DIRECTION);
        assertThat(lastLog().getProcessingMessage()).isEqualTo("Giao dịch không phải là chuyển tiền vào");
        Map<String, Object> badDate = payload();
        badDate.put("transactionDate", "15/11/2026");
        assertThat(run(badDate)).isEqualTo(Outcome.INVALID_TRANSACTION_DATE);
        assertThat(lastLog().getProcessingMessage()).isEqualTo("transactionDate không hợp lệ");
        neverCompleted();
    }

    // @G processSePayWebhook(Map<String, Object> payload)
    // @T Abnormal
    // @P (1) No payment matches the transfer content; (2) the payment's user id is found but the payment row is not
    // @I SePay payload with content = order code
    // @E Return: (1) PAYMENT_NOT_FOUND with log "Không tìm thấy payment cho nội dung chuyển khoản hoặc mã đơn", user not locked; (2) PAYMENT_NOT_FOUND after locking user #10
    @Test
    @DisplayName("UTC_PAYS_020 webhook payment not found")
    void UTC_PAYS_020() {
        assertThat(run(payload())).isEqualTo(Outcome.PAYMENT_NOT_FOUND);
        assertThat(lastLog().getProcessingMessage()).isEqualTo("Không tìm thấy payment cho nội dung chuyển khoản hoặc mã đơn");
        verify(users, never()).findByIdForUpdate(anyLong());
        when(payments.findUserIdByTransferContent(ORDER)).thenReturn(Optional.of(10L));
        assertThat(run(payload())).isEqualTo(Outcome.PAYMENT_NOT_FOUND);
        verify(users).findByIdForUpdate(10L);
    }

    // @G processSePayWebhook(Map<String, Object> payload)
    // @T Abnormal
    // @P PENDING payment #77 exists
    // @I (1) id missing, transactionId "TX-ABC.01"; (2) id missing, transactionId "0"; (3) id missing, transactionId "bad id!"
    // @E Return: (1) passes the id check and is PROCESSED with gateway transaction id "TX-ABC.01"; (2) and (3) INVALID_TRANSACTION_ID with log "Thiếu gateway_transaction_id"
    @Test
    @DisplayName("UTC_PAYS_021 webhook fallback transaction id")
    void UTC_PAYS_021() {
        pending();
        Map<String, Object> text = payload();
        text.remove("id");
        text.put("transactionId", "TX-ABC.01");
        assertThat(run(text)).isEqualTo(Outcome.PROCESSED);
        assertThat(storedTx.get(0).getGatewayTransactionId()).isEqualTo("TX-ABC.01");
        Map<String, Object> zero = payload();
        zero.remove("id");
        zero.put("transactionId", "0");
        assertThat(run(zero)).isEqualTo(Outcome.INVALID_TRANSACTION_ID);
        Map<String, Object> bad = payload();
        bad.remove("id");
        bad.put("gatewayTransactionId", "bad id!");
        assertThat(run(bad)).isEqualTo(Outcome.INVALID_TRANSACTION_ID);
        assertThat(lastLog().getProcessingMessage()).isEqualTo("Thiếu gateway_transaction_id");
    }

    // @G processSePayWebhook(Map<String, Object> payload)
    // @T Normal
    // @P Payment #77 is already PAID
    // @I SePay payload with amount 350000
    // @E Return: RECONCILIATION_REQUIRED; the new transaction is saved; log message "Giao dịch mới đã nhận cho payment đã thanh toán; cần đối soát để tránh ghi nhận trùng."; registration not completed again
    @Test
    @DisplayName("UTC_PAYS_022 webhook for already paid payment")
    void UTC_PAYS_022() {
        Payment pay = webhookPayment("PAID", LocalDateTime.now().plusMinutes(5));
        assertThat(run(payload())).isEqualTo(Outcome.RECONCILIATION_REQUIRED);
        assertThat(storedTx).hasSize(1);
        assertThat(lastLog().getProcessingMessage())
                .isEqualTo("Giao dịch mới đã nhận cho payment đã thanh toán; cần đối soát để tránh ghi nhận trùng.");
        assertThat(pay.getStatus()).isEqualTo("PAID");
        neverCompleted();
    }

    // @G processSePayWebhook(Map<String, Object> payload)
    // @T Normal
    // @P (1) PENDING payment #77 while another payment of the same course is PAID; (2) payment #77 already RECONCILIATION_REQUIRED
    // @I SePay payload with amount 350000
    // @E Return: (1) RECONCILIATION_REQUIRED, #77 set to RECONCILIATION_REQUIRED, log "Giao dịch đã nhận nhưng đăng ký đã được thanh toán qua một payment khác; cần đối soát."; (2) RECONCILIATION_REQUIRED, log "Giao dịch bổ sung đã được ghi nhận để đối soát."; one transaction saved each time
    @Test
    @DisplayName("UTC_PAYS_023 webhook needs reconciliation")
    void UTC_PAYS_023() {
        Payment pay = pending();
        when(payments.existsByUser_IdAndCourse_IdAndStatus(10L, 100L, "PAID")).thenReturn(true);
        assertThat(run(payload())).isEqualTo(Outcome.RECONCILIATION_REQUIRED);
        assertThat(pay.getStatus()).isEqualTo("RECONCILIATION_REQUIRED");
        assertThat(lastLog().getProcessingMessage())
                .isEqualTo("Giao dịch đã nhận nhưng đăng ký đã được thanh toán qua một payment khác; cần đối soát.");
        when(payments.existsByUser_IdAndCourse_IdAndStatus(10L, 100L, "PAID")).thenReturn(false);
        Map<String, Object> second = payload();
        second.put("id", 123457);
        assertThat(run(second)).isEqualTo(Outcome.RECONCILIATION_REQUIRED);
        assertThat(lastLog().getProcessingMessage()).isEqualTo("Giao dịch bổ sung đã được ghi nhận để đối soát.");
        assertThat(storedTx).hasSize(2);
        neverCompleted();
    }

    // @G processSePayWebhook(Map<String, Object> payload)
    // @T Boundary
    // @P (1) PENDING payment #77 expired 1 minute ago; (2) PENDING payment #77 valid but registration #500 is already ACTIVE; (3) PENDING payment #77 valid, amount 350000
    // @I (1) and (2) amount 350000; (3) amount 349999
    // @E Return: (1) RECONCILIATION_REQUIRED "Giao dịch đến sau khi payment hết hạn; cần đối soát trước khi cấp quyền."; (2) PAYMENT_STATE_REJECTED "Đăng ký khóa học không còn chờ thanh toán"; (3) RECONCILIATION_REQUIRED "Số tiền giao dịch không khớp; đã ghi nhận để đối soát."; registration never completed
    @Test
    @DisplayName("UTC_PAYS_024 webhook late, registration active or wrong amount")
    void UTC_PAYS_024() {
        Payment late = webhookPayment("PENDING", LocalDateTime.now().minusMinutes(1));
        assertThat(run(payload())).isEqualTo(Outcome.RECONCILIATION_REQUIRED);
        assertThat(late.getStatus()).isEqualTo("RECONCILIATION_REQUIRED");
        assertThat(lastLog().getProcessingMessage()).isEqualTo("Giao dịch đến sau khi payment hết hạn; cần đối soát trước khi cấp quyền.");
        pending();
        registration.setStatus("ACTIVE");
        Map<String, Object> second = payload();
        second.put("id", 2);
        assertThat(run(second)).isEqualTo(Outcome.PAYMENT_STATE_REJECTED);
        assertThat(lastLog().getProcessingMessage()).isEqualTo("Đăng ký khóa học không còn chờ thanh toán");
        Payment wrongAmount = pending();
        registration.setStatus(CourseRegistration.STATUS_PENDING_PAYMENT);
        Map<String, Object> third = payload();
        third.put("id", 3);
        third.put("amount", 1);
        third.put("transferAmount", new BigDecimal("349999"));
        assertThat(run(third)).isEqualTo(Outcome.RECONCILIATION_REQUIRED);
        assertThat(wrongAmount.getStatus()).isEqualTo("RECONCILIATION_REQUIRED");
        assertThat(lastLog().getProcessingMessage()).isEqualTo("Số tiền giao dịch không khớp; đã ghi nhận để đối soát.");
        neverCompleted();
    }

    // ---------- createPayment ----------

    // @G createPayment(Long userId, PaymentRequestDTO request)
    // @T Normal
    // @P Course #100 sells at 350,000; learner #10 has: valid PENDING payment #70 of 350,000, valid PENDING payment #71 of 500,000, PENDING payment #72 that already expired
    // @I userId=10, request {courseId 100, registrationId 500}
    // @E Return: payment #70 is reused (same order code, amount 350000, QR url for MBBank account 123456789); #71 SUPERSEDED and coins released; #72 EXPIRED and coin reservation expired; no new payment created
    @Test
    @DisplayName("UTC_PAYS_003 create payment reuses valid pending one")
    void UTC_PAYS_003() {
        Payment reuse = payment(70, "PENDING", "350000", LocalDateTime.now().plusMinutes(10));
        Payment otherPrice = payment(71, "PENDING", "500000", LocalDateTime.now().plusMinutes(10));
        Payment old = payment(72, "PENDING", "350000", LocalDateTime.now().minusMinutes(1));
        pendings.addAll(List.of(reuse, otherPrice, old));
        PaymentResponseDTO r = service.createPayment(10L, request());
        assertThat(r.getId()).isEqualTo(70L);
        assertThat(r.getAmount()).isEqualByComparingTo("350000");
        assertThat(r.getQrCodeUrl()).startsWith("https://img.vietqr.io/image/MBBank-123456789-compact2.png?amount=350000");
        assertThat(otherPrice.getStatus()).isEqualTo("SUPERSEDED");
        verify(coinService).releasePaymentReservation(71L);
        assertThat(old.getStatus()).isEqualTo("EXPIRED");
        verify(coinService).expirePaymentReservation(72L);
        assertThat(saved).doesNotContain(reuse);
    }

    // @G createPayment(Long userId, PaymentRequestDTO request)
    // @T Normal
    // @P Course #100 sells at 350,000; learner #10 uses 100 coins worth 100,000 VND; no pending payment
    // @I userId=10, request {courseId 100, registrationId 500, coinAmountUsed 100, description " "}
    // @E Return: new PENDING payment of 250,000 VND (original 350,000, discount 100,000, 100 coins, reservation RESERVED), description "Thanh toán khóa học JLPT N4 Tổng hợp", expires in 15 minutes; coins reserved for the payment
    @Test
    @DisplayName("UTC_PAYS_004 create payment with coins")
    void UTC_PAYS_004() {
        when(coinService.calculateCheckout(eq(10L), any(), eq(100L))).thenReturn(new CheckoutCoinCalculation(
                new BigDecimal("350000"), new BigDecimal("100000"), new BigDecimal("250000"), 100L, new BigDecimal("1000")));
        PaymentRequestDTO req = PaymentRequestDTO.builder().courseId(100L).registrationId(500L).coinAmountUsed(100L).description(" ").build();
        PaymentResponseDTO r = service.createPayment(10L, req);
        Payment created = saved.get(0);
        assertThat(created.getAmount()).isEqualByComparingTo("250000");
        assertThat(created.getOriginalAmount()).isEqualByComparingTo("350000");
        assertThat(created.getDiscountAmount()).isEqualByComparingTo("100000");
        assertThat(created.getCoinReservationStatus()).isEqualTo("RESERVED");
        assertThat(created.getDescription()).isEqualTo("Thanh toán khóa học JLPT N4 Tổng hợp");
        assertThat(created.getExpiresAt()).isBetween(LocalDateTime.now().plusMinutes(14), LocalDateTime.now().plusMinutes(16));
        assertThat(r.getCoinAmountUsed()).isEqualTo(100L);
        verify(coinService).reserveForPayment(eq(10L), eq(created.getId()), any(), any());
    }

    // @G createPayment(Long userId, PaymentRequestDTO request)
    // @T Abnormal
    // @P Course #100 sells at 350,000
    // @I (1) coins cover the whole price (final amount 0); (2) another payment of the course is PAID; (3) course status DRAFT; (4) request courseId 999 for registration #500
    // @E Exception: (1) IllegalArgumentException "Khóa học không thể thanh toán hoàn toàn bằng Coin."; (2) IllegalStateException "Khóa học này đã được thanh toán."; (3) IllegalStateException "Khóa học hiện không mở bán."; (4) IllegalArgumentException "Khóa học không khớp với đăng ký cần thanh toán."
    @Test
    @DisplayName("UTC_PAYS_005 create payment rejected")
    void UTC_PAYS_005() {
        when(coinService.calculateCheckout(eq(10L), any(), eq(350L))).thenReturn(new CheckoutCoinCalculation(
                new BigDecimal("350000"), new BigDecimal("350000"), BigDecimal.ZERO, 350L, new BigDecimal("1000")));
        assertThatThrownBy(() -> service.createPayment(10L, PaymentRequestDTO.builder().courseId(100L).registrationId(500L).coinAmountUsed(350L).build()))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Khóa học không thể thanh toán hoàn toàn bằng Coin.");
        when(payments.existsByUser_IdAndCourse_IdAndStatus(10L, 100L, "PAID")).thenReturn(true);
        assertThatThrownBy(() -> service.createPayment(10L, request()))
                .isInstanceOf(IllegalStateException.class).hasMessage("Khóa học này đã được thanh toán.");
        course.setStatus("DRAFT");
        assertThatThrownBy(() -> service.createPayment(10L, request()))
                .isInstanceOf(IllegalStateException.class).hasMessage("Khóa học hiện không mở bán.");
        assertThatThrownBy(() -> service.createPayment(10L, PaymentRequestDTO.builder().courseId(999L).registrationId(500L).build()))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Khóa học không khớp với đăng ký cần thanh toán.");
        assertThat(saved).isEmpty();
    }

    // @G createPayment(Long userId, PaymentRequestDTO request)
    // @T Abnormal
    // @P Saving the first payment fails with a unique-key error (SQLState 23000, MySQL code 1062) because the order code already exists; the second order code is free
    // @I userId=10, request {courseId 100, registrationId 500}
    // @E Return: payment created with the second order code; 2 order codes generated
    @Test
    @DisplayName("UTC_PAYS_006 create payment retries on duplicate order code")
    void UTC_PAYS_006() {
        String first = "JLPP" + String.format("%032x", 1);
        when(payments.save(any(Payment.class)))
                .thenThrow(new DataIntegrityViolationException("dup", new SQLException("dup", "23000", 1062)))
                .thenAnswer(i -> {
                    Payment p = i.getArgument(0);
                    p.setId(950L);
                    saved.add(p);
                    return p;
                });
        when(payments.existsByOrderCode(first)).thenReturn(true);
        PaymentResponseDTO r = service.createPayment(10L, request());
        assertThat(r.getOrderCode()).isEqualTo("JLPP" + String.format("%032x", 2));
        verify(generator, times(2)).generateOrderCode();
    }

    // @G createPayment(Long userId, PaymentRequestDTO request)
    // @T Abnormal
    // @P (1) Saving fails with a unique-key error but the order code is not used (another constraint); (2) saving fails with a non-unique error (SQLState 22001)
    // @I userId=10, request {courseId 100, registrationId 500}
    // @E Exception: DataIntegrityViolationException is thrown in both cases after 1 attempt each (no retry)
    @Test
    @DisplayName("UTC_PAYS_007 create payment does not retry other errors")
    void UTC_PAYS_007() {
        when(payments.save(any(Payment.class)))
                .thenThrow(new DataIntegrityViolationException("uk", new SQLException("uk", "23505", 0)))
                .thenThrow(new DataIntegrityViolationException("long", new SQLException("long", "22001", 0)));
        assertThatThrownBy(() -> service.createPayment(10L, request())).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> service.createPayment(10L, request())).isInstanceOf(DataIntegrityViolationException.class);
        verify(generator, times(2)).generateOrderCode();
        verify(payments).existsByTransferContent(anyString());
    }
}
