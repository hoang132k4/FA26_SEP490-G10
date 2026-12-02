package com.jeps.modules.auth.security;

import com.jeps.modules.auth.model.CustomUserDetails;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;

/**
 * Enforces immediate session termination on subsequent requests when an account
 * has been disabled/deactivated while holding an active authenticated session.
 */
public class DisabledAccountSessionFilter extends OncePerRequestFilter {

    private final UserRepository userRepository;

    public DisabledAccountSessionFilter(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (uri == null) {
            return false;
        }
        return uri.startsWith("/css/")
                || uri.startsWith("/js/")
                || uri.startsWith("/images/")
                || uri.startsWith("/favicon.ico")
                || uri.equals("/auth/login")
                || uri.equals("/auth/logout")
                || uri.equals("/error");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (userRepository != null && auth != null && auth.isAuthenticated()
                && !(auth instanceof AnonymousAuthenticationToken)) {

            Optional<User> currentUser = resolveUser(auth);
            if (currentUser.isPresent()
                    && User.isBlockedByDisableOrLock(currentUser.get().getStatus(), currentUser.get().getAccountStatus())) {
                HttpSession session = request.getSession(false);
                if (session != null) {
                    session.invalidate();
                }
                SecurityContextHolder.clearContext();

                String uri = request.getRequestURI();
                if (uri != null && uri.startsWith("/api/")) {
                    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write("{\"error\":\"ACCOUNT_DISABLED\",\"message\":\"Tài khoản của bạn đã bị khóa.\"}");
                    return;
                }
                response.sendRedirect(request.getContextPath() + "/auth/login?disabled=true");
                return;
            }
        }

        filterChain.doFilter(request, response);
    }

    private Optional<User> resolveUser(Authentication auth) {
        Object principal = auth.getPrincipal();
        if (principal instanceof CustomUserDetails cud && cud.getId() != null) {
            return userRepository.findById(cud.getId());
        }
        String name = auth.getName();
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        return userRepository.findByEmailIgnoreCase(name.trim())
                .or(() -> userRepository.findByUsername(name.trim()));
    }
}
