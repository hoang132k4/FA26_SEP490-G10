package com.jeps.modules.admin;

import com.jeps.common.constants.RoleEnum;
import com.jeps.modules.admin.dto.UserUpdateRequest;
import com.jeps.modules.admin.entity.AdminSystemLog;
import com.jeps.modules.admin.entity.AdminUser;
import com.jeps.modules.admin.repository.AdminSystemLogRepository;
import com.jeps.modules.admin.repository.AdminUserRepository;
import com.jeps.modules.admin.service.AdminService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AdminServiceTest {

    private AdminUserRepository userRepository;
    private AdminSystemLogRepository systemLogRepository;
    private AdminService adminService;

    @BeforeEach
    void setUp() {
        userRepository = mock(AdminUserRepository.class);
        systemLogRepository = mock(AdminSystemLogRepository.class);
        adminService = new AdminService(userRepository, systemLogRepository);
    }

    @Test
    void getTotalUsersReturnsRepositoryCountIncludingZero() {
        when(userRepository.count()).thenReturn(42L, 0L);

        assertThat(adminService.getTotalUsers()).isEqualTo(42L);
        assertThat(adminService.getTotalUsers()).isZero();
        verify(userRepository, org.mockito.Mockito.times(2)).count();
    }

    @Test
    void getActiveAndInactiveUsersUseDisplayStatusCounts() {
        when(userRepository.countByDisplayStatus("ACTIVE")).thenReturn(30L);
        when(userRepository.countByDisplayStatus("INACTIVE")).thenReturn(12L);

        assertThat(adminService.getActiveUsers()).isEqualTo(30L);
        assertThat(adminService.getInactiveUsers()).isEqualTo(12L);
        verify(userRepository).countByDisplayStatus("ACTIVE");
        verify(userRepository).countByDisplayStatus("INACTIVE");
    }

    @Test
    void searchUsersReturnsRepositoryPageForSuppliedFilters() {
        Pageable pageable = PageRequest.of(0, 15, Sort.by(Sort.Direction.DESC, "userId"));
        AdminUser learner = user(5L, "learner05", "learner05@example.com", "LEARNER");
        Page<AdminUser> result = new PageImpl<>(List.of(learner), pageable, 1);
        when(userRepository.findAll(anySpecification(), eq(pageable))).thenReturn(result);

        Page<AdminUser> actual = adminService.searchUsers(" learner ", " learner ", " active ", pageable);

        assertThat(actual.getContent()).containsExactly(learner);
        assertThat(actual.getTotalElements()).isEqualTo(1);
        verify(userRepository).findAll(anySpecification(), eq(pageable));
    }

    @Test
    void searchUsersWithBlankFiltersStillReturnsThePagedRepositoryResult() {
        Pageable pageable = PageRequest.of(0, 15);
        Page<AdminUser> empty = Page.empty(pageable);
        when(userRepository.findAll(anySpecification(), eq(pageable))).thenReturn(empty);

        Page<AdminUser> actual = adminService.searchUsers("  ", "", null, pageable);

        assertThat(actual).isEmpty();
        verify(userRepository).findAll(anySpecification(), eq(pageable));
    }

    @Test
    void searchUsersPropagatesAnEmptyRepositoryPage() {
        Pageable pageable = PageRequest.of(0, 15);
        Page<AdminUser> empty = Page.empty(pageable);
        when(userRepository.findAll(anySpecification(), eq(pageable))).thenReturn(empty);

        assertThat(adminService.searchUsers("no-such-user", null, null, pageable))
                .isEmpty();
        verify(userRepository).findAll(anySpecification(), eq(pageable));
    }

    @Test
    void getAvailableRolesOnlyOffersRegularAccountRoles() {
        assertThat(adminService.getAvailableRoles())
                .containsExactly(RoleEnum.LEARNER, RoleEnum.MANAGER);
    }

    @Test
    void getUserReturnsExistingUserAndUsesNotFoundForMissingId() {
        AdminUser existing = user(5L, "learner05", "learner05@example.com", "LEARNER");
        when(userRepository.findById(5L)).thenReturn(Optional.of(existing));
        when(userRepository.findById(999L)).thenReturn(Optional.empty());

        assertThat(adminService.getUser(5L)).isSameAs(existing);
        assertThatThrownBy(() -> adminService.getUser(999L))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(exception -> assertThat(((ResponseStatusException) exception).getStatusCode())
                        .isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void updateUserChangesOnlyAllowedFieldsAndWritesAuditLog() {
        AdminUser target = user(7L, "target", "target@example.com", "LEARNER");
        target.setFullName("Target User");
        when(userRepository.findById(7L)).thenReturn(Optional.of(target));
        UserUpdateRequest request = request(RoleEnum.MANAGER, " inactive ");

        adminService.updateUser(7L, request, "10.0.0.1");

        assertThat(target.getFullName()).isEqualTo("Target User");
        assertThat(target.getUsername()).isEqualTo("target");
        assertThat(target.getEmail()).isEqualTo("target@example.com");
        assertThat(target.getRole()).isEqualTo("MANAGER");
        assertThat(target.getAccountStatus()).isEqualTo("INACTIVE");
        assertThat(target.getUpdatedAt()).isNotNull();
        verify(userRepository).save(target);
        var logCaptor = org.mockito.ArgumentCaptor.forClass(AdminSystemLog.class);
        verify(systemLogRepository).save(logCaptor.capture());
        assertThat(logCaptor.getValue().getLogType()).isEqualTo("ADMIN");
        assertThat(logCaptor.getValue().getActionPerformed()).isEqualTo("USER_UPDATED");
        assertThat(logCaptor.getValue().getIpAddress()).isEqualTo("10.0.0.1");
        assertThat(logCaptor.getValue().getDetails()).isEqualTo("Updated user account #7");
        assertThat(logCaptor.getValue().getTimestamp()).isNotNull();
    }

    @Test
    void updateUserRejectsAdminAndGuestForRegularAccountsWithoutSavingOrLogging() {
        for (RoleEnum role : List.of(RoleEnum.ADMIN, RoleEnum.GUEST)) {
            AdminUser target = user(8L, "regular", "regular@example.com", "LEARNER");
            when(userRepository.findById(8L)).thenReturn(Optional.of(target));

            assertThatThrownBy(() -> adminService.updateUser(8L, request(role, "ACTIVE"), null))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Vai trò chỉ được phép là LEARNER hoặc MANAGER.");

            assertThat(target.getRole()).isEqualTo("LEARNER");
            verify(userRepository, never()).save(target);
            verifyNoInteractions(systemLogRepository);
        }
    }

    @Test
    void updateUserAllowsExistingAdminToRemainAdmin() {
        AdminUser target = user(9L, "existing-admin", "admin@example.com", "ADMIN");
        when(userRepository.findById(9L)).thenReturn(Optional.of(target));

        adminService.updateUser(9L, request(RoleEnum.ADMIN, "ACTIVE"), null);

        assertThat(target.getRole()).isEqualTo("ADMIN");
        verify(userRepository).save(target);
        verify(systemLogRepository).save(any(AdminSystemLog.class));
    }

    @Test
    void updateUserRejectsInvalidStatusWithoutSavingOrLogging() {
        AdminUser target = user(10L, "regular", "regular@example.com", "LEARNER");
        when(userRepository.findById(10L)).thenReturn(Optional.of(target));

        assertThatThrownBy(() -> adminService.updateUser(10L, request(RoleEnum.MANAGER, "BANNED"), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Trạng thái tài khoản không hợp lệ.");

        verify(userRepository, never()).save(any(AdminUser.class));
        verifyNoInteractions(systemLogRepository);
    }

    @Test
    void updateUserWithUnknownIdDoesNotWriteAnAuditLog() {
        when(userRepository.findById(404L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> adminService.updateUser(404L, request(RoleEnum.LEARNER, "ACTIVE"), null))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(exception -> assertThat(((ResponseStatusException) exception).getStatusCode())
                        .isEqualTo(HttpStatus.NOT_FOUND));

        verify(userRepository, never()).save(any(AdminUser.class));
        verifyNoInteractions(systemLogRepository);
    }

    @Test
    void normalizeStatusAcceptsCaseAndWhitespaceVariantsOfActiveAndInactive() {
        assertThat(adminService.normalizeStatus("ACTIVE")).isEqualTo("ACTIVE");
        assertThat(adminService.normalizeStatus("active")).isEqualTo("ACTIVE");
        assertThat(adminService.normalizeStatus(" Active ")).isEqualTo("ACTIVE");
        assertThat(adminService.normalizeStatus("INACTIVE")).isEqualTo("INACTIVE");
        assertThat(adminService.normalizeStatus("inactive")).isEqualTo("INACTIVE");
        assertThat(adminService.normalizeStatus("  InActive")).isEqualTo("INACTIVE");
    }

    @Test
    void normalizeStatusRejectsNullBlankAndUnsupportedValues() {
        for (String value : new String[]{null, "", "   ", "LOCKED", "ACTIVE1"}) {
            assertThatThrownBy(() -> adminService.normalizeStatus(value))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Trạng thái tài khoản không hợp lệ.");
        }
    }

    @Test
    void getSystemLogsReturnsRepositoryPageIncludingEmptyPage() {
        Pageable pageable = PageRequest.of(0, 15, Sort.by(Sort.Direction.DESC, "timestamp"));
        AdminSystemLog log = new AdminSystemLog();
        Page<AdminSystemLog> result = new PageImpl<>(List.of(log), pageable, 1);
        when(systemLogRepository.findAll(pageable)).thenReturn(result, Page.empty(pageable));

        assertThat(adminService.getSystemLogs(pageable).getContent()).containsExactly(log);
        assertThat(adminService.getSystemLogs(pageable)).isEmpty();
        verify(systemLogRepository, org.mockito.Mockito.times(2)).findAll(pageable);
    }

    @SuppressWarnings("unchecked")
    private static Specification<AdminUser> anySpecification() {
        return any(Specification.class);
    }

    private UserUpdateRequest request(RoleEnum role, String status) {
        UserUpdateRequest request = new UserUpdateRequest();
        request.setRole(role);
        request.setAccountStatus(status);
        return request;
    }

    private AdminUser user(Long id, String username, String email, String role) {
        AdminUser user = new AdminUser();
        user.setUserId(id);
        user.setFullName("Test User");
        user.setUsername(username);
        user.setEmail(email);
        user.setRole(role);
        user.setAccountStatus("ACTIVE");
        return user;
    }
}
