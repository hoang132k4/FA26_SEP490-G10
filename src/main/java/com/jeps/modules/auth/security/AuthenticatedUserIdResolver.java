package com.jeps.modules.auth.security;

import com.jeps.modules.auth.model.CustomOAuth2User;
import com.jeps.modules.auth.model.CustomUserDetails;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public final class AuthenticatedUserIdResolver {
    private AuthenticatedUserIdResolver() {
    }

    public static Long requireId(Object principal) {
        Long userId = null;
        if (principal instanceof CustomUserDetails userDetails) {
            userId = userDetails.getId();
        } else if (principal instanceof CustomOAuth2User oauthUser) {
            userId = oauthUser.getId();
        }
        if (userId == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Bạn cần đăng nhập.");
        }
        return userId;
    }
}
