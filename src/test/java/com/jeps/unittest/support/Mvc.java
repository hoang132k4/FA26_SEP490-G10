package com.jeps.unittest.support;

import jakarta.servlet.Filter;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.view.InternalResourceViewResolver;

import java.util.ArrayList;
import java.util.List;

/**
 * Standalone MockMvc for controller unit tests (Report 5.0: JUnit 5 + Mockito + Spring MockMvc).
 * Only the controller under test is loaded; every collaborator is a Mockito mock.
 * Views are not rendered: the view name / redirect URL is asserted.
 * Objects annotated with @ControllerAdvice are registered as advice; {@code @AuthenticationPrincipal}
 * is resolved from an Authentication passed as {@code .principal(auth)}; the context is cleared after each request.
 */
public final class Mvc {

    private Mvc() {
    }

    public static MockMvc of(Object... components) {
        List<Object> controllers = new ArrayList<>();
        List<Object> advice = new ArrayList<>();
        for (Object c : components) {
            if (AnnotatedElementUtils.hasAnnotation(c.getClass(), ControllerAdvice.class)) advice.add(c);
            else controllers.add(c);
        }
        Filter clearContext = (req, res, chain) -> {
            if (req instanceof jakarta.servlet.http.HttpServletRequest http
                    && http.getUserPrincipal() instanceof org.springframework.security.core.Authentication auth) {
                SecurityContextHolder.getContext().setAuthentication(auth);
            }
            try {
                chain.doFilter(req, res);
            } finally {
                SecurityContextHolder.clearContext();
            }
        };
        InternalResourceViewResolver views = new InternalResourceViewResolver("/WEB-INF/views/", ".html");
        return MockMvcBuilders.standaloneSetup(controllers.toArray())
                .setControllerAdvice(advice.toArray())
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .addFilters(clearContext)
                .setViewResolvers(views)
                .build();
    }
}
