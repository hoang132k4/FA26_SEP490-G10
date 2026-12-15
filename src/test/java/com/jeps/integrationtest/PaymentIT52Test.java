package com.jeps.integrationtest;

import com.fasterxml.jackson.databind.JsonNode;
import com.jeps.modules.user.entity.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import com.jeps.modules.payment.service.PaymentExpiryService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Report 5.2 - sheet Payment (SePay). Data is committed and removed after each test. */
class PaymentIT52Test extends CommittedIntegrationTestBase {

    private String paymentStatus(long paymentId) {
        return jdbc.queryForObject("select status from payments where id = ?", String.class, paymentId);
    }

    private String registrationStatus(long registrationId) {
        return jdbc.queryForObject("select status from course_registrations where id = ?", String.class, registrationId);
    }

    @Test
    @DisplayName("ITC_PAY_01 Verify creating a payment for a free course is refused")
    void ITC_PAY_01() throws Exception {
        User l = newLearner();
        long free = insertCourse("IT52 Free " + uniq(), "N5", "PUBLISHED", 0);
        long reg = insertRegistration(l.getId(), free, "PENDING_PAYMENT", "SEPAY", 0);

        createPaymentApi(l, free, reg)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Khóa học miễn phí không cần tạo thanh toán."));

        assertThat(count("select count(*) from payments where user_id = ?", l.getId())).isZero();
    }

    @Test
    @DisplayName("ITC_PAY_04 Verify the payment gets a unique order code and transfer content")
    void ITC_PAY_04() throws Exception {
        long c = insertCourse("IT52 Paid " + uniq(), "N4", "PUBLISHED", 350000);
        User a = newLearner();
        User b = newLearner();
        JsonNode pa = createPayment(a, c, registerPaid(a, c));
        JsonNode pb = createPayment(b, c, registerPaid(b, c));

        Map<String, Object> rowA = jdbc.queryForMap("select order_code, transfer_content, amount from payments where id = ?",
                pa.get("id").asLong());
        Map<String, Object> rowB = jdbc.queryForMap("select order_code, transfer_content, amount from payments where id = ?",
                pb.get("id").asLong());
        assertThat(rowA.get("order_code")).isNotEqualTo(rowB.get("order_code"));
        assertThat((String) rowA.get("transfer_content")).contains((String) rowA.get("order_code"));
        assertThat((String) rowB.get("transfer_content")).contains((String) rowB.get("order_code"));
        assertThat((BigDecimal) rowA.get("amount")).isEqualByComparingTo("350000");
        assertThat((BigDecimal) rowB.get("amount")).isEqualByComparingTo("350000");
    }

