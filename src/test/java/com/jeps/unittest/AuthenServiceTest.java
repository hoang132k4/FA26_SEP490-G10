package com.jeps.unittest;

import com.jeps.common.constants.RoleEnum;
import com.jeps.modules.auth.dto.ChangePasswordRequest;
import com.jeps.modules.auth.dto.ForgotPasswordRequest;
import com.jeps.modules.auth.dto.RegisterRequest;
import com.jeps.modules.auth.dto.ResetPasswordRequest;
import com.jeps.modules.auth.exception.DuplicateEmailException;
import com.jeps.modules.auth.exception.DuplicatePhoneException;
import com.jeps.modules.auth.service.EmailService;
import com.jeps.modules.auth.service.RateLimiter;
import com.jeps.modules.auth.service.impl.ChangePasswordServiceImpl;
import com.jeps.modules.auth.service.impl.CustomUserDetailsService;
import com.jeps.modules.auth.service.impl.PasswordResetServiceImpl;
import com.jeps.modules.auth.service.impl.RegisterServiceImpl;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import com.jeps.unittest.support.Fx;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Report 5.1 – sheet AuthenService (register, password reset, user details, change password). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AuthenServiceTest {

    private static final String EMAIL = "learner@jeps.edu.vn";
    private static final String STRONG_RULE = "Mật khẩu phải từ 8-64 ký tự, bao gồm chữ hoa, chữ thường, số và ký tự đặc biệt.";
    private static Validator validator;

    @Mock UserRepository users;
    @Mock EmailService emailService;
    @Mock PasswordEncoder encoder;
    RateLimiter rateLimiter;
    final BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder(4);

    RegisterServiceImpl registerService;
    PasswordResetServiceImpl resetService;
    CustomUserDetailsService detailsService;
    ChangePasswordServiceImpl changeService;
    User learner;

    @BeforeAll
    static void initValidator() {
        validator = Validation.buildDefaultValidatorFactory().getValidator();
    }

    @AfterAll
    static void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @BeforeEach
    void setUp() {
        rateLimiter = new RateLimiter();
        ReflectionTestUtils.setField(rateLimiter, "maxRequests", 3);
        ReflectionTestUtils.setField(rateLimiter, "windowMinutes", 15);
        registerService = new RegisterServiceImpl(users, encoder, emailService);
        resetService = new PasswordResetServiceImpl(users, emailService, bcrypt, rateLimiter);
        ReflectionTestUtils.setField(resetService, "baseUrl", "http://localhost:8081");
        ReflectionTestUtils.setField(resetService, "tokenValidityMinutes", 15);
        detailsService = new CustomUserDetailsService(users);
        changeService = new ChangePasswordServiceImpl(users, encoder);

        learner = Fx.user(100, EMAIL, RoleEnum.LEARNER);
        learner.setStatus("ACTIVE");
        learner.setPassword(bcrypt.encode("OldPassword123"));
        when(users.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.of(learner));
        when(users.save(any(User.class))).thenAnswer(i -> i.getArgument(0));
        when(users.findByResetTokenHash(anyString())).thenAnswer(i ->
                i.getArgument(0).equals(learner.getResetTokenHash()) ? Optional.of(learner) : Optional.empty());
        when(encoder.encode(anyString())).thenReturn("encoded_hash_123");
    }

    private static RegisterRequest register(String fullName, String password, String confirm) {
        return RegisterRequest.builder().fullName(fullName).email("nguyenvana@example.com").phone("0987654321")
                .password(password).confirmPassword(confirm).build();
    }

    private static RegisterRequest register(String fullName) {
        return register(fullName, "Password@123", "Password@123");
    }

    /** Runs the forgot-password flow and returns the raw token from the e-mailed link. */
    private String issueToken() {
        resetService.processForgotPassword(EMAIL);
        ArgumentCaptor<String> link = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendPasswordResetEmail(eq(EMAIL), link.capture());
        return link.getValue().substring(link.getValue().indexOf("token=") + 6);
    }

    private static ChangePasswordRequest change(String current, String next, String confirm) {
        return ChangePasswordRequest.builder().currentPassword(current).newPassword(next).confirmPassword(confirm).build();
    }

    private static Set<String> authorities(UserDetails d) {
        return d.getAuthorities().stream().map(GrantedAuthority::getAuthority).collect(java.util.stream.Collectors.toSet());
    }

    // ---------- register ----------

    @Test
    @DisplayName("UTC_AUTH_001 password mismatch")
    void UTC_AUTH_001() {
        assertThatThrownBy(() -> registerService.register(register("Nguyen Van A", "Password@123", "DifferentPassword@123")))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Mật khẩu xác nhận không khớp.");
    }

    @Test
    @DisplayName("UTC_AUTH_002 username suffix")
    void UTC_AUTH_002() {
        when(users.existsByUsername("nguyenvana")).thenReturn(true);
        User u = registerService.register(register("Nguyen Van A"));
        assertThat(u.getId()).isNull();
        assertThat(u.getUsername()).isEqualTo("nguyenvana1");
        assertThat(u.getEmail()).isEqualTo("nguyenvana@example.com");
        assertThat(u.getRole()).isEqualTo(RoleEnum.LEARNER);
        assertThat(u.getStatus()).isEqualTo("UNVERIFIED");
    }

    // ---------- forgot password ----------

    @Test
    @DisplayName("UTC_AUTH_003 database error")
    void UTC_AUTH_003() {
        when(users.findByEmailIgnoreCase(EMAIL)).thenThrow(new RuntimeException("Database connection timeout"));
        assertThatThrownBy(() -> resetService.processForgotPassword(EMAIL)).isInstanceOf(RuntimeException.class)
                .hasMessage("Database connection timeout");
    }

    @Test
    @DisplayName("UTC_AUTH_004 guest request")
    void UTC_AUTH_004() {
        SecurityContextHolder.clearContext();
        resetService.processForgotPassword(EMAIL);
        verify(emailService).sendPasswordResetEmail(eq(EMAIL), org.mockito.ArgumentMatchers.startsWith(
                "http://localhost:8081/auth/reset-password?token="));
    }

    // ---------- reset password ----------

    @Test
    @DisplayName("UTC_AUTH_005 expired token")
    void UTC_AUTH_005() {
        String token = issueToken();
        learner.setResetTokenExpiry(LocalDateTime.now().minusHours(1));
        assertThatThrownBy(() -> resetService.resetPassword(token, "NewPassword123!")).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Liên kết đặt lại mật khẩu đã hết hạn. Vui lòng yêu cầu liên kết mới.");
    }

    @Test
    @DisplayName("UTC_AUTH_006 new password matches")
    void UTC_AUTH_006() {
        resetService.resetPassword(issueToken(), "BrandNewPassword123!");
        assertThat(bcrypt.matches("BrandNewPassword123!", learner.getPassword())).isTrue();
    }

    @Test
    @DisplayName("UTC_AUTH_007 old password rejected")
    void UTC_AUTH_007() {
        resetService.resetPassword(issueToken(), "BrandNewPassword123!");
        assertThat(bcrypt.matches("OldPassword123", learner.getPassword())).isFalse();
    }

    // ---------- request validation ----------

    @Test
    @DisplayName("UTC_AUTH_008 invalid email format")
    void UTC_AUTH_008() {
        Set<ConstraintViolation<ForgotPasswordRequest>> v = validator.validate(new ForgotPasswordRequest("invalid-email-format"));
        assertThat(v).extracting(c -> c.getPropertyPath().toString()).contains("email");
    }

    @Test
    @DisplayName("UTC_AUTH_009 validate live token")
    void UTC_AUTH_009() {
        assertThat(resetService.validateResetToken(issueToken())).isTrue();
    }

    @Test
    @DisplayName("UTC_AUTH_010 confirm mismatch")
    void UTC_AUTH_010() {
        ResetPasswordRequest r = new ResetPasswordRequest("t", "Password123!", "DifferentPassword123!");
        assertThat(validator.validate(r)).isEmpty();
        assertThat(r.isPasswordMatching()).isFalse();
    }

    // ---------- user details ----------

    @Test
    @DisplayName("UTC_AUTH_011 unknown identifier")
    void UTC_AUTH_011() {
        when(users.findByEmailIgnoreCase("unknown@jeps.edu.vn")).thenReturn(Optional.empty());
        when(users.findByUsername("unknown@jeps.edu.vn")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> detailsService.loadUserByUsername("unknown@jeps.edu.vn"))
                .isInstanceOf(UsernameNotFoundException.class).hasMessage("Invalid email or password.");
    }

    private User stub(long id, String email, RoleEnum role, String status) {
        User u = Fx.user(id, email, role);
        u.setStatus(status);
        when(users.findByEmailIgnoreCase(email)).thenReturn(Optional.of(u));
        return u;
    }

    @Test
    @DisplayName("UTC_AUTH_012 active learner")
    void UTC_AUTH_012() {
        stub(50, "user@jeps.edu.vn", RoleEnum.LEARNER, "ACTIVE");
        UserDetails d = detailsService.loadUserByUsername("user@jeps.edu.vn");
        assertThat(d.getUsername()).isEqualTo("user@jeps.edu.vn");
        assertThat(authorities(d)).containsExactly("ROLE_LEARNER");
        assertThat(d.isEnabled()).isTrue();
        assertThat(d.isAccountNonLocked()).isTrue();
    }

    // ---------- change password ----------

    @Test
    @DisplayName("UTC_AUTH_013 wrong current password")
    void UTC_AUTH_013() {
        when(encoder.matches("OldPass@123", learner.getPassword())).thenReturn(false);
        assertThatThrownBy(() -> changeService.changePassword(EMAIL, change("OldPass@123", "NewPass@456", "NewPass@456")))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Mật khẩu hiện tại không chính xác.");
    }

    @Test
    @DisplayName("UTC_AUTH_014 change password")
    void UTC_AUTH_014() {
        when(encoder.matches("OldPass@123", learner.getPassword())).thenReturn(true);
        when(encoder.matches("NewPass@456", learner.getPassword())).thenReturn(false);
        when(encoder.encode("NewPass@456")).thenReturn("new_encoded_hash");
        changeService.changePassword(EMAIL, change("OldPass@123", "NewPass@456", "NewPass@456"));
        assertThat(learner.getPassword()).isEqualTo("new_encoded_hash");
        assertThat(learner.getResetTokenHash()).isNull();
        verify(users).save(learner);
    }
}
