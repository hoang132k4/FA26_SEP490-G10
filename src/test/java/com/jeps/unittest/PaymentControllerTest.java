package com.jeps.unittest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.modules.course.entity.Course;
import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.course.service.CoursePriceCalculator;
import com.jeps.modules.course.service.CourseRegistrationService;
import com.jeps.modules.payment.controller.PaymentController;
import com.jeps.modules.payment.dto.InvoiceResponseDTO;
import com.jeps.modules.payment.dto.PaymentRequestDTO;
import com.jeps.modules.payment.dto.PaymentResponseDTO;
import com.jeps.modules.payment.dto.PaymentStatusDTO;
import com.jeps.modules.payment.dto.SePayWebhookResult;
import com.jeps.modules.payment.dto.SePayWebhookResult.Outcome;
import com.jeps.modules.payment.exception.PaymentConfigurationException;
import com.jeps.modules.payment.security.SepayWebhookSignatureVerifier;
import com.jeps.modules.payment.security.SepayWebhookSignatureVerifier.VerificationResult;
import com.jeps.modules.payment.service.PaymentService;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import com.jeps.unittest.support.Fx;
import com.jeps.unittest.support.Mvc;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** Report 5.1 – sheet PaymentController. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PaymentControllerTest {

    @Mock PaymentService paymentService;
    @Mock CourseRegistrationService registrations;
    @Mock UserRepository users;
    @Mock SepayWebhookSignatureVerifier verifier;

    PaymentController controller;
    MockMvc mvc;
    User user;
    Course course;
    CourseRegistration registration;
    final Principal learner = Fx.principal("learner@jeps.vn");

    @BeforeEach
    void setUp() {
        controller = new PaymentController(paymentService, registrations, users, new ObjectMapper(), verifier, new CoursePriceCalculator());
        mvc = Mvc.of(controller);
        user = Fx.user(10, "learner@jeps.vn");
        course = Fx.course(100, "JLPT N4 Tổng hợp", "N4", "PUBLISHED");
        course.setPrice(500000.0);
        course.setDiscountPrice(350000.0);
        registration = Fx.registration(user, course, CourseRegistration.STATUS_PENDING_PAYMENT);
        registration.setId(500L);
        when(users.findByEmailIgnoreCase(anyString())).thenReturn(Optional.empty());
        when(users.findByUsername(anyString())).thenReturn(Optional.empty());
        when(users.findByEmailIgnoreCase("learner@jeps.vn")).thenReturn(Optional.of(user));
        when(users.findById(10L)).thenReturn(Optional.of(user));
        when(registrations.getRegistrationById(10L, 500L)).thenReturn(registration);
        when(verifier.verify(any(), any(), any())).thenReturn(VerificationResult.VALID);
        when(paymentService.processSePayWebhook(anyMap())).thenReturn(new SePayWebhookResult(Outcome.PROCESSED));
    }

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b) {
        return b.principal(learner);
    }

    private static PaymentResponseDTO payment(String status, LocalDateTime expiresAt) {
        return PaymentResponseDTO.builder().id(77L).status(status).expiresAt(expiresAt).amount(new BigDecimal("350000")).build();
    }

    // ---------- checkoutPage ----------

    @Test
    @DisplayName("UTC_PAYC_001 not logged in")
    void UTC_PAYC_001() throws Exception {
        mvc.perform(get("/checkout/100")).andExpect(redirectedUrl("/auth/login?continue=/courses"));
    }

    @Test
    @DisplayName("UTC_PAYC_002 already enrolled")
    void UTC_PAYC_002() throws Exception {
        when(registrations.isUserEnrolled(10L, 100L)).thenReturn(true);
        mvc.perform(as(get("/checkout/100"))).andExpect(redirectedUrl("/courses/100"));
    }

    // ---------- createCheckout ----------

    @Test
    @DisplayName("UTC_PAYC_003 create checkout")
    void UTC_PAYC_003() throws Exception {
        when(paymentService.createPayment(eq(10L), any())).thenReturn(payment("PENDING", null));
        mvc.perform(as(post("/checkout/100").param("registrationId", "500"))).andExpect(redirectedUrl("/payment/77"));
        ArgumentCaptor<PaymentRequestDTO> req = ArgumentCaptor.forClass(PaymentRequestDTO.class);
        verify(paymentService).createPayment(eq(10L), req.capture());
        assertThat(req.getValue().getCourseId()).isEqualTo(100L);
        assertThat(req.getValue().getRegistrationId()).isEqualTo(500L);
        assertThat(req.getValue().getPaymentMethod()).isEqualTo("SEPAY");
    }

    @Test
    @DisplayName("UTC_PAYC_004 not logged in")
    void UTC_PAYC_004() throws Exception {
        mvc.perform(post("/checkout/100").param("registrationId", "500")).andExpect(redirectedUrl("/auth/login?continue=/courses"));
        verify(paymentService, never()).createPayment(any(), any());
    }

    // ---------- paymentPage / invoicePage ----------

    @Test
    @DisplayName("UTC_PAYC_005 not logged in")
    void UTC_PAYC_005() throws Exception {
        mvc.perform(get("/payment/77")).andExpect(redirectedUrl("/auth/login?continue=/payment/77"));
    }

    @Test
    @DisplayName("UTC_PAYC_006 payment page")
    void UTC_PAYC_006() throws Exception {
        LocalDateTime expires = LocalDateTime.of(2026, 12, 14, 10, 15);
        when(paymentService.getPaymentForUser(10L, 77L)).thenReturn(payment("PENDING", expires));
        long expected = expires.atZone(ZoneId.systemDefault()).plusMinutes(10).toInstant().toEpochMilli();
        mvc.perform(as(get("/payment/77"))).andExpect(view().name("pages/payment/payment"))
                .andExpect(model().attribute("paymentPollingDeadlineEpochMillis", expected));
    }

    @Test
    @DisplayName("UTC_PAYC_007 invoice page")
    void UTC_PAYC_007() throws Exception {
        InvoiceResponseDTO invoice = InvoiceResponseDTO.builder().paymentId(77L).status("PAID").build();
        when(paymentService.getInvoice(10L, 77L)).thenReturn(invoice);
        mvc.perform(as(get("/invoice/77"))).andExpect(view().name("pages/payment/invoice")).andExpect(model().attribute("invoice", invoice));
    }

    @Test
    @DisplayName("UTC_PAYC_008 invoice not paid")
    void UTC_PAYC_008() throws Exception {
        when(paymentService.getInvoice(10L, 77L))
                .thenThrow(new IllegalStateException("Hóa đơn chỉ khả dụng sau khi thanh toán thành công."));
        mvc.perform(as(get("/invoice/77"))).andExpect(redirectedUrl("/payment/77"))
                .andExpect(flash().attribute("paymentNotice", "Hóa đơn chỉ khả dụng sau khi thanh toán thành công."));
    }

    // ---------- REST API ----------

    @Test
    @DisplayName("UTC_PAYC_009 api not logged in")
    void UTC_PAYC_009() throws Exception {
        mvc.perform(post("/api/payments").contentType(MediaType.APPLICATION_JSON).content("{\"registrationId\":500}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("UTC_PAYC_010 api create")
    void UTC_PAYC_010() throws Exception {
        when(paymentService.createPayment(eq(10L), any())).thenReturn(payment("PENDING", null));
        mvc.perform(as(post("/api/payments").param("courseId", "100").contentType(MediaType.APPLICATION_JSON)
                .content("{\"registrationId\":500}"))).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(77));
        ArgumentCaptor<PaymentRequestDTO> req = ArgumentCaptor.forClass(PaymentRequestDTO.class);
        verify(paymentService).createPayment(eq(10L), req.capture());
        assertThat(req.getValue().getCourseId()).isEqualTo(100L);
    }

    @Test
    @DisplayName("UTC_PAYC_011 status api")
    void UTC_PAYC_011() throws Exception {
        when(paymentService.getPaymentStatus(10L, 77L)).thenReturn(PaymentStatusDTO.builder().paymentId(77L).status("PAID").build());
        mvc.perform(as(get("/api/payments/77/status"))).andExpect(status().isOk()).andExpect(jsonPath("$.paymentId").value(77))
                .andExpect(jsonPath("$.status").value("PAID"));
    }

    @Test
    @DisplayName("UTC_PAYC_012 status of another user")
    void UTC_PAYC_012() throws Exception {
        when(paymentService.getPaymentStatus(10L, 77L)).thenThrow(new SecurityException("x"));
        mvc.perform(as(get("/api/payments/77/status"))).andExpect(status().isNotFound()).andExpect(jsonPath("$.error").value("PAYMENT_NOT_FOUND"));
    }

    @Test
    @DisplayName("UTC_PAYC_013 payment api of another user")
    void UTC_PAYC_013() throws Exception {
        when(paymentService.getPaymentForUser(10L, 77L)).thenThrow(new SecurityException("x"));
        mvc.perform(as(get("/api/payments/77"))).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("UTC_PAYC_014 invoice api not paid")
    void UTC_PAYC_014() throws Exception {
        when(paymentService.getInvoice(10L, 77L)).thenThrow(new IllegalStateException("x"));
        mvc.perform(as(get("/api/payments/77/invoice"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("INVOICE_NOT_AVAILABLE"));
    }

    // ---------- webhook ----------

    private MockHttpServletRequestBuilder hook(String body) {
        return post("/api/webhooks/sepay").contentType(MediaType.APPLICATION_JSON).content(body)
                .header("X-SePay-Signature", "sig").header("X-SePay-Timestamp", "1700000000");
    }

    @Test
    @DisplayName("UTC_PAYC_015 secret not configured")
    void UTC_PAYC_015() throws Exception {
        when(verifier.verify(any(), any(), any())).thenReturn(VerificationResult.SECRET_NOT_CONFIGURED);
        mvc.perform(hook("{\"id\":1}")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("WEBHOOK_AUTH_NOT_CONFIGURED"));
        verify(paymentService, never()).processSePayWebhook(any());
    }

    @Test
    @DisplayName("UTC_PAYC_016 form payload")
    void UTC_PAYC_016() throws Exception {
        mvc.perform(post("/api/webhooks/sepay").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .content("id=123&content=JEPS%20ABC&transferAmount=250000")).andExpect(status().isOk());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(paymentService).processSePayWebhook(payload.capture());
        assertThat(payload.getValue()).containsEntry("id", "123").containsEntry("content", "JEPS ABC");
    }

    private void outcome(Outcome outcome, int httpStatus, boolean success) throws Exception {
        when(paymentService.processSePayWebhook(anyMap())).thenReturn(new SePayWebhookResult(outcome));
        mvc.perform(hook("{\"id\":1}")).andExpect(status().is(httpStatus)).andExpect(jsonPath("$.success").value(success));
    }

    // ---------- cancel ----------

    @Test
    @DisplayName("UTC_PAYC_017 cancel")
    void UTC_PAYC_017() throws Exception {
        when(paymentService.cancelPayment(10L, 77L)).thenReturn(payment("CANCELLED", null));
        mvc.perform(as(post("/api/payments/77/cancel"))).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.payment.status").value("CANCELLED"));
    }

    @Test
    @DisplayName("UTC_PAYC_018 cancel not logged in")
    void UTC_PAYC_018() throws Exception {
        mvc.perform(post("/api/payments/77/cancel")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error").value("UNAUTHORIZED"));
        verify(paymentService, never()).cancelPayment(anyLong(), anyLong());
    }
}