    @Test
    @DisplayName("ITC_PAY_05 Verify the payment status API changes from PENDING to PAID after the webhook")
    void ITC_PAY_05() throws Exception {
        User l = newLearner();
        long c = insertCourse("IT52 Paid " + uniq(), "N4", "PUBLISHED", 200000);
        JsonNode p = createPayment(l, c, registerPaid(l, c));
        long id = p.get("id").asLong();

        mockMvc.perform(get("/api/payments/{id}/status", id).with(as(l)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));
        paySigned(p).andExpect(status().isOk());
        mockMvc.perform(get("/api/payments/{id}/status", id).with(as(l)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PAID"));
        // The checkout page reloads the payment page, which now forwards to the success invoice page.
        mockMvc.perform(get("/payment/{id}", id).with(as(l))).andExpect(redirectedUrl("/invoice/" + id));
    }

    @Test
    @DisplayName("ITC_PAY_06 Verify a learner can cancel a pending payment")
    void ITC_PAY_06() throws Exception {
        User l = newLearner();
        long c = insertCourse("IT52 Paid " + uniq(), "N4", "PUBLISHED", 200000);
        long reg = registerPaid(l, c);
        long id = createPayment(l, c, reg).get("id").asLong();

        mockMvc.perform(post("/api/payments/{id}/cancel", id).with(csrf()).with(as(l)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));

        assertThat(paymentStatus(id)).isEqualTo("CANCELLED");
        assertThat(registrationStatus(reg)).isEqualTo("PENDING_PAYMENT");
        assertThat(count("select count(*) from orders where user_id = ?", l.getId())).isZero();
        assertThat(jdbc.queryForObject("select coin_reservation_status from payments where id = ?", String.class, id))
                .isIn("NONE", "RELEASED");
    }

    @Test
    @DisplayName("ITC_PAY_07 Verify a paid payment cannot be cancelled")
    void ITC_PAY_07() throws Exception {
        User l = newLearner();
        long c = insertCourse("IT52 Paid " + uniq(), "N4", "PUBLISHED", 200000);
        JsonNode p = createPayment(l, c, registerPaid(l, c));
        long id = p.get("id").asLong();
        paySigned(p).andExpect(status().isOk());

        mockMvc.perform(post("/api/payments/{id}/cancel", id).with(csrf()).with(as(l)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Không thể hủy payment đã thanh toán."));
        assertThat(paymentStatus(id)).isEqualTo("PAID");
    }

    @Test
    @DisplayName("ITC_PAY_13 Verify the webhook creates the order and activates the registration in one transaction")
    void ITC_PAY_13() throws Exception {
        User l = newLearner();
        long c = insertCourse("IT52 Paid " + uniq(), "N4", "PUBLISHED", 200000);
        long reg = registerPaid(l, c);
        JsonNode p = createPayment(l, c, reg);
        OrderServiceFaultInjection.failNextOrderCreate();

        paySigned(p).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));

        long id = p.get("id").asLong();
        assertThat(paymentStatus(id)).isEqualTo("PENDING");
        assertThat(registrationStatus(reg)).isEqualTo("PENDING_PAYMENT");
        assertThat(count("select count(*) from orders where user_id = ?", l.getId())).isZero();
        assertThat(count("select count(*) from payment_transactions where payment_id = ?", id)).isZero();
    }

    @Test
    @DisplayName("ITC_PAY_25 Verify a webhook with a wrong signature is rejected")
    void ITC_PAY_25() throws Exception {
        User l = newLearner();
        long c = insertCourse("IT52 Paid " + uniq(), "N4", "PUBLISHED", 200000);
        JsonNode p = createPayment(l, c, registerPaid(l, c));
        String body = webhookBody(p.get("transferContent").asText(), p.get("amount").decimalValue());
        String ts = String.valueOf(Instant.now().getEpochSecond());

        sendWebhook(body, "sha256=" + "ab".repeat(32), ts)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("WEBHOOK_AUTH_FAILED"));
        assertThat(paymentStatus(p.get("id").asLong())).isEqualTo("PENDING");
    }

    @Test
    @DisplayName("ITC_PAY_29 Verify a correctly signed webhook marks the payment PAID")
    void ITC_PAY_29() throws Exception {
        User l = newLearner();
        long c = insertCourse("IT52 Paid " + uniq(), "N4", "PUBLISHED", 200000);
        long reg = registerPaid(l, c);
        JsonNode p = createPayment(l, c, reg);

        paySigned(p).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));

