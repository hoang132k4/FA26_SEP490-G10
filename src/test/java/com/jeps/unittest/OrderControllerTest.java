package com.jeps.unittest;

import com.jeps.modules.order.controller.OrderController;
import com.jeps.modules.order.dto.OrderDetailResponse;
import com.jeps.modules.order.dto.OrderHistoryItemResponse;
import com.jeps.modules.order.service.OrderService;
import com.jeps.unittest.support.Fx;
import com.jeps.unittest.support.Mvc;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** Report 5.1 – sheet OrderController. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class OrderControllerTest {

    private static final String EMAIL = "learner@jeps.edu.vn";
    @Mock OrderService service;
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = Mvc.of(new OrderController(service));
    }

    @Test
    @DisplayName("UTC_ORDC_001 anonymous history")
    void UTC_ORDC_001() throws Exception {
        mvc.perform(get("/orders").param("status", "ALL")).andExpect(redirectedUrl("/auth/login"));
        verify(service, never()).getOrderHistory(any(), any());
    }

    @Test
    @DisplayName("UTC_ORDC_002 completed filter")
    void UTC_ORDC_002() throws Exception {
        when(service.getOrderHistory(EMAIL, "completed"))
                .thenReturn(List.of(OrderHistoryItemResponse.builder().orderNumber("ORD-1").build()));
        mvc.perform(get("/orders").param("status", "completed").principal(Fx.principal(EMAIL)))
                .andExpect(view().name("pages/order/history")).andExpect(model().attribute("currentStatus", "COMPLETED"))
                .andExpect(model().attribute("hasOrders", true)).andExpect(model().attribute("orders", hasSize(1)));
    }

    @Test
    @DisplayName("UTC_ORDC_003 anonymous detail")
    void UTC_ORDC_003() throws Exception {
        mvc.perform(get("/orders/ORD-001")).andExpect(redirectedUrl("/auth/login"));
        verify(service, never()).getOrderDetailByOrderNumber(any(), any());
    }

    @Test
    @DisplayName("UTC_ORDC_004 order detail")
    void UTC_ORDC_004() throws Exception {
        OrderDetailResponse d = OrderDetailResponse.builder().orderNumber("ORD-20261125-001").build();
        when(service.getOrderDetailByOrderNumber(EMAIL, "ORD-20261125-001")).thenReturn(d);
        mvc.perform(get("/orders/ORD-20261125-001").principal(Fx.principal(EMAIL)))
                .andExpect(view().name("pages/order/detail")).andExpect(model().attribute("order", d));
    }
}
