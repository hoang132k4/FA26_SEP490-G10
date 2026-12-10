package com.jeps.modules.payment.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.modules.course.service.CoursePriceCalculator;
import com.jeps.modules.course.service.CourseRegistrationService;
import com.jeps.modules.payment.dto.SePayWebhookResult;
import com.jeps.modules.payment.dto.PaymentRequestDTO;
import com.jeps.modules.payment.dto.PaymentResponseDTO;
import com.jeps.modules.payment.dto.PaymentStatusDTO;
import com.jeps.modules.payment.dto.InvoiceResponseDTO;
import com.jeps.modules.payment.exception.PaymentConfigurationException;
import com.jeps.modules.payment.security.SepayWebhookRequestSizeFilter;
import com.jeps.modules.payment.security.SepayWebhookSignatureVerifier;
import com.jeps.modules.payment.service.PaymentService;
import com.jeps.modules.user.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.math.BigDecimal;
import java.util.HexFormat;

import org.mockito.ArgumentCaptor;

import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.mock;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.any;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "SEPAY_WEBHOOK_SECRET=test-only-controller-secret",
        "BANK_ACCOUNT_NUMBER=123456789"
})
class SePayWebhookSecurityIntegrationTest {

    private static final String TEST_SECRET = "test-only-controller-secret";
    private static final String RAW_BODY = """
            {
              "id": 92704,
              "gateway": "Vietcombank",
              "transactionDate": "2026-11-15 02:00:00",
              "accountNumber": "123456789",
              "content": "JLPP-TEST-CONTENT",
              "transferType": "in",
              "transferAmount": 250000,
              "referenceCode": "FT24012345678"
            }
            """;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SepayWebhookRequestSizeFilter requestSizeFilter;

    @MockBean
    private PaymentService paymentService;

    @BeforeEach
    void returnProcessedByService() {
        when(paymentService.processSePayWebhook(anyMap()))
                .thenReturn(new SePayWebhookResult(SePayWebhookResult.Outcome.PROCESSED));
    }

    @Test
    void anonymousWebhookWithoutCsrfTokenIsAcceptedWithValidSignature() throws Exception {
        String timestamp = Long.toString(Instant.now().getEpochSecond());

        mockMvc.perform(post("/api/webhooks/sepay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-SePay-Timestamp", timestamp)
                        .header("X-SePay-Signature", sign(timestamp, RAW_BODY))
                        .content(RAW_BODY))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().json("{\"success\":true}", true));

