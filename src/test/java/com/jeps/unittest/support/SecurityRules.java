package com.jeps.unittest.support;

import com.jeps.common.config.SecurityConfig;
import com.jeps.modules.auth.security.CustomAuthenticationFailureHandler;
import com.jeps.modules.auth.security.CustomAuthenticationSuccessHandler;
import com.jeps.modules.auth.service.impl.CustomOAuth2UserService;
import com.jeps.modules.auth.service.impl.CustomOidcUserService;
import com.jeps.modules.auth.service.impl.CustomUserDetailsService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import static org.mockito.Mockito.mock;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

/**
 * MockMvc that applies the real {@link SecurityConfig} filter chain in front of a stub endpoint.
 * Used by controller unit tests whose expected result is decided by the URL access rules
 * (e.g. "Learner logged in -> HTTP 403" for a /manager/** route). The controller itself is not loaded,
 * so the result only depends on the security rules.
 */
public final class SecurityRules {

    private static MockMvc mvc;

    private SecurityRules() {
    }

    public static synchronized MockMvc mvc() {
        if (mvc == null) {
            AnnotationConfigWebApplicationContext ctx = new AnnotationConfigWebApplicationContext();
            ctx.setServletContext(new MockServletContext());
            ctx.register(Config.class);
            ctx.refresh();
            mvc = MockMvcBuilders.webAppContextSetup(ctx).apply(springSecurity()).build();
        }
        return mvc;
    }

    @Configuration
    @EnableWebMvc
    @Import(SecurityConfig.class)
    static class Config {
        @Bean CustomUserDetailsService customUserDetailsService() { return mock(CustomUserDetailsService.class); }
        @Bean CustomAuthenticationSuccessHandler successHandler() { return mock(CustomAuthenticationSuccessHandler.class); }
        @Bean CustomAuthenticationFailureHandler failureHandler() { return mock(CustomAuthenticationFailureHandler.class); }
        @Bean CustomOidcUserService oidcUserService() { return mock(CustomOidcUserService.class); }
        @Bean CustomOAuth2UserService oauth2UserService() { return mock(CustomOAuth2UserService.class); }
        @Bean PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(); }

        @Bean
        ClientRegistrationRepository clientRegistrationRepository() {
            return new InMemoryClientRegistrationRepository(
                    CommonOAuth2Provider.GOOGLE.getBuilder("google").clientId("test").clientSecret("test").build());
        }

        @Bean StubEndpoint stubEndpoint() { return new StubEndpoint(); }
    }

    /** Answers 200 "OK" for every path that the security chain lets through. */
    @RestController
    static class StubEndpoint {
        @RequestMapping("/**")
        String ok() {
            return "OK";
        }
    }
}
