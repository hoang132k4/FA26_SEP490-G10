package com.jeps.integrationtest;

import com.fasterxml.jackson.databind.JsonNode;
import com.jeps.modules.order.dto.OrderDetailResponse;
import com.jeps.modules.order.dto.OrderHistoryItemResponse;
import com.jeps.modules.user.entity.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** Report 5.2 - sheet Order. Purchases go through checkout, the payment API and a signed SePay webhook. */
class OrderIT52Test extends CommittedIntegrationTestBase {

    /** Buys the course and returns the payment JSON. */
    private JsonNode buy(User u, long courseId) throws Exception {
        JsonNode p = createPayment(u, courseId, registerPaid(u, courseId));
        paySigned(p).andExpect(status().isOk());
        return p;
    }

    @Test
    @DisplayName("ITC_ORD_01 Verify the order history lists the learner orders newest first")
    void ITC_ORD_01() throws Exception {
        User l = newLearner();
        String t1 = "IT52 Order A " + uniq();
        String t2 = "IT52 Order B " + uniq();
        long c1 = insertCourse(t1, "N4", "PUBLISHED", 210000);
        long c2 = insertCourse(t2, "N3", "PUBLISHED", 320000);
        buy(l, c1);
        buy(l, c2);
        // The second purchase (c2) is moved two days back, so the c1 order is the newest although it has the lower id.
        int moved = jdbc.update("update orders set created_at = created_at - interval '2 day', order_date = order_date - interval '2 day' "
                + "where registration_id in (select id from course_registrations where user_id = ? and course_id = ?)", l.getId(), c2);
        assertThat(moved).isEqualTo(1);

        MvcResult r = mockMvc.perform(get("/orders").with(as(l)))
                .andExpect(status().isOk()).andExpect(view().name("pages/order/history")).andReturn();
        @SuppressWarnings("unchecked")
        List<OrderHistoryItemResponse> orders = (List<OrderHistoryItemResponse>) r.getModelAndView().getModel().get("orders");

        assertThat(orders).hasSize(2);
        assertThat(orders.get(0).getItemSummary()).contains(t1);
        assertThat(orders.get(1).getItemSummary()).contains(t2);
        assertThat(orders.get(0).getTotalAmount()).isEqualByComparingTo("210000");
        assertThat(orders.get(1).getTotalAmount()).isEqualByComparingTo("320000");
        assertThat(orders).allSatisfy(o -> assertThat(o.getOrderNumber()).startsWith("ORD-"));
    }

    @Test
    @DisplayName("ITC_ORD_03 Verify the order detail shows the same amount as the payment")
    void ITC_ORD_03() throws Exception {
        User l = newLearner();
        String title = "IT52 Discount " + uniq();
        long c = insertCourse(title, "N4", "PUBLISHED", 300000);
        jdbc.update("update courses set discount_price = 249000 where course_id = ?", c);
        JsonNode p = buy(l, c);
        String orderNumber = jdbc.queryForObject("select order_number from orders where user_id = ?", String.class, l.getId());

        MvcResult r = mockMvc.perform(get("/orders/{n}", orderNumber).with(as(l)))
                .andExpect(status().isOk()).andExpect(view().name("pages/order/detail")).andReturn();
        OrderDetailResponse order = (OrderDetailResponse) r.getModelAndView().getModel().get("order");

        BigDecimal paid = jdbc.queryForObject("select amount from payments where id = ?", BigDecimal.class, p.get("id").asLong());
        assertThat(paid).isEqualByComparingTo("249000");
        assertThat(order.getTotalAmount()).isEqualByComparingTo(paid);
        assertThat(order.getItems()).hasSize(1);
        assertThat(order.getItems().get(0).getItemName()).contains(title);
        assertThat(order.getItems().get(0).getPrice()).isEqualByComparingTo(paid);
        assertThat(order.getItems().get(0).getSubtotal()).isEqualByComparingTo(paid);
    }

    @Test
    @DisplayName("ITC_ORD_04 Verify an unknown order number shows an error")
    void ITC_ORD_04() throws Exception {
        User l = newLearner();
        mockMvc.perform(get("/orders/ORD-NOT-EXIST").with(as(l)))
                .andExpect(redirectedUrl("/orders"))
                .andExpect(flash().attribute("errorMessage", "Không tìm thấy đơn hàng: ORD-NOT-EXIST"));
    }

    @Test
    @DisplayName("ITC_ORD_05 Verify a learner cannot open the order of another learner")
    void ITC_ORD_05() throws Exception {
        User a = newLearner();
        User b = newLearner();
        long c = insertCourse("IT52 Order IDOR " + uniq(), "N4", "PUBLISHED", 230000);
        buy(a, c);
        String orderOfA = jdbc.queryForObject("select order_number from orders where user_id = ?", String.class, a.getId());

        MvcResult r = mockMvc.perform(get("/orders/{n}", orderOfA).with(as(b)))
                .andExpect(redirectedUrl("/orders"))
                .andExpect(flash().attribute("errorMessage", "Bạn không có quyền truy cập thông tin đơn hàng này."))
                .andReturn();
        assertThat(r.getModelAndView().getModel().get("order")).isNull();
        mockMvc.perform(get("/orders/{n}", orderOfA).with(as(a))).andExpect(status().isOk());
    }
}
