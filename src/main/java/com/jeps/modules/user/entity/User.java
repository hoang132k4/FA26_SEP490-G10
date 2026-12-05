package com.jeps.modules.user.entity;

import com.jeps.common.base.BaseEntity;
import com.jeps.common.constants.RoleEnum;
import jakarta.persistence.*;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "users")
@AttributeOverride(name = "id", column = @Column(name = "user_id"))
public class User extends BaseEntity {

    @Column(name = "full_name", length = 100)
    private String fullName;

    @Column(name = "username", length = 50, unique = true)
    private String username;

    @Column(name = "email", nullable = false, unique = true, length = 150)
    private String email;

    @Column(name = "password", nullable = false, length = 255)
    private String password;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 20)
    @Builder.Default
    private RoleEnum role = RoleEnum.LEARNER;

    @Column(name = "status", length = 20)
    @Builder.Default
    private String status = "ACTIVE";

    @Column(name = "account_status", length = 20)
    @Builder.Default
    private String accountStatus = "ACTIVE";

    @Column(name = "phone_number", length = 20)
    private String phone;

    @Column(name = "current_jlpt_level", length = 20)
    @Builder.Default
    private String currentJlptLevel = "N5";

    @Column(name = "target_jlpt_level", length = 20)
    @Builder.Default
    private String targetJlptLevel = "N4";

    @Column(name = "auth_provider", length = 30)
    @Builder.Default
    private String authProvider = "LOCAL";

    @Column(name = "provider_id", length = 100)
    private String providerId;

    @Column(name = "avatar_url", length = 500)
    private String avatarUrl;

    @Column(name = "reset_token_hash", length = 255)
    private String resetTokenHash;

    @Column(name = "reset_token_expiry")
    private java.time.LocalDateTime resetTokenExpiry;

    @Column(name = "pending_email", length = 150)
    private String pendingEmail;

    @Column(name = "email_verification_token_hash", length = 255)
    private String emailVerificationTokenHash;

    @Column(name = "email_verification_token_expiry")
    private java.time.LocalDateTime emailVerificationTokenExpiry;

    @Column(name = "ai_roadmap_json", columnDefinition = "TEXT")
    private String aiRoadmapJson;

    // Alias methods for compatibility across modules
    public Long getUserId() {
        return getId();
    }

    public void setUserId(Long userId) {
        setId(userId);
    }

    public String getEmailAddress() {
        return email;
    }

    public void syncUserColumns() {
        // No-op for backwards compatibility after dropping redundant columns
    }

    public void setEmailAddress(String emailAddress) {
        this.email = emailAddress;
    }

    public static boolean isBlockedByDisableOrLock(String status, String accountStatus) {
        return isBlockedToken(status) || isBlockedToken(accountStatus);
    }

    public static boolean isAccountEnabled(String status, String accountStatus) {
        if (isBlockedByDisableOrLock(status, accountStatus)) {
            return false;
        }
        return status == null || !"UNVERIFIED".equalsIgnoreCase(status.trim());
    }

    private static boolean isBlockedToken(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String norm = value.trim().toUpperCase(java.util.Locale.ROOT);
        return "DISABLED".equals(norm) || "LOCKED".equals(norm) || "INACTIVE".equals(norm) || "BANNED".equals(norm);
    }
}
