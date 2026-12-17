package com.jeps.integrationtest;

import com.jeps.common.constants.RoleEnum;
import com.jeps.modules.auth.model.CustomOAuth2User;
import com.jeps.modules.auth.security.CustomAuthenticationSuccessHandler;
import com.jeps.modules.auth.service.GoogleOAuth2Service;
import com.jeps.modules.user.entity.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** Report 5.2 - sheet Authentication. */
class AuthenticationIT52Test extends IntegrationTestBase {

    @Autowired
    private GoogleOAuth2Service googleOAuth2Service;

    @Autowired
    private CustomAuthenticationSuccessHandler successHandler;

    private static String sha256(String raw) throws Exception {
        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
    }

    private static String freePhone() {
        return "09" + String.format("%08d", (System.nanoTime() / 1000) % 100_000_000L);
    }

    private org.springframework.test.web.servlet.ResultActions register(String email, String phone) throws Exception {
        return mockMvc.perform(post("/auth/register").with(csrf())
                .param("fullName", "Nguyen Van IT")
                .param("email", email)
                .param("phone", phone)
                .param("password", "Valid@123")
                .param("confirmPassword", "Valid@123"));
    }

    /** Registers a user through the controller and returns the raw token of the verification link. */
    private String registerAndCaptureToken(String email) throws Exception {
        register(email, freePhone()).andExpect(redirectedUrl("/auth/login"));
        ArgumentCaptor<String> link = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendRegistrationVerificationEmail(eq(email), anyString(), link.capture());
        assertThat(link.getValue()).contains("/auth/verify-email?token=");
        return link.getValue().substring(link.getValue().indexOf("token=") + 6);
    }

    private OAuth2AuthenticationToken googleAuth(User u) {
        OidcIdToken idToken = new OidcIdToken("it52-id-token", Instant.now(), Instant.now().plusSeconds(300),
                Map.of("sub", "google-" + u.getId(), "email", u.getEmail()));
        CustomOAuth2User principal = new CustomOAuth2User(
                new DefaultOidcUser(List.of(new SimpleGrantedAuthority("ROLE_LEARNER")), idToken), u);
        return new OAuth2AuthenticationToken(principal, principal.getAuthorities(), "google");
    }

