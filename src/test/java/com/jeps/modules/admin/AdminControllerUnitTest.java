package com.jeps.modules.admin;

import com.jeps.common.constants.RoleEnum;
import com.jeps.modules.admin.controller.AdminController;
import com.jeps.modules.admin.dto.UserUpdateRequest;
import com.jeps.modules.admin.entity.AdminSystemLog;
import com.jeps.modules.admin.entity.AdminUser;
import com.jeps.modules.admin.service.AdminService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindingResult;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminControllerUnitTest {

    private AdminService adminService;
    private AdminController controller;

    @BeforeEach
    void setUp() {
        adminService = mock(AdminService.class);
        controller = new AdminController(adminService);
        when(adminService.getAvailableRoles()).thenReturn(new RoleEnum[]{RoleEnum.LEARNER, RoleEnum.MANAGER});
    }

    @Test
    void dashboardRequestsSixNewestLogsAndAddsCounts() {
        List<AdminSystemLog> logs = List.of(new AdminSystemLog());
        when(adminService.getTotalUsers()).thenReturn(10L);
        when(adminService.getActiveUsers()).thenReturn(7L);
        when(adminService.getInactiveUsers()).thenReturn(3L);
        when(adminService.getSystemLogs(any(Pageable.class))).thenReturn(new PageImpl<>(logs));
        ExtendedModelMap model = new ExtendedModelMap();

        assertThat(controller.dashboard(model)).isEqualTo("pages/admin/dashboard/admin-dashboard");
        assertThat(model).containsEntry("totalUsers", 10L)
                .containsEntry("activeUsers", 7L)
                .containsEntry("inactiveUsers", 3L)
                .containsEntry("recentLogs", logs);
        verify(adminService).getSystemLogs(PageRequest.of(
                0, 6, Sort.by(Sort.Direction.DESC, "timestamp", "logId")));
    }

    @Test
    void dashboardWithoutLogsStillReturnsAnEmptyRecentLogsList() {
        when(adminService.getTotalUsers()).thenReturn(0L);
        when(adminService.getActiveUsers()).thenReturn(0L);
        when(adminService.getInactiveUsers()).thenReturn(0L);
        when(adminService.getSystemLogs(any(Pageable.class))).thenReturn(Page.<AdminSystemLog>empty());
        ExtendedModelMap model = new ExtendedModelMap();

        assertThat(controller.dashboard(model)).isEqualTo("pages/admin/dashboard/admin-dashboard");
        assertThat(model.getAttribute("totalUsers")).isEqualTo(0L);
        assertThat(model.getAttribute("recentLogs")).isEqualTo(List.of());
    }

    @Test
    void usersPassesFiltersAndKeepsThemInModel() {
        Pageable pageable = PageRequest.of(1, 15, Sort.by(Sort.Direction.DESC, "userId"));
        Page<AdminUser> page = new PageImpl<>(List.of(user(3L, "learner")), pageable, 1);
        when(adminService.searchUsers("an", "LEARNER", "ACTIVE", pageable)).thenReturn(page);
        ExtendedModelMap model = new ExtendedModelMap();

        assertThat(controller.users("an", "LEARNER", "ACTIVE", 1, model))
                .isEqualTo("pages/admin/user/list");
        assertThat(model.getAttribute("users")).isEqualTo(page);
        assertThat(model.getAttribute("keyword")).isEqualTo("an");
        assertThat(model.getAttribute("selectedRole")).isEqualTo("LEARNER");
        assertThat(model.getAttribute("selectedStatus")).isEqualTo("ACTIVE");
        assertThat((RoleEnum[]) model.getAttribute("roles")).containsExactly(RoleEnum.LEARNER, RoleEnum.MANAGER);
        assertThat((String[]) model.getAttribute("statuses")).containsExactly("ACTIVE", "INACTIVE");
        verify(adminService).searchUsers("an", "LEARNER", "ACTIVE", pageable);
    }

    @Test
    void usersNormalizesNullFiltersAndClampsNegativePage() {
        Pageable firstPage = PageRequest.of(0, 15, Sort.by(Sort.Direction.DESC, "userId"));
        when(adminService.searchUsers(null, null, null, firstPage))
                .thenReturn(Page.<AdminUser>empty(firstPage));
        ExtendedModelMap model = new ExtendedModelMap();

        assertThat(controller.users(null, null, null, -1, model)).isEqualTo("pages/admin/user/list");
        assertThat(model.getAttribute("keyword")).isEqualTo("");
        assertThat(model.getAttribute("selectedRole")).isEqualTo("");
        assertThat(model.getAttribute("selectedStatus")).isEqualTo("");
        assertThat(model.getAttribute("users")).isEqualTo(Page.empty(firstPage));
        verify(adminService).searchUsers(null, null, null, firstPage);
    }

    @Test
    void userDetailReturnsExistingUserAndPropagatesNotFound() {
        AdminUser user = user(3L, "detail-user");
        when(adminService.getUser(3L)).thenReturn(user);
        ExtendedModelMap model = new ExtendedModelMap();
        assertThat(controller.userDetail(3L, model)).isEqualTo("pages/admin/user/detail");
        assertThat(model.getAttribute("user")).isSameAs(user);

        when(adminService.getUser(404L))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "missing"));
        assertThatThrownBy(() -> controller.userDetail(404L, new ExtendedModelMap()))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void editUserPrefillsRequestFromDisplayStatusAndDefaultsMissingStatusToActive() {
        AdminUser manager = user(3L, "manager-edit");
        manager.setRole("MANAGER");
        manager.setAccountStatus("INACTIVE");
        when(adminService.getUser(3L)).thenReturn(manager);
        ExtendedModelMap model = new ExtendedModelMap();

        assertThat(controller.editUser(3L, model)).isEqualTo("pages/admin/user/edit");
        assertThat(model.getAttribute("user")).isSameAs(manager);
        UserUpdateRequest request = (UserUpdateRequest) model.getAttribute("userUpdateRequest");
        assertThat(request.getRole()).isEqualTo(RoleEnum.MANAGER);
        assertThat(request.getAccountStatus()).isEqualTo("INACTIVE");

        AdminUser legacy = user(4L, "legacy-user");
        legacy.setAccountStatus(null);
        legacy.setLegacyStatus(null);
        when(adminService.getUser(4L)).thenReturn(legacy);
        ExtendedModelMap defaultModel = new ExtendedModelMap();
        controller.editUser(4L, defaultModel);
        assertThat(((UserUpdateRequest) defaultModel.getAttribute("userUpdateRequest")).getAccountStatus())
                .isEqualTo("ACTIVE");
    }

    @Test
    void editUserUsesLegacyStatusWhenAccountStatusIsUnset() {
        AdminUser user = user(5L, "legacy-inactive");
        user.setAccountStatus("");
        user.setLegacyStatus("INACTIVE");
        when(adminService.getUser(5L)).thenReturn(user);

        ExtendedModelMap model = new ExtendedModelMap();
        controller.editUser(5L, model);

        assertThat(((UserUpdateRequest) model.getAttribute("userUpdateRequest")).getAccountStatus())
                .isEqualTo("INACTIVE");
    }

    @Test
    void updateUserSuccessRedirectsAndPassesRemoteAddress() {
        UserUpdateRequest request = request(RoleEnum.MANAGER, "INACTIVE");
        BindingResult bindingResult = new BeanPropertyBindingResult(request, "userUpdateRequest");
        MockHttpServletRequest servletRequest = new MockHttpServletRequest();
        servletRequest.setRemoteAddr("192.168.1.5");
        RedirectAttributesModelMap redirectAttributes = new RedirectAttributesModelMap();

        assertThat(controller.updateUser(
                3L, request, bindingResult, new ExtendedModelMap(), redirectAttributes, servletRequest))
                .isEqualTo("redirect:/admin/users/3");
        assertThat(redirectAttributes.getFlashAttributes().get("successMessage"))
                .isEqualTo("Đã cập nhật tài khoản người dùng.");
        verify(adminService).updateUser(3L, request, "192.168.1.5");
    }

    @Test
    void updateUserBindingErrorReturnsEditViewWithoutServiceUpdate() {
        UserUpdateRequest request = request(RoleEnum.LEARNER, "");
        BindingResult bindingResult = new BeanPropertyBindingResult(request, "userUpdateRequest");
        bindingResult.rejectValue("accountStatus", "NotBlank", "Vui lòng chọn trạng thái tài khoản.");
        AdminUser user = user(3L, "target");
        when(adminService.getUser(3L)).thenReturn(user);
        ExtendedModelMap model = new ExtendedModelMap();

        assertThat(controller.updateUser(
                3L, request, bindingResult, model, new RedirectAttributesModelMap(), new MockHttpServletRequest()))
                .isEqualTo("pages/admin/user/edit");
        assertThat(model.getAttribute("user")).isSameAs(user);
        assertThat(model.getAttribute("statuses")).isNotNull();
        verify(adminService, never()).updateUser(eq(3L), any(UserUpdateRequest.class), any());
    }

    @Test
    void updateUserServiceRejectionIsShownAsGlobalFormError() {
        UserUpdateRequest request = request(RoleEnum.ADMIN, "ACTIVE");
        BindingResult bindingResult = new BeanPropertyBindingResult(request, "userUpdateRequest");
        AdminUser user = user(3L, "target");
        when(adminService.getUser(3L)).thenReturn(user);
        doThrow(new IllegalArgumentException("Vai trò chỉ được phép là LEARNER hoặc MANAGER."))
                .when(adminService).updateUser(eq(3L), eq(request), any());
        ExtendedModelMap model = new ExtendedModelMap();

        assertThat(controller.updateUser(
                3L, request, bindingResult, model, new RedirectAttributesModelMap(), new MockHttpServletRequest()))
                .isEqualTo("pages/admin/user/edit");
        assertThat(bindingResult.getGlobalError().getDefaultMessage())
                .isEqualTo("Vai trò chỉ được phép là LEARNER hoặc MANAGER.");
    }

    @Test
    void logsClampsNegativePageAndRequestsFifteenNewestFirst() {
        Pageable pageable = PageRequest.of(0, 15,
                Sort.by(Sort.Direction.DESC, "timestamp", "logId"));
        Page<AdminSystemLog> logs = Page.empty(pageable);
        when(adminService.getSystemLogs(pageable)).thenReturn(logs);
        ExtendedModelMap model = new ExtendedModelMap();

        assertThat(controller.logs(-5, model)).isEqualTo("pages/admin/user/logs");
        assertThat(model.getAttribute("logs")).isEqualTo(logs);
        verify(adminService).getSystemLogs(pageable);
    }

    @Test
    void logsUseRequestedPageWithFifteenNewestFirst() {
        Pageable pageable = PageRequest.of(2, 15,
                Sort.by(Sort.Direction.DESC, "timestamp", "logId"));
        when(adminService.getSystemLogs(pageable)).thenReturn(Page.empty(pageable));

        controller.logs(2, new ExtendedModelMap());

        verify(adminService).getSystemLogs(pageable);
    }

    private UserUpdateRequest request(RoleEnum role, String status) {
        UserUpdateRequest request = new UserUpdateRequest();
        request.setRole(role);
        request.setAccountStatus(status);
        return request;
    }

    private AdminUser user(Long id, String username) {
        AdminUser user = new AdminUser();
        user.setUserId(id);
        user.setFullName("Test User");
        user.setUsername(username);
        user.setEmail(username + "@example.com");
        user.setRole("LEARNER");
        user.setAccountStatus("ACTIVE");
        return user;
    }
}
