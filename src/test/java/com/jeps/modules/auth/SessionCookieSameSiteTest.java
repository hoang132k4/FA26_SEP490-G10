package com.jeps.modules.auth;

import com.jeps.common.constants.RoleEnum;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class SessionCookieSameSiteTest {

    @Autowired private TestRestTemplate restTemplate;
    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    @Test
    @DisplayName("FIX-NFR-011: Embedded server emits JSESSIONID with HttpOnly and SameSite=Lax")
    void loginSetsSameSiteLaxAndHttpOnlyCookie() {
        String email = "samesite_test@jeps.test";
        userRepository.findByEmailIgnoreCase(email).orElseGet(() -> userRepository.saveAndFlush(User.builder()
                .username("samesite_test")
                .email(email)
                .fullName("SameSite Verifier")
                .password(passwordEncoder.encode("Pass1234!"))
                .role(RoleEnum.LEARNER)
                .status("ACTIVE")
                .build()));

        ResponseEntity<String> loginPage = restTemplate.getForEntity("/auth/login", String.class);
        assertEquals(HttpStatus.OK, loginPage.getStatusCode());
        String html = loginPage.getBody();
        assertNotNull(html);
        Matcher m = Pattern.compile("name=\"_csrf\"[^>]*value=\"([^\"]+)\"").matcher(html);
        assertTrue(m.find(), "CSRF token input expected on login page");
        String csrfToken = m.group(1);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
        List<String> pageCookies = loginPage.getHeaders().get(HttpHeaders.SET_COOKIE);
        if (pageCookies != null) {
            for (String c : pageCookies) {
                headers.add(HttpHeaders.COOKIE, c.split(";", 2)[0]);
            }
        }

        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("username", email);
        form.add("password", "Pass1234!");
        form.add("_csrf", csrfToken);

        ResponseEntity<String> postResp = restTemplate.postForEntity(
                "/auth/login", new HttpEntity<>(form, headers), String.class);

        List<String> setCookies = postResp.getHeaders().get(HttpHeaders.SET_COOKIE);
        assertNotNull(setCookies, "Expected Set-Cookie header on login");
        String jsessionCookie = setCookies.stream()
                .filter(c -> c.startsWith("JSESSIONID="))
                .findFirst()
                .orElseThrow(() -> new AssertionError("JSESSIONID Set-Cookie not found: " + setCookies));

        assertTrue(jsessionCookie.contains("HttpOnly"), "Expected HttpOnly in cookie: " + jsessionCookie);
        assertTrue(jsessionCookie.toLowerCase().contains("samesite=lax"),
                "Expected SameSite=Lax in cookie: " + jsessionCookie);
    }
}
