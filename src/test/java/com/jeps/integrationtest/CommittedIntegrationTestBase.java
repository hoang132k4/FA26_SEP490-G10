package com.jeps.integrationtest;

import com.jeps.common.constants.RoleEnum;
import com.jeps.modules.user.entity.User;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Base for the payment and order scripts. PaymentServiceImpl.createPayment runs in its own REQUIRES_NEW
 * transaction, so these tests cannot use the rollback of the test transaction: the data is committed to
 * jeps_test and every row created by the test is deleted again in {@link #cleanUp()}.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
abstract class CommittedIntegrationTestBase extends IntegrationTestBase {

    private static final AtomicLong SEPAY_ID = new AtomicLong(System.currentTimeMillis() % 1_000_000_000L * 10);

    private final List<Long> users = new ArrayList<>();
    private final List<Long> courses = new ArrayList<>();
    private final List<String> webhookIds = new ArrayList<>();

    @Autowired
    protected ObjectMapper objectMapper;

    @Value("${SEPAY_WEBHOOK_SECRET}")
    private String sepaySecret;

    @Value("${BANK_ACCOUNT_NUMBER}")
    private String bankAccount;

    @Override
    protected User newUser(RoleEnum role) {
        User u = super.newUser(role);
        users.add(u.getId());
        return u;
    }

    @Override
    protected long insertCourse(String title, String level, String status, double price) {
        long id = super.insertCourse(title, level, status, price);
        courses.add(id);
        return id;
    }

    @AfterEach
    void cleanUp() {
        OrderServiceFaultInjection.reset();
        for (String id : webhookIds) {
            jdbc.update("delete from payment_webhook_logs where gateway_transaction_id = ? or event_id = ?", id, id);
        }
        for (Long u : users) {
            jdbc.update("delete from order_items where order_id in (select order_id from orders where user_id = ?)", u);
            jdbc.update("delete from orders where user_id = ?", u);
            jdbc.update("delete from payment_transactions where payment_id in (select id from payments where user_id = ?)", u);
            jdbc.update("delete from jeps_coin where user_id = ?", u);
            jdbc.update("delete from notifications where user_id = ?", u);
            jdbc.update("delete from system_logs where user_id = ?", u);
            jdbc.update("delete from attempts where user_id = ?", u);
            jdbc.update("delete from course_registrations where user_id = ?", u);
            jdbc.update("delete from payments where user_id = ?", u);
            jdbc.update("delete from users where user_id = ?", u);
        }
        for (Long c : courses) {
            jdbc.update("delete from course_registrations where course_id = ?", c);
            jdbc.update("delete from courses where course_id = ?", c);
        }
    }

    /** Learner registers a paid course through the register form; returns the PENDING_PAYMENT registration id. */
    protected long registerPaid(User u, long courseId) throws Exception {
        var result = mockMvc.perform(post("/learning/courses/{id}/register", courseId).with(csrf()).with(as(u))
                        .param("courseId", String.valueOf(courseId))
                        .param("fullName", u.getFullName())
                        .param("email", u.getEmail())
                        .param("paymentMethod", "SEPAY")
                        .param("termsAccepted", "true"))
                .andReturn();
        String redirect = result.getResponse().getRedirectedUrl();
        if (redirect == null || !redirect.contains("registrationId=")) {
            throw new IllegalStateException("Registration did not go to checkout: " + redirect + " status="
                    + result.getResponse().getStatus() + " model="
                    + (result.getModelAndView() != null ? result.getModelAndView().getModel() : null)
                    + " ex=" + result.getResolvedException());
        }
        return Long.parseLong(redirect.substring(redirect.indexOf("registrationId=") + 15));
    }

    protected ResultActions createPaymentApi(User u, long courseId, long registrationId) throws Exception {
        return mockMvc.perform(post("/api/payments").with(csrf()).with(as(u))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"courseId\":" + courseId + ",\"registrationId\":" + registrationId + "}"));
    }

    /** Creates a payment through the API and returns its JSON. */
    protected JsonNode createPayment(User u, long courseId, long registrationId) throws Exception {
        String body = createPaymentApi(u, courseId, registrationId).andReturn().getResponse().getContentAsString();
        JsonNode json = objectMapper.readTree(body);
        if (!json.hasNonNull("id")) {
            throw new IllegalStateException("Payment was not created: " + body);
        }
        return json;
    }

    protected String webhookBody(String content, BigDecimal amount) throws Exception {
        String id = String.valueOf(SEPAY_ID.incrementAndGet());
        webhookIds.add(id);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", Long.parseLong(id));
        payload.put("gateway", "MBBank");
        payload.put("transactionDate", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        payload.put("accountNumber", bankAccount);
        payload.put("content", content);
        payload.put("transferType", "in");
        payload.put("transferAmount", amount);
        payload.put("referenceCode", "FT" + id);
        return objectMapper.writeValueAsString(payload);
    }

    protected String sign(String timestamp, String body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(sepaySecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        mac.update((timestamp + ".").getBytes(StandardCharsets.UTF_8));
        return "sha256=" + HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
    }

    protected ResultActions sendWebhook(String body, String signature, String timestamp) throws Exception {
        return mockMvc.perform(post("/api/webhooks/sepay")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-SePay-Timestamp", timestamp)
                .header("X-SePay-Signature", signature)
                .content(body));
    }

    /** Sends a correctly signed SePay webhook that pays the given payment in full. */
    protected ResultActions paySigned(JsonNode payment) throws Exception {
        String body = webhookBody(payment.get("transferContent").asText(), payment.get("amount").decimalValue());
        String ts = String.valueOf(Instant.now().getEpochSecond());
        return sendWebhook(body, sign(ts, body), ts);
    }
}
