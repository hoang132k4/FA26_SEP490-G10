package com.jeps.modules.auth.model;

import com.jeps.common.constants.RoleEnum;
import com.jeps.common.util.DefaultAvatarSupport;
import com.jeps.modules.user.entity.User;
import lombok.Getter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;

@Getter
public class CustomUserDetails implements UserDetails {

    private final Long id;
    private final String email;
    private final String loginUsername;
    private final String fullName;
    private final String password;
    private final RoleEnum role;
    private final String status;
    private final String accountStatus;
    private final String avatarUrl;
    private final Collection<? extends GrantedAuthority> authorities;

    public CustomUserDetails(User user) {
        this.id = user.getId();
        this.email = user.getEmail();
        this.loginUsername = user.getUsername() != null ? user.getUsername() : user.getEmail();
        this.fullName = user.getFullName() != null ? user.getFullName() : user.getEmail();
        this.password = user.getPassword();
        this.role = user.getRole();
        this.status = user.getStatus();
        this.accountStatus = user.getAccountStatus();
        this.avatarUrl = DefaultAvatarSupport.resolveAvatarUrl(user.getAvatarUrl());
        this.authorities = List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name()));
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return authorities;
    }

    @Override
    public String getPassword() {
        return password;
    }

    @Override
    public String getUsername() {
        return email;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return !"LOCKED".equalsIgnoreCase(status) && !"LOCKED".equalsIgnoreCase(accountStatus);
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return User.isAccountEnabled(status, accountStatus);
    }
}