        verify(paymentService).processSePayWebhook(anyMap());
    }

    @Test
    void formWebhookVerifiesSignatureAgainstTheOriginalRawBody() throws Exception {
        String rawForm = "id=92704&gateway=Vietcombank&transactionDate=2026-11-15+02%3A00%3A00"
                + "&accountNumber=123456789&content=JLPP-TEST-CONTENT&transferType=in"
                + "&transferAmount=250000&referenceCode=FT24012345678";
        String timestamp = Long.toString(Instant.now().getEpochSecond());

        mockMvc.perform(post("/api/webhooks/sepay")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .header("X-SePay-Timestamp", timestamp)
                        .header("X-SePay-Signature", sign(timestamp, rawForm))
                        .content(rawForm))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().json("{\"success\":true}", true));

        @SuppressWarnings({"unchecked", "rawtypes"})
        ArgumentCaptor<java.util.Map<String, Object>> payload =
                (ArgumentCaptor) ArgumentCaptor.forClass(java.util.Map.class);
        verify(paymentService).processSePayWebhook(payload.capture());
        assertEquals("92704", payload.getValue().get("id"));
        assertEquals("JLPP-TEST-CONTENT", payload.getValue().get("content"));
        assertEquals("2026-11-15 02:00:00", payload.getValue().get("transactionDate"));
        assertEquals("250000", payload.getValue().get("transferAmount"));
    }

    @Test
    void acceptsPayloadBelowLimitAndVerifiesTheUnmodifiedRawBody() throws Exception {
        String rawBody = padToRequestLength(
                RAW_BODY, SepayWebhookRequestSizeFilter.MAX_REQUEST_BODY_BYTES - 1);
        String timestamp = Long.toString(Instant.now().getEpochSecond());
        assertEquals(SepayWebhookRequestSizeFilter.MAX_REQUEST_BODY_BYTES - 1,
                rawBody.getBytes(StandardCharsets.UTF_8).length);

        mockMvc.perform(post("/api/webhooks/sepay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-SePay-Timestamp", timestamp)
                        .header("X-SePay-Signature", sign(timestamp, rawBody))
                        .content(rawBody))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().json("{\"success\":true}", true));

        verify(paymentService).processSePayWebhook(anyMap());
    }

    @Test
    void rejectsOversizedPayloadWithPayloadTooLarge() throws Exception {
        String rawBody = padToRequestLength(
                RAW_BODY, SepayWebhookRequestSizeFilter.MAX_REQUEST_BODY_BYTES + 1);
        String timestamp = Long.toString(Instant.now().getEpochSecond());

        mockMvc.perform(post("/api/webhooks/sepay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-SePay-Timestamp", timestamp)
                        .header("X-SePay-Signature", sign(timestamp, rawBody))
                        .content(rawBody))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.code").value("PAYLOAD_TOO_LARGE"));

        verifyNoInteractions(paymentService);
    }

    @Test
    void requestSizeLimitDoesNotTrustDeclaredContentLength() throws Exception {
        byte[] rawBody = padToRequestLength(
                RAW_BODY, SepayWebhookRequestSizeFilter.MAX_REQUEST_BODY_BYTES + 1)
                .getBytes(StandardCharsets.UTF_8);
        MockHttpServletRequest servletRequest = new MockHttpServletRequest("POST", "/api/webhooks/sepay");
        servletRequest.setServletPath("/api/webhooks/sepay");
        servletRequest.setContent(rawBody);
        HttpServletRequest requestWithIncorrectLength = new HttpServletRequestWrapper(servletRequest) {
            @Override
            public int getContentLength() {
                return 1;
            }

            @Override
            public long getContentLengthLong() {
                return 1;
            }
        };
        MockHttpServletResponse response = new MockHttpServletResponse();

        requestSizeFilter.doFilter(requestWithIncorrectLength, response, new MockFilterChain());

        assertEquals(413, response.getStatus());
        assertTrue(response.getContentAsString().contains("PAYLOAD_TOO_LARGE"));
    }

    @Test
    void invalidSignatureIsRejectedBeforeCallingPaymentService() throws Exception {
        String timestamp = Long.toString(Instant.now().getEpochSecond());

        mockMvc.perform(post("/api/webhooks/sepay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-SePay-Timestamp", timestamp)
                        .header("X-SePay-Signature", sign(timestamp, "{}"))
                        .content(RAW_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));

        verifyNoInteractions(paymentService);
    }

    @Test
    void missingSignatureIsRejected() throws Exception {
        String timestamp = Long.toString(Instant.now().getEpochSecond());

        mockMvc.perform(post("/api/webhooks/sepay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-SePay-Timestamp", timestamp)
                        .content(RAW_BODY))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(paymentService);
    }

    @Test
    void missingTimestampIsRejected() throws Exception {
        mockMvc.perform(post("/api/webhooks/sepay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-SePay-Signature", "sha256=" + "0".repeat(64))
                        .content(RAW_BODY))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(paymentService);
    }

    @Test
    void duplicateIsAcknowledgedAsSuccessfulWithoutReportingNewProcessing() throws Exception {
        when(paymentService.processSePayWebhook(anyMap()))
                .thenReturn(new SePayWebhookResult(SePayWebhookResult.Outcome.DUPLICATE));
        String timestamp = Long.toString(Instant.now().getEpochSecond());

        mockMvc.perform(post("/api/webhooks/sepay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-SePay-Timestamp", timestamp)
                        .header("X-SePay-Signature", sign(timestamp, RAW_BODY))
                        .content(RAW_BODY))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().json("{\"success\":true}", true));
    }

    @Test
    void reconciliationRequiredTransactionIsAcknowledgedWithExactSuccessResponse() throws Exception {
        when(paymentService.processSePayWebhook(anyMap()))
                .thenReturn(new SePayWebhookResult(SePayWebhookResult.Outcome.RECONCILIATION_REQUIRED));
        String timestamp = Long.toString(Instant.now().getEpochSecond());

        mockMvc.perform(post("/api/webhooks/sepay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-SePay-Timestamp", timestamp)
                        .header("X-SePay-Signature", sign(timestamp, RAW_BODY))
                        .content(RAW_BODY))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().json("{\"success\":true}", true));
    }

    @Test
    void rejectedTransactionIsNotReportedAsSuccess() throws Exception {
        when(paymentService.processSePayWebhook(anyMap()))
                .thenReturn(new SePayWebhookResult(SePayWebhookResult.Outcome.AMOUNT_MISMATCH));
        String timestamp = Long.toString(Instant.now().getEpochSecond());

        mockMvc.perform(post("/api/webhooks/sepay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-SePay-Timestamp", timestamp)
                        .header("X-SePay-Signature", sign(timestamp, RAW_BODY))
                        .content(RAW_BODY))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("AMOUNT_MISMATCH"));
    }

    @Test
    void missingPaymentIsReportedAsNotFound() throws Exception {
        when(paymentService.processSePayWebhook(anyMap()))
                .thenReturn(new SePayWebhookResult(SePayWebhookResult.Outcome.PAYMENT_NOT_FOUND));
        String timestamp = Long.toString(Instant.now().getEpochSecond());

        mockMvc.perform(post("/api/webhooks/sepay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-SePay-Timestamp", timestamp)
                        .header("X-SePay-Signature", sign(timestamp, RAW_BODY))
                        .content(RAW_BODY))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("PAYMENT_NOT_FOUND"));
    }

    @Test
    void unexpectedServiceFailureReturnsServerErrorWithoutExceptionDetails() throws Exception {
        when(paymentService.processSePayWebhook(anyMap()))
                .thenThrow(new IllegalStateException("private diagnostic detail"));
        String timestamp = Long.toString(Instant.now().getEpochSecond());

        mockMvc.perform(post("/api/webhooks/sepay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-SePay-Timestamp", timestamp)
                        .header("X-SePay-Signature", sign(timestamp, RAW_BODY))
                        .content(RAW_BODY))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
    }

    @Test
    void malformedJsonIsRejectedBeforeCallingPaymentService() throws Exception {
        String timestamp = Long.toString(Instant.now().getEpochSecond());
        String malformed = "{";

        mockMvc.perform(post("/api/webhooks/sepay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-SePay-Timestamp", timestamp)
                        .header("X-SePay-Signature", sign(timestamp, malformed))
                        .content(malformed))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("INVALID_PAYLOAD"));

        verifyNoInteractions(paymentService);
    }

    @Test
    void duplicateFormFieldIsRejectedBeforeCallingPaymentService() throws Exception {
        String rawForm = "id=92704&id=92705";
        String timestamp = Long.toString(Instant.now().getEpochSecond());

        mockMvc.perform(post("/api/webhooks/sepay")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .header("X-SePay-Timestamp", timestamp)
                        .header("X-SePay-Signature", sign(timestamp, rawForm))
                        .content(rawForm))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PAYLOAD"));

        verifyNoInteractions(paymentService);
    }

    @Test
    void emptyWebhookObjectIsRejectedBeforeCallingPaymentService() throws Exception {
        String timestamp = Long.toString(Instant.now().getEpochSecond());
        String emptyObject = "{}";

        mockMvc.perform(post("/api/webhooks/sepay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-SePay-Timestamp", timestamp)
                        .header("X-SePay-Signature", sign(timestamp, emptyObject))
                        .content(emptyObject))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PAYLOAD"));

        verifyNoInteractions(paymentService);
    }

    @Test
    void unsupportedWebhookContentTypeIsRejectedByRequestMapping() throws Exception {
        mockMvc.perform(post("/api/webhooks/sepay")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("{\"id\":1}"))
                .andExpect(status().isUnsupportedMediaType());

        verifyNoInteractions(paymentService);
    }

    @Test
    void everyWebhookOutcomeMapsToItsDocumentedHttpStatus() throws Exception {
        reset(paymentService);
        Object[][] outcomes = {
                {SePayWebhookResult.Outcome.PROCESSED, 200},
                {SePayWebhookResult.Outcome.PROCESSED_LATE, 200},
                {SePayWebhookResult.Outcome.DUPLICATE, 200},
                {SePayWebhookResult.Outcome.RECONCILIATION_REQUIRED, 200},
                {SePayWebhookResult.Outcome.PAYMENT_NOT_FOUND, 404},
                {SePayWebhookResult.Outcome.INVALID_PAYLOAD, 400},
                {SePayWebhookResult.Outcome.INVALID_TRANSACTION_ID, 400},
                {SePayWebhookResult.Outcome.INVALID_TRANSACTION_DATE, 400},
                {SePayWebhookResult.Outcome.AMOUNT_MISMATCH, 422},
                {SePayWebhookResult.Outcome.ACCOUNT_MISMATCH, 422},
                {SePayWebhookResult.Outcome.INVALID_DIRECTION, 422},
                {SePayWebhookResult.Outcome.PAYMENT_STATE_REJECTED, 409}
        };
        String timestamp = Long.toString(Instant.now().getEpochSecond());

        for (Object[] entry : outcomes) {
            SePayWebhookResult.Outcome outcome = (SePayWebhookResult.Outcome) entry[0];
            when(paymentService.processSePayWebhook(anyMap()))
                    .thenReturn(new SePayWebhookResult(outcome));
            mockMvc.perform(post("/api/webhooks/sepay")
                            .contentType(MediaType.APPLICATION_JSON)
                            .header("X-SePay-Timestamp", timestamp)
                            .header("X-SePay-Signature", sign(timestamp, RAW_BODY))
                            .content(RAW_BODY))
                    .andExpect(status().is((Integer) entry[1]))
                    .andExpect(jsonPath("$.success").value((Integer) entry[1] == 200))
                    .andExpect((Integer) entry[1] == 200
                            ? jsonPath("$.code").doesNotExist()
                            : jsonPath("$.code").value(outcome.name()));
        }
    }

    @Test
    void invalidTransactionAndPayloadOutcomesUseClientErrorResponses() throws Exception {
        String timestamp = Long.toString(Instant.now().getEpochSecond());
        when(paymentService.processSePayWebhook(anyMap()))
                .thenReturn(new SePayWebhookResult(SePayWebhookResult.Outcome.INVALID_TRANSACTION_ID));

        mockMvc.perform(post("/api/webhooks/sepay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-SePay-Timestamp", timestamp)
                        .header("X-SePay-Signature", sign(timestamp, RAW_BODY))
                        .content(RAW_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_TRANSACTION_ID"));

        when(paymentService.processSePayWebhook(anyMap()))
                .thenReturn(new SePayWebhookResult(SePayWebhookResult.Outcome.INVALID_DIRECTION));

        mockMvc.perform(post("/api/webhooks/sepay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-SePay-Timestamp", timestamp)
                        .header("X-SePay-Signature", sign(timestamp, RAW_BODY))
                        .content(RAW_BODY))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_DIRECTION"));

        when(paymentService.processSePayWebhook(anyMap()))
                .thenReturn(new SePayWebhookResult(SePayWebhookResult.Outcome.PAYMENT_STATE_REJECTED));

        mockMvc.perform(post("/api/webhooks/sepay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-SePay-Timestamp", timestamp)
                        .header("X-SePay-Signature", sign(timestamp, RAW_BODY))
                        .content(RAW_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYMENT_STATE_REJECTED"));
    }

    @Test
    void paymentApiEndpointsRejectAnonymousRequestsAndUnownedRecords() throws Exception {
        mockMvc.perform(post("/api/payments")
                        .with(user("unknown@example.com").roles("LEARNER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"registrationId\":123}")
                        .session(new MockHttpSession()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("UNAUTHORIZED"));

        mockMvc.perform(get("/api/payments/123")
                        .with(user("unknown@example.com").roles("LEARNER"))
                        .session(new MockHttpSession()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("UNAUTHORIZED"));

        MockHttpSession session = new MockHttpSession();
        session.setAttribute("CURRENT_LEARNER_ID", 987654L);
        when(paymentService.getPaymentForUser(eq(987654L), eq(123L)))
                .thenThrow(new SecurityException("Not owned"));
        when(paymentService.getPaymentStatus(eq(987654L), eq(123L)))
                .thenThrow(new SecurityException("Not owned"));
        when(paymentService.getInvoice(eq(987654L), eq(123L)))
                .thenThrow(new SecurityException("Not owned"));

        mockMvc.perform(get("/api/payments/123").with(user("test-user").roles("LEARNER")).session(session))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("PAYMENT_NOT_FOUND"));
        mockMvc.perform(get("/api/payments/123/status").with(user("test-user").roles("LEARNER")).session(session))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("PAYMENT_NOT_FOUND"));
        mockMvc.perform(get("/api/payments/123/invoice").with(user("test-user").roles("LEARNER")).session(session))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("PAYMENT_NOT_FOUND"));
    }

    @Test
    void paymentApiMapsConfigurationAndValidationErrorsToStableResponses() throws Exception {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("CURRENT_LEARNER_ID", 987654L);

        when(paymentService.createPayment(eq(987654L), org.mockito.ArgumentMatchers.any()))
                .thenThrow(new PaymentConfigurationException("Bank configuration missing"));

        mockMvc.perform(post("/api/payments")
                        .with(user("test-user").roles("LEARNER"))
                        .with(csrf())
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"registrationId\":123}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value("PAYMENT_CONFIGURATION_UNAVAILABLE"))
                .andExpect(jsonPath("$.message").value("Bank configuration missing"));

        when(paymentService.createPayment(eq(987654L), org.mockito.ArgumentMatchers.any()))
                .thenThrow(new IllegalArgumentException("Thiếu mã đăng ký cần thanh toán."));

        mockMvc.perform(post("/api/payments")
                        .with(user("test-user").roles("LEARNER"))
                        .with(csrf())
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Thiếu mã đăng ký cần thanh toán."));
    }

    @Test
    void paymentApiCreatesWithQueryCourseIdAndReturnsOwnedDetails() throws Exception {
        Long learnerId = 987654L;
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("CURRENT_LEARNER_ID", learnerId);
        PaymentResponseDTO response = PaymentResponseDTO.builder()
                .id(123L)
                .courseId(456L)
                .registrationId(789L)
                .amount(new BigDecimal("250000"))
                .status("PENDING")
                .bankAccountNumber("123456789")
                .build();
        when(paymentService.createPayment(eq(learnerId), any(PaymentRequestDTO.class)))
                .thenReturn(response);
        when(paymentService.getPaymentForUser(learnerId, 123L)).thenReturn(response);
        when(paymentService.getPaymentStatus(learnerId, 123L)).thenReturn(PaymentStatusDTO.builder()
                .paymentId(123L).orderCode("JLPP123").status("PENDING")
                .amount(new BigDecimal("250000")).build());
        when(paymentService.getInvoice(learnerId, 123L)).thenReturn(InvoiceResponseDTO.builder()
                .paymentId(123L).status("PAID").transactionId("TX-123").build());

        mockMvc.perform(post("/api/payments")
                        .with(user("payment-test").roles("LEARNER"))
                        .with(csrf())
                        .session(session)
                        .param("courseId", "456")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"registrationId\":789}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.courseId").value(456))
                .andExpect(jsonPath("$.registrationId").value(789))
                .andExpect(jsonPath("$.bankAccountNumber").value("123456789"));

        ArgumentCaptor<PaymentRequestDTO> request = ArgumentCaptor.forClass(PaymentRequestDTO.class);
        verify(paymentService).createPayment(eq(learnerId), request.capture());
        assertEquals(456L, request.getValue().getCourseId());

        mockMvc.perform(get("/api/payments/123").with(user("payment-test").roles("LEARNER")).session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(123));
        mockMvc.perform(get("/api/payments/123/status")
                        .with(user("payment-test").roles("LEARNER")).session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentId").value(123))
                .andExpect(jsonPath("$.status").value("PENDING"));
        mockMvc.perform(get("/api/payments/123/invoice")
                        .with(user("payment-test").roles("LEARNER")).session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionId").value("TX-123"));
    }

    @Test
    void everyPaymentReadApiRequiresAnAuthenticatedLearner() throws Exception {
        mockMvc.perform(get("/api/payments/123/status").with(user("unknown@example.test").roles("LEARNER")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("UNAUTHORIZED"));
        mockMvc.perform(get("/api/payments/123/invoice").with(user("unknown@example.test").roles("LEARNER")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("UNAUTHORIZED"));
    }

    @Test
    void invoiceApiReturnsConflictWhenPaymentIsNotPaid() throws Exception {
        Long learnerId = 987654L;
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("CURRENT_LEARNER_ID", learnerId);
        when(paymentService.getInvoice(learnerId, 123L))
                .thenThrow(new IllegalStateException("Invoice is only available after payment."));

        mockMvc.perform(get("/api/payments/123/invoice")
                        .with(user("payment-test").roles("LEARNER"))
                        .session(session))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("INVOICE_NOT_AVAILABLE"));
    }

    @Test
    void invoicePageRedirectsToPaymentStatusWhenNotPaid() throws Exception {
        Long learnerId = 987654L;
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("CURRENT_LEARNER_ID", learnerId);
        when(paymentService.getInvoice(learnerId, 123L))
                .thenThrow(new IllegalStateException("Invoice is only available after payment."));

        mockMvc.perform(get("/invoice/123")
                        .with(user("payment-test").roles("LEARNER"))
                        .session(session))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/payment/123"))
                .andExpect(flash().attributeExists("paymentNotice"));
    }

    @Test
    void invoicePageReturnsNotFoundForMissingOrUnownedPayment() throws Exception {
        Long learnerId = 987654L;
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("CURRENT_LEARNER_ID", learnerId);
        when(paymentService.getInvoice(learnerId, 123L))
                .thenThrow(new SecurityException("Not found or not owned."));

        mockMvc.perform(get("/invoice/123")
                        .with(user("payment-test").roles("LEARNER"))
                        .session(session))
                .andExpect(status().isNotFound());
    }

    @Test
    void paymentPagePropagatesOwnershipFailureFromPaymentService() {
        PaymentService isolatedPaymentService = mock(PaymentService.class);
        when(isolatedPaymentService.getPaymentForUser(987654L, 123L))
                .thenThrow(new SecurityException("Not owned"));
        PaymentController controller = new PaymentController(
                isolatedPaymentService,
                mock(CourseRegistrationService.class),
                mock(UserRepository.class),
                new ObjectMapper(),
                mock(SepayWebhookSignatureVerifier.class),
                mock(CoursePriceCalculator.class));
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("CURRENT_LEARNER_ID", 987654L);

        org.springframework.web.server.ResponseStatusException ex = assertThrows(
                org.springframework.web.server.ResponseStatusException.class,
                () -> controller.paymentPage(123L, null, session, new ExtendedModelMap()));
        assertEquals(org.springframework.http.HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    private String sign(String timestamp, String rawBody) throws Exception {
        byte[] prefix = (timestamp + ".").getBytes(StandardCharsets.UTF_8);
        byte[] body = rawBody.getBytes(StandardCharsets.UTF_8);
        byte[] signedMessage = new byte[prefix.length + body.length];
        System.arraycopy(prefix, 0, signedMessage, 0, prefix.length);
        System.arraycopy(body, 0, signedMessage, prefix.length, body.length);

        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(TEST_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "sha256=" + HexFormat.of().formatHex(mac.doFinal(signedMessage));
    }

    private String padToRequestLength(String rawBody, int targetLength) {
        int currentLength = rawBody.getBytes(StandardCharsets.UTF_8).length;
        return rawBody + " ".repeat(targetLength - currentLength);
    }
}
