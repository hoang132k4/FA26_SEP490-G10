package com.jeps.unittest;

import com.jeps.modules.auth.controller.AuthController;
import com.jeps.modules.auth.controller.OAuthFallbackController;
import com.jeps.modules.auth.dto.ChangePasswordRequest;
import com.jeps.modules.auth.dto.ForgotPasswordRequest;
import com.jeps.modules.auth.dto.RegisterRequest;
import com.jeps.modules.auth.exception.DuplicateEmailException;
import com.jeps.modules.auth.exception.DuplicatePhoneException;
import com.jeps.modules.auth.service.ChangePasswordService;
import com.jeps.modules.auth.service.PasswordResetService;
import com.jeps.modules.auth.service.RegisterService;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import com.jeps.unittest.support.Fx;
import com.jeps.unittest.support.Mvc;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.validation.BindingResult;

import java.security.Principal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasProperty;
import static org.hamcrest.Matchers.instanceOf;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** Report 5.1 – sheet AuthenController (AuthController + OAuthFallbackController). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AuthenControllerTest {

    @Mock RegisterService registerService;
    @Mock PasswordResetService resetService;
    @Mock ChangePasswordService changePasswordService;
    @Mock UserRepository users;
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = Mvc.of(new AuthController(registerService, resetService, changePasswordService, users), new OAuthFallbackController());
    }

    private static MockHttpServletRequestBuilder form(String url, String... kv) {
        MockHttpServletRequestBuilder b = post(url).contentType(MediaType.APPLICATION_FORM_URLENCODED);
        for (int i = 0; i < kv.length; i += 2) b.param(kv[i], kv[i + 1]);
        return b;
    }

    private static MockHttpServletRequestBuilder registerForm(String fullName, String email, String phone, String pw, String confirm) {
        return form("/auth/register", "fullName", fullName, "email", email, "phone", phone, "password", pw, "confirmPassword", confirm);
    }

    private static BindingResult binding(MvcResult r, String name) {
        return (BindingResult) r.getModelAndView().getModel().get(BindingResult.MODEL_KEY_PREFIX + name);
    }

    private User googleUser(String phone) {
        User u = Fx.user(70, "oauth@example.com");
        u.setPhone(phone);
        when(users.findByEmailIgnoreCase("oauth@example.com")).thenReturn(Optional.of(u));
        return u;
    }

    @Test
    @DisplayName("UTC_AUTHC_001 login page")
    void UTC_AUTHC_001() throws Exception {
        mvc.perform(get("/auth/login")).andExpect(view().name("pages/auth/login"))
                .andExpect(model().attributeDoesNotExist("errorMessage", "successMessage"));
    }

    @Test
    @DisplayName("UTC_AUTHC_002 generic error")
    void UTC_AUTHC_002() throws Exception {
        mvc.perform(get("/auth/login").param("error", "true"))
                .andExpect(model().attribute("errorMessage", "Email hoặc mật khẩu không chính xác."));
    }

    @Test
    @DisplayName("UTC_AUTHC_003 register page")
    void UTC_AUTHC_003() throws Exception {
        mvc.perform(get("/auth/register")).andExpect(view().name("pages/auth/register"))
                .andExpect(model().attribute("registerRequest", instanceOf(RegisterRequest.class)));
    }

    @Test
    @DisplayName("UTC_AUTHC_004 duplicate email / phone")
    void UTC_AUTHC_004() throws Exception {
        when(registerService.register(any())).thenThrow(new DuplicateEmailException("Email này đã được đăng ký tài khoản."));
        MvcResult r1 = mvc.perform(registerForm("Nguyễn Văn A", "dup@example.com", "0912345678", "Pass@1234", "Pass@1234"))
                .andExpect(view().name("pages/auth/register")).andReturn();
        assertThat(binding(r1, "registerRequest").hasFieldErrors("email")).isTrue();

        org.mockito.Mockito.doThrow(new DuplicatePhoneException("Số điện thoại này đã được sử dụng."))
                .when(registerService).register(any());
        MvcResult r2 = mvc.perform(registerForm("Nguyễn Văn A", "new@example.com", "0912345678", "Pass@1234", "Pass@1234"))
                .andExpect(view().name("pages/auth/register")).andReturn();
        assertThat(binding(r2, "registerRequest").hasFieldErrors("phone")).isTrue();
    }

    @Test
    @DisplayName("UTC_AUTHC_005 verify email")
    void UTC_AUTHC_005() throws Exception {
        when(registerService.verifyRegistrationEmail("valid-token")).thenReturn(Fx.user(80, "new@example.com"));
        mvc.perform(get("/auth/verify-email").param("token", "valid-token")).andExpect(redirectedUrl("/auth/login"))
                .andExpect(flash().attribute("successMessage", containsString("new@example.com")));
    }

    @Test
    @DisplayName("UTC_AUTHC_006 bad verify token")
    void UTC_AUTHC_006() throws Exception {
        when(registerService.verifyRegistrationEmail("bad")).thenThrow(new IllegalArgumentException("Liên kết không hợp lệ"));
        mvc.perform(get("/auth/verify-email").param("token", "bad")).andExpect(redirectedUrl("/auth/login"))
                .andExpect(flash().attribute("errorMessage", "Liên kết không hợp lệ"));
    }

    @Test
    @DisplayName("UTC_AUTHC_007 forgot password")
    void UTC_AUTHC_007() throws Exception {
        mvc.perform(form("/auth/forgot-password", "email", "user@example.com")).andExpect(redirectedUrl("/auth/forgot-password"))
                .andExpect(flash().attributeExists("successMessage"));
        verify(resetService).processForgotPassword("user@example.com");
    }

    @Test
    @DisplayName("UTC_AUTHC_008 invalid reset token")
    void UTC_AUTHC_008() throws Exception {
        when(resetService.validateResetToken("bad")).thenReturn(false);
        mvc.perform(get("/auth/reset-password").param("token", "bad")).andExpect(redirectedUrl("/auth/forgot-password"))
                .andExpect(flash().attributeExists("errorMessage"));
    }

    @Test
    @DisplayName("UTC_AUTHC_009 change password anonymous")
    void UTC_AUTHC_009() throws Exception {
        mvc.perform(form("/auth/change-password", "currentPassword", "OldPass@123", "newPassword", "NewPass@456",
                "confirmPassword", "NewPass@456")).andExpect(redirectedUrl("/auth/login"));
        verify(changePasswordService, never()).changePassword(any(), any());
    }

    @Test
    @DisplayName("UTC_AUTHC_010 change password")
    void UTC_AUTHC_010() throws Exception {
        Principal p = Fx.principal("learner@example.com");
        mvc.perform(form("/auth/change-password", "currentPassword", "OldPass@123", "newPassword", "NewPass@456",
                        "confirmPassword", "NewPass@456").principal(p))
                .andExpect(redirectedUrl("/auth/change-password")).andExpect(flash().attributeExists("successMessage"));
        verify(changePasswordService).changePassword(eq("learner@example.com"), any(ChangePasswordRequest.class));
    }

    @Test
    @DisplayName("UTC_AUTHC_011 forgot password page")
    void UTC_AUTHC_011() throws Exception {
        mvc.perform(get("/auth/forgot-password")).andExpect(view().name("pages/auth/forgot-password"))
                .andExpect(model().attribute("forgotPasswordRequest", allOf(instanceOf(ForgotPasswordRequest.class),
                        hasProperty("email", org.hamcrest.Matchers.nullValue()))));
    }

    @Test
    @DisplayName("UTC_AUTHC_012 complete profile")
    void UTC_AUTHC_012() throws Exception {
        User u = Fx.user(71, "g@gmail.com");
        when(users.findByEmailIgnoreCase("g@gmail.com")).thenReturn(Optional.of(u));
        mvc.perform(form("/auth/complete-profile", "fullName", "Nguyễn Văn A", "phone", "0912000009")
                        .principal(Fx.principal("g@gmail.com")))
                .andExpect(redirectedUrl("/"))
                .andExpect(flash().attribute("successMessage", "Cập nhật hồ sơ thành công! Chào mừng bạn đến với JEPS."));
        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).save(saved.capture());
        assertThat(saved.getValue().getFullName()).isEqualTo("Nguyễn Văn A");
        assertThat(saved.getValue().getPhone()).isEqualTo("0912000009");
    }

    @Test
    @DisplayName("UTC_AUTHC_013 phone taken")
    void UTC_AUTHC_013() throws Exception {
        googleUser(null);
        when(users.existsByPhone("0912000001")).thenReturn(true);
        MvcResult r = mvc.perform(form("/auth/complete-profile", "fullName", "Nguyễn Văn A", "phone", "0912000001")
                        .principal(Fx.principal("oauth@example.com")))
                .andExpect(view().name("pages/auth/complete-profile")).andReturn();
        assertThat(binding(r, "completeProfileRequest").getFieldError("phone").getDefaultMessage())
                .isEqualTo("Số điện thoại này đã được sử dụng bởi một tài khoản khác.");
        verify(users, never()).save(any());
    }

    @Test
    @DisplayName("UTC_AUTHC_014 google fallback")
    void UTC_AUTHC_014() throws Exception {
        mvc.perform(get("/oauth2/authorization/google")).andExpect(redirectedUrl("/auth/login?error=oauth_config"));
    }
}
