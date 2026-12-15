package com.jeps.unittest;

import com.jeps.modules.order.dto.OrderDetailResponse;
import com.jeps.modules.order.dto.OrderHistoryItemResponse;
import com.jeps.modules.order.entity.Order;
import com.jeps.modules.order.entity.OrderItem;
import com.jeps.modules.order.entity.OrderStatus;
import com.jeps.modules.order.repository.OrderRepository;
import com.jeps.modules.order.service.impl.OrderServiceImpl;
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

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/** Report 5.1 – sheet OrderService (OrderServiceImpl). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class OrderServiceTest {

    private static final String EMAIL = "learner@jeps.edu.vn";
    @Mock OrderRepository orders;
    @Mock UserRepository users;
    OrderServiceImpl service;
    User learner;

    @BeforeEach
    void setUp() {
        service = new OrderServiceImpl(orders, users);
        learner = Fx.user(20, EMAIL);
        when(users.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.of(learner));
    }

    private Order order(long id, String number, OrderStatus status, String... items) {
        Order o = Order.builder().orderNumber(number).user(learner).totalAmount(BigDecimal.valueOf(500000))
                .orderStatus(status).paymentMethod("VNPAY").paymentStatus("PAID").build();
        o.setId(id);
        o.setCreatedAt(LocalDateTime.of(2026, 2, 10, 9, 30));
        long itemId = 1;
        for (String name : items) {
            OrderItem item = OrderItem.builder().courseId(itemId).itemName(name).price(BigDecimal.valueOf(250000))
                    .subtotal(BigDecimal.valueOf(250000)).build();
            item.setId(itemId++);
            o.addItem(item);
        }
        return o;
    }

    @Test
    @DisplayName("UTC_ORDER_001 history filtered COMPLETED")
    void UTC_ORDER_001() {
        when(orders.findByUserIdAndOrderStatusOrderByCreatedAtDescIdDesc(20L, OrderStatus.COMPLETED))
                .thenReturn(List.of(order(101, "ORD-20260210-001", OrderStatus.COMPLETED, "Khóa học Chinh Phục JLPT N3")));
        List<OrderHistoryItemResponse> list = service.getOrderHistory(EMAIL, "COMPLETED");
        assertThat(list).hasSize(1);
        assertThat(list.get(0).getOrderNumber()).isEqualTo("ORD-20260210-001");
    }

    @Test
    @DisplayName("UTC_ORDER_002 order detail")
    void UTC_ORDER_002() {
        when(orders.findByOrderNumberAndUserIdWithItems("ORD-20260210-001", 20L))
                .thenReturn(Optional.of(order(101, "ORD-20260210-001", OrderStatus.COMPLETED, "Khóa học Chinh Phục JLPT N3")));
        OrderDetailResponse d = service.getOrderDetailByOrderNumber(EMAIL, "ORD-20260210-001");
        assertThat(d.getOrderNumber()).isEqualTo("ORD-20260210-001");
        assertThat(d.getStatusVietnamese()).isEqualTo("Hoàn thành");
        assertThat(d.getItems()).extracting(i -> i.getItemName()).containsExactly("Khóa học Chinh Phục JLPT N3");
    }

    @Test
    @DisplayName("UTC_ORDER_003 foreign order number")
    void UTC_ORDER_003() {
        when(orders.findByOrderNumberAndUserIdWithItems("ORD-OTHER-001", 20L)).thenReturn(Optional.empty());
        when(orders.existsByOrderNumber("ORD-OTHER-001")).thenReturn(true);
        assertThatThrownBy(() -> service.getOrderDetailByOrderNumber(EMAIL, "ORD-OTHER-001"))
                .isInstanceOf(SecurityException.class).hasMessage("Bạn không có quyền truy cập thông tin đơn hàng này.");
    }

    @Test
    @DisplayName("UTC_ORDER_004 foreign order id")
    void UTC_ORDER_004() {
        when(orders.findByIdAndUserIdWithItems(888L, 20L)).thenReturn(Optional.empty());
        when(orders.existsById(888L)).thenReturn(true);
        assertThatThrownBy(() -> service.getOrderDetailById(EMAIL, 888L))
                .isInstanceOf(SecurityException.class).hasMessage("Bạn không có quyền truy cập thông tin đơn hàng này.");
    }

    @Test
    @DisplayName("UTC_ORDER_005 order by id")
    void UTC_ORDER_005() {
        when(orders.findByIdAndUserIdWithItems(101L, 20L))
                .thenReturn(Optional.of(order(101, "ORD-20260210-001", OrderStatus.COMPLETED, "A")));
        OrderDetailResponse d = service.getOrderDetailById(EMAIL, 101L);
        assertThat(d.getId()).isEqualTo(101L);
        assertThat(d.getOrderNumber()).isEqualTo("ORD-20260210-001");
    }
}
