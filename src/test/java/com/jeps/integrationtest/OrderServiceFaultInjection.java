package com.jeps.integrationtest;

import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.order.dto.OrderDetailResponse;
import com.jeps.modules.order.dto.OrderHistoryItemResponse;
import com.jeps.modules.order.service.OrderService;
import com.jeps.modules.order.service.impl.OrderServiceImpl;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.util.List;

/**
 * Test stub around the real OrderServiceImpl. It calls the real service, except when a test asks the next
 * order insert to fail (ITC_PAY_13), which replaces "drop the order sequence" without changing the schema
 * of the shared test database.
 */
@TestConfiguration
public class OrderServiceFaultInjection {

    private static volatile boolean failNextCreate;

    public static void failNextOrderCreate() {
        failNextCreate = true;
    }

    public static void reset() {
        failNextCreate = false;
    }

    @Bean
    @Primary
    OrderService it52OrderService(OrderServiceImpl real) {
        return new OrderService() {
            @Override
            public void createForRegistration(CourseRegistration registration) {
                if (failNextCreate) {
                    failNextCreate = false;
                    throw new IllegalStateException("IT52: order insert forced to fail");
                }
                real.createForRegistration(registration);
            }

            @Override
            public List<OrderHistoryItemResponse> getOrderHistory(String userIdentifier, String statusFilter) {
                return real.getOrderHistory(userIdentifier, statusFilter);
            }

            @Override
            public OrderDetailResponse getOrderDetailByOrderNumber(String userIdentifier, String orderNumber) {
                return real.getOrderDetailByOrderNumber(userIdentifier, orderNumber);
            }

            @Override
            public OrderDetailResponse getOrderDetailById(String userIdentifier, Long orderId) {
                return real.getOrderDetailById(userIdentifier, orderId);
            }
        };
    }
}
