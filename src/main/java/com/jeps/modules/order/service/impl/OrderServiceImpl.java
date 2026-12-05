package com.jeps.modules.order.service.impl;

import com.jeps.modules.course.entity.CourseRegistration;
import com.jeps.modules.order.dto.OrderDetailResponse;
import com.jeps.modules.order.dto.OrderHistoryItemResponse;
import com.jeps.modules.order.dto.OrderItemDetailResponse;
import com.jeps.modules.order.entity.Order;
import com.jeps.modules.order.entity.OrderItem;
import com.jeps.modules.order.entity.OrderStatus;
import com.jeps.modules.order.repository.OrderRepository;
import com.jeps.modules.order.service.OrderService;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderServiceImpl implements OrderService {

    private final OrderRepository orderRepository;
    private final UserRepository userRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jeps.modules.course.repository.CourseRegistrationRepository registrationRepository;

    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy/MM/dd");
    private static final DateTimeFormatter DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm");

    @Override
    @Transactional
    public void createForRegistration(CourseRegistration registration) {
        if (registration == null || registration.getId() == null
                || registration.getUser() == null || registration.getCourse() == null) {
            throw new IllegalArgumentException("Thông tin đăng ký khóa học không hợp lệ để tạo đơn hàng.");
        }

        if (orderRepository.findByRegistrationId(registration.getId()).isPresent()) {
            return;
        }

        orderRepository.save(buildOrderForRegistration(registration));
    }

    @Override
    @Transactional
    public List<OrderHistoryItemResponse> getOrderHistory(String userIdentifier, String statusFilter) {
        User user = findUserByIdentifier(userIdentifier);
        syncOrdersFromRegistrations(user);

        OrderStatus status = OrderStatus.fromString(statusFilter);
        List<Order> orders;

        if (status != null) {
            orders = orderRepository.findByUserIdAndOrderStatusOrderByCreatedAtDescIdDesc(user.getId(), status);
        } else {
            orders = orderRepository.findByUserIdOrderByCreatedAtDescIdDesc(user.getId());
        }

        return orders.stream()
                .map(this::mapToHistoryItem)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public OrderDetailResponse getOrderDetailByOrderNumber(String userIdentifier, String orderNumber) {
        User user = findUserByIdentifier(userIdentifier);

        Order order = orderRepository.findByOrderNumberAndUserIdWithItems(orderNumber.trim(), user.getId())
                .orElseGet(() -> {
                    // Check if order exists but belongs to another user (Ownership check GB-27)
                    if (orderRepository.existsByOrderNumber(orderNumber.trim())) {
                        log.warn("Security alert: User {} attempted to access foreign order {}", userIdentifier, orderNumber);
                        throw new SecurityException("Bạn không có quyền truy cập thông tin đơn hàng này.");
                    }
                    throw new IllegalArgumentException("Không tìm thấy đơn hàng: " + orderNumber);
                });

        return mapToDetailResponse(order);
    }

    @Override
    @Transactional(readOnly = true)
    public OrderDetailResponse getOrderDetailById(String userIdentifier, Long orderId) {
        User user = findUserByIdentifier(userIdentifier);

        Order order = orderRepository.findByIdAndUserIdWithItems(orderId, user.getId())
                .orElseGet(() -> {
                    if (orderRepository.existsById(orderId)) {
                        log.warn("Security alert: User {} attempted to access foreign order ID {}", userIdentifier, orderId);
                        throw new SecurityException("Bạn không có quyền truy cập thông tin đơn hàng này.");
                    }
                    throw new IllegalArgumentException("Không tìm thấy đơn hàng với mã ID: " + orderId);
                });

        return mapToDetailResponse(order);
    }

    private Order buildOrderForRegistration(CourseRegistration registration) {
        BigDecimal amount = registration.getPaidAmount() == null
                ? BigDecimal.ZERO
                : BigDecimal.valueOf(registration.getPaidAmount());
        String paymentMethod = registration.getPaymentMethod();
        if (paymentMethod == null || paymentMethod.isBlank()) {
            paymentMethod = amount.signum() == 0 ? "FREE" : "UNKNOWN";
        }

        Order order = Order.builder()
                .orderNumber("ORD-" + UUID.randomUUID())
                .registrationId(registration.getId())
                .registeredAt(registration.getRegisteredAt())
                .user(registration.getUser())
                .totalAmount(amount)
                .orderStatus(OrderStatus.COMPLETED)
                .paymentMethod(paymentMethod)
                .paymentStatus(amount.signum() == 0 ? "FREE" : "PAID")
                .build();
        order.addItem(OrderItem.builder()
                .courseId(registration.getCourse().getId())
                .itemName(registration.getCourse().getTitle())
                .price(amount)
                .quantity(1)
                .subtotal(amount)
                .build());
        if (registration.getRegisteredAt() != null) {
            order.setCreatedAt(registration.getRegisteredAt());
        }
        return order;
    }

    private boolean isSettledRegistrationEligibleForOrderSync(CourseRegistration reg) {
        if (reg == null || reg.getCourse() == null || reg.getCourse().getId() == null) {
            return false;
        }
        String status = reg.getStatus();
        return CourseRegistration.STATUS_ACTIVE.equalsIgnoreCase(status)
                || CourseRegistration.STATUS_COMPLETED.equalsIgnoreCase(status);
    }

    private void syncOrdersFromRegistrations(User user) {
        if (registrationRepository == null || user == null) {
            return;
        }
        try {
            var registrations = registrationRepository.findByUserIdWithCourse(user.getId());
            if (registrations == null || registrations.isEmpty()) {
                return;
            }

            var existingOrders = orderRepository.findByUserIdOrderByCreatedAtDescIdDesc(user.getId());
            Set<Long> orderedCourseIds = new HashSet<>();
            Set<Long> existingRegistrationIds = new HashSet<>();
            if (existingOrders != null) {
                for (Order o : existingOrders) {
                    if (o.getRegistrationId() != null) {
                        existingRegistrationIds.add(o.getRegistrationId());
                    }
                    if (o.getItems() != null) {
                        for (OrderItem item : o.getItems()) {
                            if (item.getCourseId() != null) {
                                orderedCourseIds.add(item.getCourseId());
                            }
                        }
                    }
                }
            }

            for (var reg : registrations) {
                // DEF-NFR-015 fix: never synthesize COMPLETED/PAID orders from PENDING_PAYMENT, CANCELLED, or EXPIRED registrations
                if (!isSettledRegistrationEligibleForOrderSync(reg)) {
                    continue;
                }
                Long courseId = reg.getCourse().getId();
                boolean alreadyHasOrderForReg = reg.getId() != null
                        && (existingRegistrationIds.contains(reg.getId())
                        || orderRepository.findByRegistrationId(reg.getId()).isPresent());
                if (alreadyHasOrderForReg || orderedCourseIds.contains(courseId)) {
                    continue;
                }

                Order order = buildOrderForRegistration(reg);
                orderRepository.save(order);
                orderedCourseIds.add(courseId);
                if (reg.getId() != null) {
                    existingRegistrationIds.add(reg.getId());
                }
                log.info("Synced missing order {} for user {} and settled registration {}",
                        order.getOrderNumber(), user.getId(), reg.getId());
            }
        } catch (Exception ex) {
            log.warn("Could not sync orders from course registrations: {}", ex.getMessage());
        }
    }

    private User findUserByIdentifier(String identifier) {
        if (identifier == null || identifier.isBlank()) {
            throw new IllegalArgumentException("Thông tin định danh người dùng không hợp lệ.");
        }
        return userRepository.findByEmailIgnoreCase(identifier.trim())
                .or(() -> userRepository.findByUsername(identifier.trim()))
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy thông tin tài khoản: " + identifier));
    }

    private OrderHistoryItemResponse mapToHistoryItem(Order order) {
        var registrationDate = order.getRegisteredAt() != null ? order.getRegisteredAt() : order.getCreatedAt();
        String dateFormatted = registrationDate != null
                ? registrationDate.format(DATE_FORMATTER)
                : "N/A";

        String itemSummary = "Khóa học trực tuyến";
        int itemCount = 0;
        if (order.getItems() != null && !order.getItems().isEmpty()) {
            itemCount = order.getItems().size();
            String firstItemName = order.getItems().get(0).getItemName();
            if (itemCount > 1) {
                itemSummary = firstItemName + " (+" + (itemCount - 1) + " khóa học khác)";
            } else {
                itemSummary = firstItemName;
            }
        }

        return OrderHistoryItemResponse.builder()
                .id(order.getId())
                .orderNumber(order.getOrderNumber())
                .orderDateFormatted(dateFormatted)
                .totalAmount(order.getTotalAmount())
                .totalAmountFormatted(formatCurrency(order.getTotalAmount()))
                .orderStatus(order.getOrderStatus())
                .statusVietnamese(order.getOrderStatus().getVietnameseName())
                .statusEnglish(order.getOrderStatus().getEnglishName())
                .statusBadgeClass(order.getOrderStatus().getBadgeClass())
                .itemSummary(itemSummary)
                .itemCount(itemCount)
                .build();
    }

    private OrderDetailResponse mapToDetailResponse(Order order) {
        var registrationDate = order.getRegisteredAt() != null ? order.getRegisteredAt() : order.getCreatedAt();
        String dateTimeFormatted = registrationDate != null
                ? registrationDate.format(DATE_TIME_FORMATTER)
                : "N/A";

        List<OrderItemDetailResponse> itemResponses = order.getItems() != null
                ? order.getItems().stream().map(this::mapToOrderItemDetail).collect(Collectors.toList())
                : Collections.emptyList();

        String paymentMethod = (order.getPaymentMethod() != null && !order.getPaymentMethod().isBlank())
                ? order.getPaymentMethod()
                : "Chưa có thông tin";

        String paymentStatus = (order.getPaymentStatus() != null && !order.getPaymentStatus().isBlank())
                ? order.getPaymentStatus()
                : "Chưa có thông tin";

        return OrderDetailResponse.builder()
                .id(order.getId())
                .orderNumber(order.getOrderNumber())
                .orderDateFormatted(dateTimeFormatted)
                .paymentMethod(paymentMethod)
                .paymentStatus(paymentStatus)
                .orderStatus(order.getOrderStatus())
                .statusVietnamese(order.getOrderStatus().getVietnameseName())
                .statusEnglish(order.getOrderStatus().getEnglishName())
                .statusBadgeClass(order.getOrderStatus().getBadgeClass())
                .totalAmount(order.getTotalAmount())
                .totalAmountFormatted(formatCurrency(order.getTotalAmount()))
                .items(itemResponses)
                .build();
    }

    private OrderItemDetailResponse mapToOrderItemDetail(OrderItem item) {
        return OrderItemDetailResponse.builder()
                .id(item.getId())
                .courseId(item.getCourseId())
                .itemName(item.getItemName())
                .price(item.getPrice())
                .priceFormatted(formatCurrency(item.getPrice()))
                .quantity(item.getQuantity())
                .subtotal(item.getSubtotal())
                .subtotalFormatted(formatCurrency(item.getSubtotal()))
                .build();
    }

    private String formatCurrency(BigDecimal amount) {
        if (amount == null) {
            return "0 VND";
        }
        DecimalFormatSymbols symbols = new DecimalFormatSymbols(Locale.US);
        symbols.setGroupingSeparator(',');
        DecimalFormat formatter = new DecimalFormat("#,###", symbols);
        return formatter.format(amount) + " VND";
    }
}
