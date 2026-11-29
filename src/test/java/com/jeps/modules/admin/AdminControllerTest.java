package com.jeps.modules.admin;

import com.jeps.common.constants.RoleEnum;
import com.jeps.modules.admin.dto.UserUpdateRequest;
import com.jeps.modules.admin.entity.AdminUser;
import com.jeps.modules.admin.entity.AdminSystemLog;
import com.jeps.modules.admin.repository.AdminSystemLogRepository;
import com.jeps.modules.admin.repository.AdminUserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@ActiveProfiles("test")
class AdminControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AdminUserRepository userRepository;

    @Autowired
    private AdminSystemLogRepository systemLogRepository;

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminPagesRenderAndUserCanBeUpdatedWithAuditLog() throws Exception {
        AdminUser user = createUser(91001L, "admin-test-user", "admin-test@example.com");
        userRepository.save(user);

        mockMvc.perform(get("/admin/dashboard"))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/admin/dashboard/admin-dashboard"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Admin Dashboard")))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("Manager Dashboard"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("Quản lý khóa học"))));

        mockMvc.perform(get("/admin/users"))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/admin/user/list"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("admin-test-user")));

        mockMvc.perform(get("/admin/users")
                        .param("keyword", "admin-test")
                        .param("role", "LEARNER")
                        .param("status", "ACTIVE"))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/admin/user/list"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("admin-test-user")));

        mockMvc.perform(get("/admin/users/{userId}", user.getUserId()))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/admin/user/detail"));

        var editResult = mockMvc.perform(get("/admin/users/{userId}/edit", user.getUserId()))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/admin/user/edit"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("readonly")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("id=\"fullName\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("value=\"Admin Test\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("id=\"username\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("value=\"admin-test-user\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("id=\"email\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("value=\"admin-test@example.com\"")))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("name=\"fullName\""))))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("name=\"username\""))))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("name=\"email\""))))
                .andReturn();
        assertThat((RoleEnum[]) editResult.getModelAndView().getModel().get("roles"))
                .containsExactly(RoleEnum.LEARNER, RoleEnum.MANAGER);
        UserUpdateRequest updateRequest = (UserUpdateRequest) editResult.getModelAndView()
                .getModel().get("userUpdateRequest");
        assertThat(updateRequest.getRole()).isEqualTo(RoleEnum.LEARNER);
        assertThat(updateRequest.getAccountStatus()).isEqualTo("ACTIVE");

        mockMvc.perform(post("/admin/users/{userId}", user.getUserId())
                        .with(csrf())
                        .param("fullName", "Admin Test Updated")
                        .param("username", "tampered-username")
                        .param("email", "updated@example.com")
                        .param("role", "LEARNER")
                        .param("accountStatus", "INACTIVE"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/users/" + user.getUserId()));

        AdminUser updated = userRepository.findById(user.getUserId()).orElseThrow();
        assertThat(updated.getFullName()).isEqualTo("Admin Test");
        assertThat(updated.getUsername()).isEqualTo("admin-test-user");
        assertThat(updated.getEmail()).isEqualTo("admin-test@example.com");
        assertThat(updated.getEmailAddress()).isEqualTo("admin-test@example.com");
        assertThat(updated.getRole()).isEqualTo("LEARNER");
        assertThat(updated.getAccountStatus()).isEqualTo("INACTIVE");
        assertThat(systemLogRepository.findAll()).hasSize(1);

        mockMvc.perform(get("/admin/logs"))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/admin/user/logs"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("USER_UPDATED")));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void updateIgnoresSubmittedIdentityFieldChanges() throws Exception {
        AdminUser target = userRepository.save(createUser(91002L, "target-user", "target@example.com"));
        userRepository.save(createUser(91003L, "other-user", "other@example.com"));

        mockMvc.perform(post("/admin/users/{userId}", target.getUserId())
                        .with(csrf())
                        .param("fullName", "x".repeat(151))
                        .param("username", "other-user")
                        .param("email", "not-an-email")
                        .param("role", "MANAGER")
                        .param("accountStatus", "ACTIVE"))
                .andExpect(status().is3xxRedirection());

        AdminUser updated = userRepository.findById(target.getUserId()).orElseThrow();
        assertThat(updated.getFullName()).isEqualTo("Admin Test");
        assertThat(updated.getUsername()).isEqualTo("target-user");
        assertThat(updated.getEmail()).isEqualTo("target@example.com");
        assertThat(updated.getRole()).isEqualTo("MANAGER");
        assertThat(systemLogRepository.findAll()).hasSize(1);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void userCannotBeAssignedAdminOrGuestRole() throws Exception {
        AdminUser target = userRepository.save(createUser(91009L, "role-target", "role-target@example.com"));

        for (String role : new String[]{"ADMIN", "GUEST"}) {
            mockMvc.perform(post("/admin/users/{userId}", target.getUserId())
                            .with(csrf())
                            .param("fullName", target.getFullName())
                            .param("username", target.getUsername())
                            .param("email", target.getEmail())
                            .param("role", role)
                            .param("accountStatus", "ACTIVE"))
                    .andExpect(status().isOk())
                    .andExpect(view().name("pages/admin/user/edit"))
                    .andExpect(content().string(org.hamcrest.Matchers.containsString(
                            "Vai trò chỉ được phép là LEARNER hoặc MANAGER.")));
        }

        assertThat(userRepository.findById(target.getUserId()).orElseThrow().getRole()).isEqualTo("LEARNER");
        assertThat(systemLogRepository.findAll()).isEmpty();
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void existingAdminCanBeEditedWithoutOfferingAdminAsAssignableRole() throws Exception {
        AdminUser target = createUser(91010L, "existing-admin", "existing-admin@example.com");
        target.setRole("ADMIN");
        userRepository.save(target);

        mockMvc.perform(get("/admin/users/{userId}/edit", target.getUserId()))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "ADMIN (không thể gán cho tài khoản khác)")));

        mockMvc.perform(post("/admin/users/{userId}", target.getUserId())
                        .with(csrf())
                        .param("fullName", "Existing Admin Updated")
                        .param("username", target.getUsername())
                        .param("email", target.getEmail())
                        .param("role", "ADMIN")
                        .param("accountStatus", "ACTIVE"))
                .andExpect(status().is3xxRedirection());

        AdminUser updated = userRepository.findById(target.getUserId()).orElseThrow();
        assertThat(updated.getFullName()).isEqualTo("Admin Test");
        assertThat(updated.getRole()).isEqualTo("ADMIN");
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void managerCrudActivityIsVisibleInReadOnlySystemLogs() throws Exception {
        AdminUser manager = createUser(91004L, "manager-audit-user", "manager-audit@example.com");
        manager.setRole("MANAGER");
        userRepository.save(manager);

        AdminSystemLog log = new AdminSystemLog();
        log.setUserId(manager.getUserId());
        log.setLogType("MANAGER");
        log.setActionPerformed("MANAGER_CREATE");
        log.setIpAddress("127.0.0.1");
        log.setTimestamp(Instant.parse("2025-01-01T10:00:00Z"));
        log.setDetails("POST /manager/courses (HTTP 302)");
        systemLogRepository.save(log);

        mockMvc.perform(get("/admin/logs"))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/admin/user/logs"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("MANAGER")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Manager tạo mới")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("/manager/courses")));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void userManagementShowsOnlyAccountsAndNotPaymentOrManagerLogs() throws Exception {
        AdminUser user = userRepository.save(createUser(91005L, "regular-user", "regular@example.com"));
        AdminUser paymentTest = createUser(91006L, "payment-test-123", "payment-test-123@example.test");
        paymentTest.setFullName("Payment Test");
        userRepository.save(paymentTest);
        AdminUser invoiceTest = createUser(
                91007L, "payment-invoice-123", "payment-invoice-123@example.test");
        invoiceTest.setFullName("Other Learner");
        userRepository.save(invoiceTest);
        userRepository.save(createUser(91008L, "payment-customer", "payment-customer@example.com"));

        AdminSystemLog paymentLog = new AdminSystemLog();
        paymentLog.setLogType("PAYMENT");
        paymentLog.setActionPerformed("PAYMENT_TEST");
        paymentLog.setTimestamp(Instant.parse("2025-01-01T10:00:00Z"));
        paymentLog.setDetails("payment test record");
        systemLogRepository.save(paymentLog);

        AdminSystemLog managerLog = new AdminSystemLog();
        managerLog.setUserId(user.getUserId());
        managerLog.setLogType("MANAGER");
        managerLog.setActionPerformed("MANAGER_CREATE");
        managerLog.setTimestamp(Instant.parse("2025-01-01T10:01:00Z"));
        managerLog.setDetails("POST /manager/courses (HTTP 302)");
        systemLogRepository.save(managerLog);

        mockMvc.perform(get("/admin/users"))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/admin/user/list"))
                .andExpect(model().attributeExists("users"))
                .andExpect(model().attributeDoesNotExist("logs"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("regular-user")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("payment-customer@example.com")))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("payment-test-123@example.test"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("payment-invoice-123@example.test"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("payment test record"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("/manager/courses"))));
    }

    @Test
    @WithMockUser(roles = "LEARNER")
    void learnerCannotOpenAdminDashboard() throws Exception {
        mockMvc.perform(get("/admin/dashboard"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "MANAGER")
    void managerCannotOpenUserManagementOrSystemLogs() throws Exception {
        mockMvc.perform(get("/admin/users"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/logs"))
                .andExpect(status().isForbidden());
    }

    @Test
    void anonymousUserIsRedirectedToLoginForAdminDashboard() throws Exception {
        mockMvc.perform(get("/admin/dashboard"))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void dashboardShowsUserCountsAndRecentLog() throws Exception {
        long totalBefore = userRepository.count();
        long activeBefore = userRepository.countByDisplayStatus("ACTIVE");
        long inactiveBefore = userRepository.countByDisplayStatus("INACTIVE");
        userRepository.save(createUser(91101L, "dashboard-active", "dashboard-active@example.com"));
        AdminUser inactive = createUser(91102L, "dashboard-inactive", "dashboard-inactive@example.com");
        inactive.setAccountStatus("INACTIVE");
        userRepository.save(inactive);
        AdminSystemLog log = new AdminSystemLog();
        log.setLogType("ADMIN");
        log.setActionPerformed("DASHBOARD_USER_UPDATED");
        log.setTimestamp(Instant.parse("2098-01-01T00:00:00Z"));
        log.setDetails("dashboard test log");
        systemLogRepository.save(log);

        MvcResult result = mockMvc.perform(get("/admin/dashboard"))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/admin/dashboard/admin-dashboard"))
                .andReturn();

        assertThat(result.getModelAndView().getModel().get("totalUsers")).isEqualTo(totalBefore + 2);
        assertThat(result.getModelAndView().getModel().get("activeUsers")).isEqualTo(activeBefore + 1);
        assertThat(result.getModelAndView().getModel().get("inactiveUsers")).isEqualTo(inactiveBefore + 1);
        @SuppressWarnings("unchecked")
        List<AdminSystemLog> recentLogs =
                (List<AdminSystemLog>) result.getModelAndView().getModel().get("recentLogs");
        assertThat(recentLogs).extracting(AdminSystemLog::getActionPerformed)
                .contains("DASHBOARD_USER_UPDATED");
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void dashboardListsOnlySixNewestLogsInDescendingOrder() throws Exception {
        List<AdminSystemLog> expectedNewestFirst = new ArrayList<>();
        for (int i = 1; i <= 8; i++) {
            AdminSystemLog log = new AdminSystemLog();
            log.setLogType("ADMIN");
            log.setActionPerformed("DASHBOARD_ACTION_" + i);
            log.setTimestamp(Instant.parse("2099-01-01T00:00:00Z").plusSeconds(i));
            systemLogRepository.save(log);
            expectedNewestFirst.add(0, log);
        }

        MvcResult result = mockMvc.perform(get("/admin/dashboard"))
                .andExpect(status().isOk())
                .andReturn();
        @SuppressWarnings("unchecked")
        List<AdminSystemLog> recentLogs =
                (List<AdminSystemLog>) result.getModelAndView().getModel().get("recentLogs");

        assertThat(recentLogs).hasSize(6);
        assertThat(recentLogs).extracting(AdminSystemLog::getActionPerformed)
                .containsExactlyElementsOf(expectedNewestFirst.subList(0, 6).stream()
                        .map(AdminSystemLog::getActionPerformed).toList());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void dashboardCountsUserWithNullAccountStatusUsingLegacyStatus() throws Exception {
        long inactiveBefore = userRepository.countByDisplayStatus("INACTIVE");
        AdminUser legacyInactive = createUser(91103L, "legacy-inactive", "legacy-inactive@example.com");
        legacyInactive.setAccountStatus(null);
        legacyInactive.setLegacyStatus("INACTIVE");
        userRepository.save(legacyInactive);

        MvcResult result = mockMvc.perform(get("/admin/dashboard"))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(result.getModelAndView().getModel().get("inactiveUsers")).isEqualTo(inactiveBefore + 1);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void userSearchMatchesFullNameUsernameOrEmailAndExcludesUnrelatedUsers() throws Exception {
        String keyword = "itc007-" + UUID.randomUUID();
        AdminUser byName = createUser(uniqueUserId(), "name-" + UUID.randomUUID(), "name@example.com");
        byName.setFullName(keyword + " Person");
        AdminUser byUsername = createUser(uniqueUserId(), keyword + "-user", "user@example.com");
        AdminUser byEmail = createUser(uniqueUserId(), "email-" + UUID.randomUUID(), keyword + "@example.com");
        AdminUser unrelated = createUser(uniqueUserId(), "unrelated-" + UUID.randomUUID(),
                "unrelated-" + UUID.randomUUID() + "@example.com");
        userRepository.saveAll(List.of(byName, byUsername, byEmail, unrelated));

        MvcResult result = mockMvc.perform(get("/admin/users").param("keyword", keyword))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/admin/user/list"))
                .andReturn();
        @SuppressWarnings("unchecked")
        org.springframework.data.domain.Page<AdminUser> page =
                (org.springframework.data.domain.Page<AdminUser>) result.getModelAndView().getModel().get("users");

        assertThat(result.getModelAndView().getModel().get("keyword")).isEqualTo(keyword);
        assertThat(page.getContent()).extracting(AdminUser::getUserId)
                .containsExactlyInAnyOrder(byEmail.getUserId(), byUsername.getUserId(), byName.getUserId());
        assertThat(page.getContent()).extracting(AdminUser::getUserId).doesNotContain(unrelated.getUserId());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void userSearchFiltersByRoleAndDisplayStatus() throws Exception {
        String keyword = "itc008-" + UUID.randomUUID();
        AdminUser managerActive = createUser(uniqueUserId(), keyword + "-manager-active",
                "filter-ma-" + UUID.randomUUID() + "@example.com");
        managerActive.setRole("MANAGER");
        AdminUser managerInactive = createUser(uniqueUserId(), keyword + "-manager-inactive",
                "filter-mi-" + UUID.randomUUID() + "@example.com");
        managerInactive.setRole("MANAGER");
        managerInactive.setAccountStatus("INACTIVE");
        AdminUser learnerActive = createUser(uniqueUserId(), keyword + "-learner-active",
                "filter-la-" + UUID.randomUUID() + "@example.com");
        userRepository.saveAll(List.of(managerActive, managerInactive, learnerActive));

        MvcResult result = mockMvc.perform(get("/admin/users")
                        .param("keyword", keyword)
                        .param("role", "MANAGER")
                        .param("status", "INACTIVE"))
                .andExpect(status().isOk())
                .andReturn();
        @SuppressWarnings("unchecked")
        org.springframework.data.domain.Page<AdminUser> page =
                (org.springframework.data.domain.Page<AdminUser>) result.getModelAndView().getModel().get("users");

        assertThat(page.getContent()).extracting(AdminUser::getUserId)
                .containsExactly(managerInactive.getUserId());
        assertThat(result.getModelAndView().getModel().get("selectedRole")).isEqualTo("MANAGER");
        assertThat(result.getModelAndView().getModel().get("selectedStatus")).isEqualTo("INACTIVE");
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void userSearchWithNoMatchReturnsEmptyPage() throws Exception {
        MvcResult result = mockMvc.perform(get("/admin/users").param("keyword", "zzz-no-such-user-zzz"))
                .andExpect(status().isOk())
                .andReturn();
        @SuppressWarnings("unchecked")
        org.springframework.data.domain.Page<AdminUser> page =
                (org.springframework.data.domain.Page<AdminUser>) result.getModelAndView().getModel().get("users");

        assertThat(page.getContent()).isEmpty();
        assertThat(page.getTotalElements()).isZero();
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void userListPaginatesFifteenNewestFirstAndClampsNegativePage() throws Exception {
        List<AdminUser> users = new ArrayList<>();
        long firstUserId = uniqueUserId();
        String keyword = "itc010-page-user-" + UUID.randomUUID();
        for (int i = 1; i <= 17; i++) {
            users.add(createUser(firstUserId + i, keyword + "-" + i, keyword + "-" + i + "@example.com"));
        }
        userRepository.saveAll(users);

        MvcResult firstPageResult = mockMvc.perform(get("/admin/users")
                        .param("keyword", keyword)
                        .param("page", "0"))
                .andExpect(status().isOk())
                .andReturn();
        @SuppressWarnings("unchecked")
        org.springframework.data.domain.Page<AdminUser> firstPage =
                (org.springframework.data.domain.Page<AdminUser>) firstPageResult.getModelAndView().getModel().get("users");
        assertThat(firstPage.getNumber()).isZero();
        assertThat(firstPage.getSize()).isEqualTo(15);
        assertThat(firstPage.getTotalElements()).isEqualTo(17);
        assertThat(firstPage.getContent().get(0).getUsername()).isEqualTo(keyword + "-17");

        MvcResult lastPageResult = mockMvc.perform(get("/admin/users")
                        .param("keyword", keyword)
                        .param("page", "1"))
                .andExpect(status().isOk())
                .andReturn();
        @SuppressWarnings("unchecked")
        org.springframework.data.domain.Page<AdminUser> lastPage =
                (org.springframework.data.domain.Page<AdminUser>) lastPageResult.getModelAndView().getModel().get("users");
        assertThat(lastPage.getContent()).extracting(AdminUser::getUsername)
                .containsExactly(keyword + "-2", keyword + "-1");

        MvcResult negativePageResult = mockMvc.perform(get("/admin/users")
                        .param("keyword", keyword)
                        .param("page", "-3"))
                .andExpect(status().isOk())
                .andReturn();
        @SuppressWarnings("unchecked")
        org.springframework.data.domain.Page<AdminUser> negativePage =
                (org.springframework.data.domain.Page<AdminUser>) negativePageResult.getModelAndView().getModel().get("users");
        assertThat(negativePage.getNumber()).isZero();
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void userDetailShowsAccountInformationAndUnknownUserReturnsNotFound() throws Exception {
        AdminUser user = userRepository.save(createUser(91501L, "detail-account", "detail@example.com"));

        MvcResult detailResult = mockMvc.perform(get("/admin/users/{userId}", user.getUserId()))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/admin/user/detail"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("detail-account")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("detail@example.com")))
                .andReturn();
        AdminUser viewedUser = (AdminUser) detailResult.getModelAndView().getModel().get("user");
        assertThat(viewedUser.getUserId()).isEqualTo(user.getUserId());
        assertThat(viewedUser.getUsername()).isEqualTo("detail-account");
        mockMvc.perform(get("/admin/users/99999999"))
                .andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void editFormUsesLegacyOrDefaultStatusWhenCurrentStatusIsMissing() throws Exception {
        AdminUser legacy = createUser(91502L, "edit-legacy", "edit-legacy@example.com");
        legacy.setAccountStatus(null);
        legacy.setLegacyStatus("INACTIVE");
        userRepository.save(legacy);
        AdminUser noStatus = createUser(91503L, "edit-default", "edit-default@example.com");
        noStatus.setAccountStatus(null);
        noStatus.setLegacyStatus(null);
        userRepository.save(noStatus);

        MvcResult legacyResult = mockMvc.perform(get("/admin/users/{userId}/edit", legacy.getUserId()))
                .andExpect(status().isOk())
                .andReturn();
        UserUpdateRequest legacyRequest = (UserUpdateRequest) legacyResult.getModelAndView()
                .getModel().get("userUpdateRequest");
        assertThat(legacyRequest.getAccountStatus()).isEqualTo("INACTIVE");

        MvcResult defaultResult = mockMvc.perform(get("/admin/users/{userId}/edit", noStatus.getUserId()))
                .andExpect(status().isOk())
                .andReturn();
        UserUpdateRequest defaultRequest = (UserUpdateRequest) defaultResult.getModelAndView()
                .getModel().get("userUpdateRequest");
        assertThat(defaultRequest.getAccountStatus()).isEqualTo("ACTIVE");
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void updateRejectsMissingFieldsAndInvalidStatusRetainsSubmittedRoleInForm() throws Exception {
        AdminUser target = userRepository.save(createUser(
                uniqueUserId(), "validation-target-" + UUID.randomUUID(), "validation-" + UUID.randomUUID() + "@example.com"));

        mockMvc.perform(post("/admin/users/{userId}", target.getUserId()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/admin/user/edit"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Vui lòng chọn vai trò.")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "Vui lòng chọn trạng thái tài khoản.")));

        MvcResult invalidStatusResult = mockMvc.perform(post("/admin/users/{userId}", target.getUserId())
                        .with(csrf())
                        .param("role", "MANAGER")
                        .param("accountStatus", "BANNED"))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/admin/user/edit"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "Trạng thái tài khoản không hợp lệ.")))
                .andReturn();

        UserUpdateRequest submittedForm = (UserUpdateRequest) invalidStatusResult.getModelAndView()
                .getModel().get("userUpdateRequest");
        assertThat(submittedForm.getRole()).isEqualTo(RoleEnum.MANAGER);
        assertThat(submittedForm.getAccountStatus()).isEqualTo("BANNED");
        AdminUser reloadedUser = userRepository.findById(target.getUserId()).orElseThrow();
        assertThat(reloadedUser.getRole()).isEqualTo("MANAGER");
        assertThat(reloadedUser.getAccountStatus()).isEqualTo("ACTIVE");
        assertThat(systemLogRepository.findAll()).isEmpty();
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void updateUnknownUserReturnsNotFoundAndUpdateWithoutCsrfIsForbidden() throws Exception {
        mockMvc.perform(post("/admin/users/99999998")
                        .with(csrf())
                        .param("role", "LEARNER")
                        .param("accountStatus", "ACTIVE"))
                .andExpect(status().isNotFound());

        AdminUser target = userRepository.save(createUser(
                uniqueUserId(), "csrf-target-" + UUID.randomUUID(), "csrf-target-" + UUID.randomUUID() + "@example.com"));
        mockMvc.perform(post("/admin/users/{userId}", target.getUserId())
                        .param("role", "MANAGER")
                        .param("accountStatus", "INACTIVE"))
                .andExpect(status().isForbidden());
        assertThat(userRepository.findById(target.getUserId()).orElseThrow().getRole()).isEqualTo("LEARNER");
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void logsAreNewestFirstAndPaginatedByFifteen() throws Exception {
        for (int i = 1; i <= 16; i++) {
            AdminSystemLog log = new AdminSystemLog();
            log.setLogType("ADMIN");
            log.setActionPerformed("PAGED_LOG_" + i);
            log.setTimestamp(Instant.parse("2099-02-01T00:00:00Z").plusSeconds(i));
            systemLogRepository.save(log);
        }

        MvcResult firstPageResult = mockMvc.perform(get("/admin/logs"))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/admin/user/logs"))
                .andReturn();
        @SuppressWarnings("unchecked")
        org.springframework.data.domain.Page<AdminSystemLog> firstPage =
                (org.springframework.data.domain.Page<AdminSystemLog>) firstPageResult.getModelAndView()
                        .getModel().get("logs");
        assertThat(firstPage.getSize()).isEqualTo(15);
        assertThat(firstPage.getTotalElements()).isEqualTo(16);
        assertThat(firstPage.getContent().get(0).getActionPerformed()).isEqualTo("PAGED_LOG_16");

        MvcResult secondPageResult = mockMvc.perform(get("/admin/logs").param("page", "1"))
                .andExpect(status().isOk())
                .andReturn();
        @SuppressWarnings("unchecked")
        org.springframework.data.domain.Page<AdminSystemLog> secondPage =
                (org.springframework.data.domain.Page<AdminSystemLog>) secondPageResult.getModelAndView()
                        .getModel().get("logs");
        assertThat(secondPage.getContent()).extracting(AdminSystemLog::getActionPerformed)
                .containsExactly("PAGED_LOG_1");

        MvcResult negativePageResult = mockMvc.perform(get("/admin/logs").param("page", "-5"))
                .andExpect(status().isOk())
                .andReturn();
        @SuppressWarnings("unchecked")
        org.springframework.data.domain.Page<AdminSystemLog> negativePage =
                (org.springframework.data.domain.Page<AdminSystemLog>) negativePageResult.getModelAndView()
                        .getModel().get("logs");
        assertThat(negativePage.getNumber()).isZero();
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void logsPageWithoutLogsRendersEmptyList() throws Exception {
        MvcResult result = mockMvc.perform(get("/admin/logs"))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/admin/user/logs"))
                .andReturn();
        @SuppressWarnings("unchecked")
        org.springframework.data.domain.Page<AdminSystemLog> logs =
                (org.springframework.data.domain.Page<AdminSystemLog>) result.getModelAndView().getModel().get("logs");

        assertThat(logs.getContent()).isEmpty();
        assertThat(logs.getTotalElements()).isZero();
    }

    private AdminUser createUser(Long userId, String username, String email) {
        AdminUser user = new AdminUser();
        user.setUserId(userId);
        user.setFullName("Admin Test");
        user.setUsername(username);
        user.setEmail(email);
        user.setEmailAddress(email);
        user.setPassword("test-password");
        user.setRole("LEARNER");
        user.setAccountStatus("ACTIVE");
        return user;
    }

    private Long uniqueUserId() {
        return (UUID.randomUUID().getMostSignificantBits() & Long.MAX_VALUE) % 1_000_000_000_000L
                + 1_000_000_000_000L;
    }
}