        assertThat(paymentStatus(p.get("id").asLong())).isEqualTo("PAID");
        assertThat(registrationStatus(reg)).isEqualTo("ACTIVE");
    }

    @Autowired
    private PaymentExpiryService paymentExpiryService;

    private long[] wallet(long userId) {
        Map<String, Object> w = jdbc.queryForMap("select (payload->>'available_balance')::bigint as available, "
                + "(payload->>'reserved_balance')::bigint as reserved from jeps_coin where record_type = 'WALLET' and user_id = ?",
                userId);
        return new long[] {((Number) w.get("available")).longValue(), ((Number) w.get("reserved")).longValue()};
    }

    private void giveCoins(long userId, long coins) {
        long walletId = Math.abs(java.util.concurrent.ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE));
        jdbc.update("""
                insert into jeps_coin (record_type, legacy_id, user_id, payload)
                values ('WALLET', ?, ?, jsonb_build_object('user_id', ?::bigint, 'version', 0, 'wallet_id', ?::bigint,
                    'created_at', now(), 'updated_at', now(), 'lifetime_spent', 0, 'lifetime_earned', ?::bigint,
                    'reserved_balance', 0, 'available_balance', ?::bigint))
                """, Long.toString(walletId), userId, userId, walletId, coins, coins);
    }

    @Test
    @DisplayName("ITC_PAY_08 Verify a learner cannot cancel another learner's payment")
    void ITC_PAY_08() throws Exception {
        long c = insertCourse("IT52 Paid " + uniq(), "N4", "PUBLISHED", 200000);
        User a = newLearner();
        User b = newLearner();
        JsonNode p = createPayment(a, c, registerPaid(a, c));
        long id = p.get("id").asLong();

        mockMvc.perform(post("/api/payments/{id}/cancel", id).with(csrf()).with(as(b)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("PAYMENT_NOT_FOUND"));
        assertThat(paymentStatus(id)).isEqualTo("PENDING");
    }

    @Test
    @DisplayName("ITC_PAY_10 Verify a webhook whose content does not match any order is recorded but not applied")
    void ITC_PAY_10() throws Exception {
        User l = newLearner();
        long c = insertCourse("IT52 Paid " + uniq(), "N4", "PUBLISHED", 200000);
        long reg = registerPaid(l, c);
        JsonNode p = createPayment(l, c, reg);
        String body = webhookBody("JEPS UNKNOWN123", p.get("amount").decimalValue());
        String ts = String.valueOf(Instant.now().getEpochSecond());

        sendWebhook(body, sign(ts, body), ts).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PAYMENT_NOT_FOUND"));

        String eventId = objectMapper.readTree(body).get("id").asText();
        Map<String, Object> log = jdbc.queryForMap(
                "select processing_status, processing_message from payment_webhook_logs where event_id = ?", eventId);
        assertThat(log.get("processing_status")).isEqualTo("REJECTED");
        assertThat(log.get("processing_message")).isEqualTo("Không tìm thấy payment cho nội dung chuyển khoản hoặc mã đơn");
        assertThat(paymentStatus(p.get("id").asLong())).isEqualTo("PENDING");
        assertThat(registrationStatus(reg)).isEqualTo("PENDING_PAYMENT");
        assertThat(count("select count(*) from orders where user_id = ?", l.getId())).isZero();
    }

    @Test
    @DisplayName("ITC_PAY_21 Verify an expired payment returns the reserved coin")
    void ITC_PAY_21() throws Exception {
        User l = newLearner();
        giveCoins(l.getId(), 1000);
        long c = insertCourse("IT52 Paid " + uniq(), "N4", "PUBLISHED", 500000);
        long reg = registerPaid(l, c);
        String body = mockMvc.perform(post("/api/payments").with(csrf()).with(as(l))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":" + c + ",\"registrationId\":" + reg + ",\"coinAmountUsed\":500}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long id = objectMapper.readTree(body).get("id").asLong();
        assertThat(wallet(l.getId())).containsExactly(500L, 500L);

        // The payment window is 15 minutes: move the payment 16 minutes back, then run the expiry job.
        jdbc.update("update payments set created_at = created_at - interval '16 minute', "
                + "expires_at = now() - interval '1 minute' where id = ?", id);
        paymentExpiryService.expirePendingPayments();

        assertThat(paymentStatus(id)).isEqualTo("EXPIRED");
        assertThat(wallet(l.getId())).containsExactly(1000L, 0L);
        assertThat(registrationStatus(reg)).isEqualTo("PENDING_PAYMENT");
    }

    @Test
    @DisplayName("ITC_PAY_26 Verify a webhook with an old timestamp is rejected")
    void ITC_PAY_26() throws Exception {
        User l = newLearner();
        long c = insertCourse("IT52 Paid " + uniq(), "N4", "PUBLISHED", 200000);
        JsonNode p = createPayment(l, c, registerPaid(l, c));
        String body = webhookBody(p.get("transferContent").asText(), p.get("amount").decimalValue());
        String old = String.valueOf(Instant.now().getEpochSecond() - 301);

        sendWebhook(body, sign(old, body), old).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("WEBHOOK_AUTH_FAILED"));
        assertThat(paymentStatus(p.get("id").asLong())).isEqualTo("PENDING");
        assertThat(count("select count(*) from payment_transactions where payment_id = ?", p.get("id").asLong())).isZero();
    }

    @Test
    @DisplayName("ITC_PAY_30 Verify a webhook with a wrong amount does not activate the registration")
    void ITC_PAY_30() throws Exception {
        User l = newLearner();
        long c = insertCourse("IT52 Paid " + uniq(), "N4", "PUBLISHED", 200000);
        long reg = registerPaid(l, c);
        JsonNode p = createPayment(l, c, reg);
        long id = p.get("id").asLong();
        String body = webhookBody(p.get("transferContent").asText(), new BigDecimal("150000"));
        String ts = String.valueOf(Instant.now().getEpochSecond());

        sendWebhook(body, sign(ts, body), ts).andExpect(status().isOk());

        assertThat(paymentStatus(id)).isEqualTo("RECONCILIATION_REQUIRED");
        assertThat(registrationStatus(reg)).isEqualTo("PENDING_PAYMENT");
        assertThat(count("select count(*) from orders where user_id = ?", l.getId())).isZero();
        assertThat(jdbc.queryForObject("select amount_in from payment_transactions where payment_id = ?", BigDecimal.class, id))
                .isEqualByComparingTo("150000");
        assertThat(jdbc.queryForObject("select processing_message from payment_webhook_logs where event_id = ?", String.class,
                objectMapper.readTree(body).get("id").asText())).isEqualTo("Số tiền giao dịch không khớp; đã ghi nhận để đối soát.");
    }

    @Test
    @DisplayName("ITC_PAY_31 Verify the same SePay transaction sent twice creates only one order")
    void ITC_PAY_31() throws Exception {
        User l = newLearner();
        long c = insertCourse("IT52 Paid " + uniq(), "N4", "PUBLISHED", 200000);
        long reg = registerPaid(l, c);
        JsonNode p = createPayment(l, c, reg);
        long id = p.get("id").asLong();
        String body = webhookBody(p.get("transferContent").asText(), p.get("amount").decimalValue());

        String ts1 = String.valueOf(Instant.now().getEpochSecond());
        sendWebhook(body, sign(ts1, body), ts1).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        String ts2 = String.valueOf(Instant.now().getEpochSecond());
        sendWebhook(body, sign(ts2, body), ts2).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));

        assertThat(paymentStatus(id)).isEqualTo("PAID");
        assertThat(registrationStatus(reg)).isEqualTo("ACTIVE");
        assertThat(count("select count(*) from orders where user_id = ?", l.getId())).isEqualTo(1);
        assertThat(count("select count(*) from payment_transactions where payment_id = ?", id)).isEqualTo(1);
        List<String> statuses = jdbc.queryForList("select processing_status from payment_webhook_logs where event_id = ? "
                + "order by id", String.class, objectMapper.readTree(body).get("id").asText());
        assertThat(statuses).containsExactly("SUCCESS", "DUPLICATE");
    }

    @Test
    @DisplayName("ITC_PAY_32 Verify a full purchase creates the order, activates the registration and opens the lessons")
    void ITC_PAY_32() throws Exception {
        User l = newLearner();
        String title = "IT52 Mua trọn " + uniq();
        long c = insertCourse(title, "N4", "PUBLISHED", 260000);
        long lesson = insertLesson(c, 1, "Chương 1", "Bài 1");
        mockMvc.perform(get("/learning/courses/{c}/lessons/{l}", c, lesson).with(as(l)))
                .andExpect(status().is3xxRedirection());

        long reg = registerPaid(l, c);
        JsonNode p = createPayment(l, c, reg);
        paySigned(p).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));

        long id = p.get("id").asLong();
        assertThat(paymentStatus(id)).isEqualTo("PAID");
        assertThat(registrationStatus(reg)).isEqualTo("ACTIVE");
        Map<String, Object> order = jdbc.queryForMap(
                "select order_id, order_number, total_amount, user_id from orders where registration_id = ?", reg);
        assertThat((String) order.get("order_number")).startsWith("ORD-");
        assertThat(((Number) order.get("user_id")).longValue()).isEqualTo(l.getId());
        assertThat((BigDecimal) order.get("total_amount")).isEqualByComparingTo("260000");
        assertThat(jdbc.queryForObject("select subtotal from order_items where order_id = ? and course_id = ?",
                BigDecimal.class, order.get("order_id"), c)).isEqualByComparingTo("260000");
        mockMvc.perform(get("/learning/courses/{c}/lessons/{l}", c, lesson).with(as(l)))
                .andExpect(status().isOk());
    }
}