    @Test
    @DisplayName("ITC_AUTH_01 Verify registration rejects a phone number that another account already uses")
    void ITC_AUTH_01() throws Exception {
        User a = newLearner();
        String phone = freePhone();
        a.setPhone(phone);
        userRepository.saveAndFlush(a);
        String email = uniq() + "@jeps.test";
        long before = count("select count(*) from users");

        register(email, phone)
                .andExpect(status().isOk())
                .andExpect(view().name("pages/auth/register"))
                .andExpect(model().attributeHasFieldErrorCode("registerRequest", "phone", "duplicatePhone"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Số điện thoại này đã được sử dụng.")));

        assertThat(count("select count(*) from users")).isEqualTo(before);
        assertThat(userRepository.findByEmailIgnoreCase(email)).isEmpty();
        verify(emailService, never()).sendRegistrationVerificationEmail(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("ITC_AUTH_04 Verify the verification token is stored as a hash and the email contains the raw token")
    void ITC_AUTH_04() throws Exception {
        String email = uniq() + "@jeps.test";
        LocalDateTime requestTime = LocalDateTime.now();
        String rawToken = registerAndCaptureToken(email);

        User saved = userRepository.findByEmailIgnoreCase(email).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo("UNVERIFIED");
        assertThat(saved.getEmailVerificationTokenHash())
                .isNotEqualTo(rawToken)
                .isEqualTo(sha256(rawToken));
        long minutes = Duration.between(requestTime, saved.getEmailVerificationTokenExpiry()).toMinutes();
        assertThat(minutes).isBetween(14L, 15L);
    }

    @Test
    @DisplayName("ITC_AUTH_06 Verify an expired verification link is rejected")
    void ITC_AUTH_06() throws Exception {
        String email = uniq() + "@jeps.test";
        String rawToken = registerAndCaptureToken(email);
        User u = userRepository.findByEmailIgnoreCase(email).orElseThrow();
        u.setEmailVerificationTokenExpiry(LocalDateTime.now().minusMinutes(1));
        userRepository.saveAndFlush(u);

        mockMvc.perform(get("/auth/verify-email").param("token", rawToken))
                .andExpect(redirectedUrl("/auth/login"))
                .andExpect(flash().attribute("errorMessage",
                        "Liên kết xác nhận tài khoản đã hết hạn. Vui lòng đăng ký lại hoặc liên hệ hỗ trợ."));

        assertThat(userRepository.findByEmailIgnoreCase(email).orElseThrow().getStatus()).isEqualTo("UNVERIFIED");
    }

    @Test
    @DisplayName("ITC_AUTH_08 Verify each role is redirected to its own home page after login")
    void ITC_AUTH_08() throws Exception {
        User learner = newUser(RoleEnum.LEARNER);
        User manager = newUser(RoleEnum.MANAGER);
        User admin = newUser(RoleEnum.ADMIN);

        mockMvc.perform(formLogin("/auth/login").user(learner.getEmail()).password(PASSWORD))
                .andExpect(redirectedUrl("/"));
        mockMvc.perform(formLogin("/auth/login").user(manager.getEmail()).password(PASSWORD))
                .andExpect(redirectedUrl("/manager/dashboard"));
        mockMvc.perform(formLogin("/auth/login").user(admin.getEmail()).password(PASSWORD))
                .andExpect(redirectedUrl("/admin/dashboard"));
    }

    /**
     * The Google token exchange (CustomOidcUserService.super.loadUser) needs Google servers, so the test
     * replaces only that step: it gives the Google claims to GoogleOAuth2Service exactly as
     * CustomOidcUserService does, then runs the real success handler with the resulting principal.
     */
    @Test
    @DisplayName("ITC_AUTH_11 Verify a new Google user is created as a LEARNER and sent to complete the profile")
    void ITC_AUTH_11() throws Exception {
        String email = "gg.new." + uniq() + "@jeps.test";
        assertThat(userRepository.findByEmailIgnoreCase(email)).isEmpty();

        User created = googleOAuth2Service.processGoogleUser("google-sub-" + uniq(), email, true, "Google New", null);

        User saved = userRepository.findByEmailIgnoreCase(email).orElseThrow();
        assertThat(saved.getId()).isEqualTo(created.getId());
        assertThat(saved.getRole()).isEqualTo(RoleEnum.LEARNER);
        assertThat(saved.getStatus()).isEqualTo("ACTIVE");
        assertThat(saved.getPhone()).isNull();

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/login/oauth2/code/google");
        MockHttpServletResponse response = new MockHttpServletResponse();
        successHandler.onAuthenticationSuccess(request, response, googleAuth(saved));
        assertThat(response.getRedirectedUrl()).isEqualTo("/auth/complete-profile");
    }

    @Test
    @DisplayName("ITC_AUTH_14 Verify complete profile saves the phone and opens the home page")
    void ITC_AUTH_14() throws Exception {
        User g = googleOAuth2Service.processGoogleUser("google-sub-" + uniq(), "gg." + uniq() + "@jeps.test",
                true, "Google User", null);
        String phone = freePhone();

        mockMvc.perform(post("/auth/complete-profile").with(csrf()).with(authentication(googleAuth(g)))
                        .param("fullName", "Google User")
                        .param("phone", phone))
                .andExpect(redirectedUrl("/"));
        assertThat(userRepository.findById(g.getId()).orElseThrow().getPhone()).isEqualTo(phone);

        mockMvc.perform(get("/auth/complete-profile").with(authentication(googleAuth(g))))
                .andExpect(redirectedUrl("/"));
    }

    @Test
    @DisplayName("ITC_AUTH_15 Verify change password rejects a wrong current password")
    void ITC_AUTH_15() throws Exception {
        User u = newLearner();
        String hashBefore = u.getPassword();

        mockMvc.perform(post("/auth/change-password").with(csrf()).with(as(u))
                        .param("currentPassword", "Wrong@1234")
                        .param("newPassword", "New@1234")
                        .param("confirmPassword", "New@1234"))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/auth/change-password"))
                .andExpect(model().attribute("errorMessage", "Mật khẩu hiện tại không chính xác."));

        assertThat(jdbc.queryForObject("select password from users where user_id = ?", String.class, u.getId()))
                .isEqualTo(hashBefore);
    }

    @Test
    @DisplayName("ITC_AUTH_18 Verify the new password works and the old one fails after a password change")
    void ITC_AUTH_18() throws Exception {
        User u = newLearner();
        mockMvc.perform(post("/auth/change-password").with(csrf()).with(as(u))
                        .param("currentPassword", PASSWORD)
                        .param("newPassword", "New@1234")
                        .param("confirmPassword", "New@1234"))
                .andExpect(redirectedUrl("/auth/change-password"));
        mockMvc.perform(post("/auth/logout").with(csrf()).with(as(u)))
                .andExpect(status().is3xxRedirection());

        mockMvc.perform(formLogin("/auth/login").user(u.getEmail()).password(PASSWORD))
                .andExpect(redirectedUrl("/auth/login?error=true"));
        mockMvc.perform(get("/auth/login").param("error", "true"))
                .andExpect(model().attribute("errorMessage", "Email hoặc mật khẩu không chính xác."));
        mockMvc.perform(formLogin("/auth/login").user(u.getEmail()).password("New@1234"))
                .andExpect(redirectedUrl("/"));
    }

    @Test
    @DisplayName("ITC_AUTH_19 Verify reset password rejects a password that breaks the policy")
    void ITC_AUTH_19() throws Exception {
        User u = newLearner();
        mockMvc.perform(post("/auth/forgot-password").with(csrf()).param("email", u.getEmail()))
                .andExpect(redirectedUrl("/auth/forgot-password"));
        ArgumentCaptor<String> link = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendPasswordResetEmail(eq(u.getEmail()), link.capture());
        String token = link.getValue().substring(link.getValue().indexOf("token=") + 6);
        String hashBefore = u.getPassword();

        mockMvc.perform(post("/auth/reset-password").with(csrf())
                        .param("token", token)
                        .param("newPassword", "abcdefgh")
                        .param("confirmPassword", "abcdefgh"))
                .andExpect(status().isOk())
                .andExpect(view().name("pages/auth/reset-password"))
                .andExpect(model().attributeHasFieldErrors("resetPasswordRequest", "newPassword"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "Mật khẩu phải từ 8-64 ký tự, bao gồm chữ hoa, chữ thường, số và ký tự đặc biệt.")));

        User after = userRepository.findById(u.getId()).orElseThrow();
        assertThat(after.getResetTokenHash()).isEqualTo(sha256(token));
        assertThat(after.getPassword()).isEqualTo(hashBefore);
    }

    @Test
    @DisplayName("ITC_AUTH_21 Verify the forgot password request sends a reset link")
    void ITC_AUTH_21() throws Exception {
        User u = newLearner();
        mockMvc.perform(get("/auth/forgot-password")).andExpect(status().isOk());

        mockMvc.perform(post("/auth/forgot-password").with(csrf()).param("email", u.getEmail()))
                .andExpect(redirectedUrl("/auth/forgot-password"))
                .andExpect(flash().attribute("successMessage", "Liên kết khôi phục mật khẩu đã được gửi đến email "
                        + u.getEmail() + ". Vui lòng kiểm tra Hộp thư đến (hoặc thư mục Thư rác/Spam)."));

        assertThat(userRepository.findById(u.getId()).orElseThrow().getResetTokenHash()).isNotBlank();
        verify(emailService, times(1)).sendPasswordResetEmail(eq(u.getEmail()), anyString());
    }
}
