package com.jeps.modules.admin.service;

import com.jeps.common.constants.RoleEnum;
import com.jeps.modules.admin.dto.UserUpdateRequest;
import com.jeps.modules.admin.entity.AdminSystemLog;
import com.jeps.modules.admin.entity.AdminUser;
import com.jeps.modules.admin.repository.AdminSystemLogRepository;
import com.jeps.modules.admin.repository.AdminUserRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

@Service
public class AdminService {

    private static final String ACTIVE_STATUS = "ACTIVE";
    private static final String INACTIVE_STATUS = "INACTIVE";
    private static final String PAYMENT_TEST_USERNAME_PATTERN = "payment-%";
    private static final String PAYMENT_TEST_EMAIL_PATTERN = "payment-%@example.test";

    private final AdminUserRepository userRepository;
    private final AdminSystemLogRepository systemLogRepository;

    public AdminService(
            AdminUserRepository userRepository,
            AdminSystemLogRepository systemLogRepository) {
        this.userRepository = userRepository;
        this.systemLogRepository = systemLogRepository;
    }

    @Transactional(readOnly = true)
    public long getTotalUsers() {
        return userRepository.count();
    }

    @Transactional(readOnly = true)
    public long getActiveUsers() {
        return userRepository.countByDisplayStatus(ACTIVE_STATUS);
    }

    @Transactional(readOnly = true)
    public long getInactiveUsers() {
        return userRepository.countByDisplayStatus(INACTIVE_STATUS);
    }

    @Transactional(readOnly = true)
    public Page<AdminUser> searchUsers(String keyword, String role, String status, Pageable pageable) {
        String normalizedKeyword = normalizeFilter(keyword);
        String normalizedRole = normalizeFilter(role);
        String normalizedStatus = normalizeFilter(status);

        Specification<AdminUser> specification = (root, query, criteriaBuilder) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(criteriaBuilder.not(criteriaBuilder.and(
                    criteriaBuilder.like(
                            criteriaBuilder.lower(criteriaBuilder.coalesce(root.get("username"), "")),
                            PAYMENT_TEST_USERNAME_PATTERN),
                    criteriaBuilder.like(
                            criteriaBuilder.lower(criteriaBuilder.coalesce(root.get("email"), "")),
                            PAYMENT_TEST_EMAIL_PATTERN))));
            if (normalizedRole != null) {
                predicates.add(criteriaBuilder.equal(
                        criteriaBuilder.upper(root.get("role")), normalizedRole.toUpperCase(Locale.ROOT)));
            }
            if (normalizedStatus != null) {
                predicates.add(criteriaBuilder.equal(
                        criteriaBuilder.upper(criteriaBuilder.coalesce(
                                root.get("accountStatus"), root.get("legacyStatus"))),
                        normalizedStatus.toUpperCase(Locale.ROOT)));
            }
            if (normalizedKeyword != null) {
                String pattern = "%" + normalizedKeyword.toLowerCase(Locale.ROOT) + "%";
                predicates.add(criteriaBuilder.or(
                        criteriaBuilder.like(criteriaBuilder.lower(root.get("fullName")), pattern),
                        criteriaBuilder.like(criteriaBuilder.lower(root.get("username")), pattern),
                        criteriaBuilder.like(criteriaBuilder.lower(root.get("email")), pattern)));
            }
            return criteriaBuilder.and(predicates.toArray(Predicate[]::new));
        };

        return userRepository.findAll(specification, pageable);
    }

    @Transactional(readOnly = true)
    public AdminUser getUser(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy người dùng."));
    }

    @Transactional
    public void updateUser(Long userId, UserUpdateRequest request, String ipAddress) {
        AdminUser user = getUser(userId);
        RoleEnum requestedRole = request.getRole();
        if (requestedRole != RoleEnum.LEARNER && requestedRole != RoleEnum.MANAGER
                && !(requestedRole == RoleEnum.ADMIN && "ADMIN".equalsIgnoreCase(user.getRole()))) {
            throw new IllegalArgumentException("Vai trò chỉ được phép là LEARNER hoặc MANAGER.");
        }

        user.setRole(request.getRole().name());
        String normalizedStatus = normalizeStatus(request.getAccountStatus());
        user.setAccountStatus(normalizedStatus);
        if (INACTIVE_STATUS.equals(normalizedStatus)) {
            if (user.getLegacyStatus() == null || ACTIVE_STATUS.equalsIgnoreCase(user.getLegacyStatus())) {
                user.setLegacyStatus("DISABLED");
            }
        } else if (ACTIVE_STATUS.equals(normalizedStatus)) {
            String legacy = user.getLegacyStatus() == null ? "" : user.getLegacyStatus().trim();
            if (legacy.isEmpty() || "DISABLED".equalsIgnoreCase(legacy)
                    || INACTIVE_STATUS.equalsIgnoreCase(legacy) || "LOCKED".equalsIgnoreCase(legacy)) {
                user.setLegacyStatus(ACTIVE_STATUS);
            }
        }
        user.setUpdatedAt(Instant.now());
        userRepository.save(user);

        AdminSystemLog log = new AdminSystemLog();
        log.setLogType("ADMIN");
        log.setActionPerformed("USER_UPDATED");
        log.setIpAddress(ipAddress);
        log.setTimestamp(Instant.now());
        log.setDetails("Updated user account #" + userId);
        systemLogRepository.save(log);
    }

    @Transactional(readOnly = true)
    public Page<AdminSystemLog> getSystemLogs(Pageable pageable) {
        return systemLogRepository.findAll(pageable);
    }

    public RoleEnum[] getAvailableRoles() {
        return new RoleEnum[]{RoleEnum.LEARNER, RoleEnum.MANAGER};
    }

    public String normalizeStatus(String status) {
        String normalized = status == null ? "" : status.trim().toUpperCase(Locale.ROOT);
        if (!Objects.equals(normalized, ACTIVE_STATUS) && !Objects.equals(normalized, INACTIVE_STATUS)) {
            throw new IllegalArgumentException("Trạng thái tài khoản không hợp lệ.");
        }
        return normalized;
    }

    private String normalizeFilter(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
